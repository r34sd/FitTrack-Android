package com.sabrothers.fittrack

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.util.Locale
import kotlin.coroutines.resume

/** Plays previews and the user's own songs, with controls in the notification and on the lock screen. */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        session = MediaSession.Builder(this, player)
            .setSessionActivity(PendingIntent.getActivity(this, 30, MainActivity.intent(this, Tab.MUSIC), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .setCallback(object : MediaSession.Callback {
                // Controllers can't pass file locations directly, only as request metadata.
                override fun onAddMediaItems(s: MediaSession, c: MediaSession.ControllerInfo, items: MutableList<MediaItem>): ListenableFuture<MutableList<MediaItem>> =
                    if (c.packageName != packageName) Futures.immediateFailedFuture(UnsupportedOperationException())
                    else Futures.immediateFuture(items.mapTo(mutableListOf()) { it.buildUpon().setUri(it.requestMetadata.mediaUri).build() })
            })
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        session?.run { player.release(); release() }
        session = null
        super.onDestroy()
    }
}

/** A song found in Apple's public catalogue (iTunes Search API, no account needed). */
@Serializable
data class CatalogTrack(val trackName: String = "", val artistName: String = "", val previewUrl: String? = null, val artworkUrl100: String? = null)

/** Plays playlists through YouTube's embedded player or as previews, and the user's own songs. */
class MusicPlayer(private val context: Context, private val scope: CoroutineScope) {
    enum class Mode { NONE, YOUTUBE, PREVIEWS, LOCAL }

    private val prefs = context.getSharedPreferences("music", Context.MODE_PRIVATE)
    private val cacheFile = File(context.cacheDir, "music-catalog.json")
    private val catalog = mutableStateMapOf<String, CatalogTrack>()
    private var artwork: Map<String, Bitmap> = emptyMap()
    private var controller: MediaController? = null
    private var startJob: Job? = null
    val youtube = YouTubeController(context, ::onYouTube)

    var source by Saved(MusicSource.entries.find { it.name == prefs.getString("source", null) } ?: MusicSource.YOUTUBE) { v ->
        prefs.edit { putString("source", v.name) }
    }
    /** The mini player is hidden and shown as a small bubble instead. */
    var collapsed by Saved(prefs.getBoolean("collapsed", false)) { v -> prefs.edit { putBoolean("collapsed", v) } }

    var mode by mutableStateOf(Mode.NONE)
        private set
    /** Whether the player is shown full screen. */
    var expanded by mutableStateOf(false)
    var playlist by mutableStateOf<Playlist?>(null)
        private set
    var index by mutableIntStateOf(0)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var elapsed by mutableDoubleStateOf(0.0)
        private set
    var duration by mutableDoubleStateOf(0.0)
        private set
    var message by mutableStateOf<String?>(null)
        private set

    val current: Track? get() = playlist?.tracks?.getOrNull(index)
    val progress: Float get() = if (duration > 0) (elapsed / duration).coerceIn(0.0, 1.0).toFloat() else 0f

    val modeNote: String get() = when (mode) {
        Mode.YOUTUBE -> "Full songs from YouTube. Your screen stays on while music plays, because YouTube stops if the phone locks or you leave FitTrack."
        Mode.LOCAL -> "Playing your own music. It keeps playing with the screen locked."
        Mode.PREVIEWS -> "Playing 30-second previews. Switch to YouTube on the Music tab for full songs."
        Mode.NONE -> ""
    }

    init {
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching { json.decodeFromString<Map<String, CatalogTrack>>(cacheFile.readText()) }.getOrNull()
            }
            saved?.forEach { (k, v) -> catalog.putIfAbsent(k, v) }
        }
        scope.launch {
            while (isActive) {
                controller?.takeIf { it.isPlaying }?.let { elapsed = it.currentPosition / 1000.0 }
                delay(500)
            }
        }
    }

    fun isCurrent(t: Track) = current?.id == t.id
    fun localImage(t: Track): Bitmap? = artwork[t.id]
    fun artworkUrl(t: Track, size: Int): String? = catalog[t.id]?.artworkUrl100?.replace("100x100", "${size}x$size")

    // ---- Starting playback ----

    fun play(list: Playlist, at: Int = 0, shuffled: Boolean = false) {
        val queue = if (shuffled) list.copy(tracks = list.tracks.shuffled()) else list
        begin(queue, at, if (source == MusicSource.YOUTUBE) Mode.YOUTUBE else Mode.PREVIEWS)
        startJob = scope.launch {
            if (mode == Mode.YOUTUBE) {
                playYouTube(at)
                prefetch(queue) // album artwork for the lists
                return@launch
            }
            isLoading = true
            prefetch(queue)
            val items = queue.tracks.mapNotNull { t -> catalog[t.id]?.previewUrl?.let { item(t, it.toUri(), queue.name) } }
            // The chosen song, or the first one after it that has a preview.
            val wanted = queue.tracks.drop(at).firstOrNull { catalog[it.id]?.previewUrl != null }?.id
            if (wanted == null) {
                isLoading = false
                message = "Couldn't load songs. Check your internet connection."
            } else start(items, items.indexOfFirst { it.mediaId == wanted })
        }
    }

    fun playLocal(songs: List<LocalSong>, at: Int = 0, shuffled: Boolean = false) {
        if (songs.isEmpty()) return
        val order = if (shuffled) songs.shuffled() else songs
        val list = Playlist("my-music", "My Music", "Your songs", "Your mix", MY_MUSIC_COLORS, "",
            order.map { Track(it.title, it.artist, file = it.file) })
        begin(list, at, Mode.LOCAL)
        artwork = songs.mapNotNull { s -> s.artwork?.let { s.file.name to it } }.toMap()
        startJob = scope.launch { start(list.tracks.map { item(it, Uri.fromFile(it.file), list.name) }, at) }
    }

    private fun begin(list: Playlist, at: Int, newMode: Mode) {
        stopEverything()
        playlist = list
        index = at
        message = null
        mode = newMode
    }

    private fun item(t: Track, uri: Uri, album: String) = MediaItem.Builder()
        .setMediaId(t.id)
        .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
        .setMediaMetadata(MediaMetadata.Builder().setTitle(t.title).setArtist(t.artist).setAlbumTitle(album)
            .setArtworkUri(artworkUrl(t, 600)?.toUri()).build())
        .build()

    private suspend fun start(items: List<MediaItem>, at: Int) {
        val c = connect()
        isLoading = false
        if (c == null) { message = "Couldn't start the music player."; return }
        c.setMediaItems(items, at, 0)
        c.prepare()
        c.play()
    }

    private suspend fun connect(): MediaController? {
        controller?.takeIf { it.isConnected }?.let { return it }
        val future = MediaController.Builder(context, SessionToken(context, ComponentName(context, PlaybackService::class.java))).buildAsync()
        return suspendCancellableCoroutine { cont ->
            future.addListener({
                val c = runCatching { future.get() }.getOrNull()
                c?.addListener(listener)
                controller = c
                if (cont.isActive) cont.resume(c)
            }, ContextCompat.getMainExecutor(context))
        }
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (mode != Mode.LOCAL && mode != Mode.PREVIEWS) return
            player.currentMediaItem?.let { item ->
                playlist?.tracks?.indexOfFirst { it.id == item.mediaId }?.takeIf { it >= 0 }?.let { index = it }
            }
            isPlaying = player.playWhenReady && player.playbackState != Player.STATE_ENDED && player.playbackState != Player.STATE_IDLE
            isLoading = player.playbackState == Player.STATE_BUFFERING
            duration = player.duration.takeIf { it != C.TIME_UNSET }?.div(1000.0) ?: 0.0
            elapsed = player.currentPosition / 1000.0
        }

        override fun onPlayerError(error: PlaybackException) {
            val c = controller ?: return
            if (c.hasNextMediaItem()) {
                message = "Couldn't play \"${current?.title}\", so it was skipped."
                c.seekToNextMediaItem()
                c.prepare()
                c.play()
            } else message = "Couldn't play that song."
        }
    }

    // ---- YouTube ----

    private fun playYouTube(at: Int) {
        val tracks = playlist?.tracks ?: return
        val i = (at until tracks.size).firstOrNull { tracks[it].youtubeId != null } ?: return
        index = i
        elapsed = 0.0
        duration = 0.0
        isLoading = true
        youtube.load(tracks[i].youtubeId!!)
    }

    private fun onYouTube(event: YouTubeController.Event) {
        if (mode != Mode.YOUTUBE) return
        when (event) {
            is YouTubeController.Event.State -> when (event.code) {
                0 -> next()
                1 -> { isPlaying = true; isLoading = false }
                2 -> { isPlaying = false; isLoading = false }
                3 -> isLoading = true
            }
            is YouTubeController.Event.Time -> { elapsed = event.elapsed; if (event.duration > 0) duration = event.duration }
            is YouTubeController.Event.Error -> {
                isLoading = false
                message = if (event.code == 101 || event.code == 150) "That video can't be played inside apps, so it was skipped."
                          else "Couldn't play that video, so it was skipped."
                next()
            }
            YouTubeController.Event.Offline -> {
                isLoading = false
                isPlaying = false
                message = "Couldn't reach YouTube. Check your internet connection."
            }
        }
    }

    fun onBackground() { if (mode == Mode.YOUTUBE && (isPlaying || isLoading)) pause() }

    // ---- Controls ----

    fun togglePlay() { if (isPlaying) pause() else resume() }

    private fun resume() {
        if (mode == Mode.YOUTUBE) { youtube.play(); isPlaying = true; return }
        val c = controller
        if (c == null || !c.isConnected || c.mediaItemCount == 0) {
            // The system stopped the player after a long pause: start the same song again.
            val p = playlist ?: return
            if (mode == Mode.LOCAL) playLocal(app.library.songs, app.library.songs.indexOfFirst { it.file == current?.file }.coerceAtLeast(0))
            else play(p, index)
            return
        }
        if (c.playbackState == Player.STATE_ENDED) c.seekToDefaultPosition(0)
        if (c.playbackState == Player.STATE_IDLE) c.prepare()
        c.play()
    }

    fun pause() {
        if (mode == Mode.YOUTUBE) youtube.pause() else controller?.pause()
        isPlaying = false
    }

    fun next() {
        val p = playlist ?: return
        if (mode != Mode.YOUTUBE) { controller?.seekToNextMediaItem(); return }
        if (index + 1 < p.tracks.size) playYouTube(index + 1) else { youtube.pause(); isPlaying = false }
    }

    /** Plays another song in the current queue. */
    fun jump(to: Int) {
        if (mode == Mode.YOUTUBE) return playYouTube(to)
        val c = controller ?: return
        val id = playlist?.tracks?.getOrNull(to)?.id
        (0 until c.mediaItemCount).firstOrNull { c.getMediaItemAt(it).mediaId == id }?.let { c.seekToDefaultPosition(it); c.play() }
    }

    fun previous() {
        if (mode != Mode.YOUTUBE) { controller?.seekToPrevious(); return }
        if (elapsed > 3 || index == 0) seek(0.0) else playYouTube(index - 1)
    }

    fun seek(seconds: Double) {
        if (mode == Mode.YOUTUBE) youtube.seek(seconds) else controller?.seekTo((seconds * 1000).toLong())
        elapsed = seconds
    }

    fun close() {
        stopEverything()
        playlist = null
        mode = Mode.NONE
        expanded = false
    }

    private fun stopEverything() {
        startJob?.cancel()
        controller?.run { stop(); clearMediaItems() }
        youtube.stop()
        isPlaying = false
        isLoading = false
        elapsed = 0.0
        duration = 0.0
    }

    // ---- Catalogue lookups ----

    /** Looks up artwork and preview links for the playlist's songs. */
    suspend fun prefetch(list: Playlist) {
        val missing = list.tracks.filter { it.file == null && it.id !in catalog }
        if (missing.isEmpty()) return
        coroutineScope {
            missing.map { t -> async { search(t)?.let { catalog[t.id] = it } } }.awaitAll()
        }
        val snapshot = catalog.toMap()
        withContext(Dispatchers.IO) {
            runCatching { cacheFile.writeText(json.encodeToString(snapshot)) }
        }
    }

    @Serializable
    private data class SearchResponse(val results: List<CatalogTrack> = emptyList())

    private suspend fun search(t: Track): CatalogTrack? {
        val artist = t.artist.substringBefore(" ft.")
        val country = Locale.getDefault().country.ifEmpty { "US" }
        val term = URLEncoder.encode("${t.title} $artist", "UTF-8")
        val body = try {
            Http.text("https://itunes.apple.com/search?term=$term&entity=song&limit=8&country=$country")
        } catch (e: IOException) {
            return null
        }
        return runCatching { json.decodeFromString<SearchResponse>(body) }.getOrNull()?.let { bestMatch(t.title, artist, it.results) }
    }

    companion object {
        private val MY_MUSIC_COLORS = listOf(androidx.compose.ui.graphics.Color(0xFF5E5CE6), androidx.compose.ui.graphics.Color(0xFFBF5AF2))
        private val unwanted = listOf("remix", "mix)", "live", "karaoke", "instrumental", "cover", "sped up", "slowed", "acoustic", "tribute", "originals")

        private fun norm(s: String) = s.lowercase().replace('\u2019', '\'').replace('\u2018', '\'').trim(' ', '\'', '"')

        /**
         * Picks the original recording: artist and title must match; remixes, live and karaoke versions rank lower.
         * Returns null rather than a wrong song.
         */
        fun bestMatch(title: String, artist: String, results: List<CatalogTrack>): CatalogTrack? {
            val wanted = norm(title)
            // Most distinctive word of the artist ("The Black Eyed Peas" -> "black").
            val artistWord = norm(artist).split(' ').filter { it != "the" }.maxByOrNull { it.length }.orEmpty()
            return results.mapNotNull { r ->
                val name = norm(r.trackName)
                if (r.previewUrl == null || artistWord !in norm(r.artistName) || !name.startsWith(wanted)) return@mapNotNull null
                val penalty = if (unwanted.any { it in name && it !in wanted }) 5 else 0
                (if (name == wanted) 10 else 6) - penalty to r
            }.maxByOrNull { it.first }?.second
        }
    }
}
