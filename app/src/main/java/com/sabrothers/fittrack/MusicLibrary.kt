package com.sabrothers.fittrack

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.math.roundToInt

/** The user's own songs: the ones already on the phone, and copies added to the app's Music folder. */
class MusicLibrary(private val context: Context) {
    val folder = File(context.getExternalFilesDir(null) ?: context.filesDir, "Music")
    private val lock = Mutex()

    var songs by mutableStateOf<List<LocalSong>>(emptyList())
        private set
    var isScanning by mutableStateOf(true)
        private set
    /** Whether FitTrack may read the songs on this phone. */
    var canReadPhone by mutableStateOf(false)
        private set
    /** A song just received from another app's Share menu, waiting for "Play now?". */
    var sharedSong by mutableStateOf<LocalSong?>(null)
    var shareProblem by mutableStateOf<String?>(null)

    /** Re-reads the Music folder and the phone's songs. */
    suspend fun reload() = lock.withLock {
        val known = songs.associateBy { it.file }
        canReadPhone = PERMISSION.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
        songs = withContext(Dispatchers.IO) {
            folder.mkdirs()
            val added = folder.listFiles().orEmpty().filter { isAudio(it.name) }.map { known[it] ?: read(it) }
            merge(added, if (canReadPhone) onPhone() else emptyList())
        }
        isScanning = false
    }

    /** Songs in the phone's own media index, wherever they were downloaded to. */
    private fun onPhone(): List<LocalSong> {
        val media = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        @Suppress("DEPRECATION") // only used to tell songs from voice messages
        val columns = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.ALBUM_ID, MediaStore.Audio.Media.DATA)
        val found = mutableListOf<LocalSong>()
        try {
            context.contentResolver.query(media, columns, "${MediaStore.Audio.Media.IS_MUSIC} != 0", null, null)?.use { c ->
                while (c.moveToNext()) {
                    val path = c.getString(5) ?: continue
                    val ms = c.getLong(3)
                    if (!isSong(path, ms)) continue
                    found += LocalSong(
                        ContentUris.withAppendedId(media, c.getLong(0)).toString(),
                        c.getString(1)?.takeIf { it.isNotBlank() } ?: File(path).nameWithoutExtension,
                        c.getString(2)?.takeIf { it.isNotBlank() && it != MediaStore.UNKNOWN_STRING } ?: "Unknown artist",
                        ms / 1000.0,
                        cover = "content://media/external/audio/albumart/${c.getLong(4)}",
                    )
                }
            }
        } catch (e: RuntimeException) { // access taken away, or the index is unavailable
            return emptyList()
        }
        return found
    }

    private fun read(file: File): LocalSong {
        val meta = MediaMetadataRetriever()
        try {
            meta.setDataSource(file.path)
            fun text(key: Int) = meta.extractMetadata(key)?.takeIf { it.isNotBlank() }
            return LocalSong(
                Uri.fromFile(file).toString(),
                text(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: file.nameWithoutExtension,
                text(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: "Unknown artist",
                (text(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0) / 1000.0,
                file, meta.embeddedPicture?.let(::decode),
            )
        } catch (e: RuntimeException) { // thrown for files it can't read
            return LocalSong(Uri.fromFile(file).toString(), file.nameWithoutExtension, "Unknown artist", 0.0, file)
        } finally {
            meta.release()
        }
    }

    /** Decodes cover art at a size that suits the player, not the original's. */
    private fun decode(bytes: ByteArray): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        options.inSampleSize = Integer.highestOneBit(maxOf(1, minOf(options.outWidth, options.outHeight) / 500))
        options.inJustDecodeBounds = false
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    /** Copies picked or shared files into the library. Returns the new files. */
    suspend fun import(uris: List<Uri>): List<File> {
        val added = withContext(Dispatchers.IO) { uris.mapNotNull(::copy) }
        reload()
        return added
    }

    private fun copy(uri: Uri): File? {
        // Only other apps' shared content, never raw paths (which could point back into this app).
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) return null
        val resolver = context.contentResolver
        try {
            var name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "song"
            if (!isAudio(name)) {
                val ext = resolver.getType(uri)?.let { TYPES[it] ?: MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
                name = "$name.$ext"
            }
            if (!isAudio(name)) return null
            val target = uniqueDestination(folder.apply { mkdirs() }, name)
            val part = File(folder, target.name + ".part")
            try {
                (resolver.openInputStream(uri) ?: return null).use { input -> part.outputStream().use { input.copyTo(it) } }
                return target.takeIf { part.renameTo(it) }
            } finally {
                part.delete()
            }
        } catch (e: IOException) {
            return null
        } catch (e: SecurityException) {
            return null
        }
    }

    /** Called when FitTrack is chosen in another app's Share menu. */
    suspend fun receiveShared(uris: List<Uri>) {
        val added = import(uris)
        when {
            added.isEmpty() -> shareProblem = "FitTrack couldn't add that. It accepts song files (MP3, M4A, AAC, WAV, FLAC, OGG)."
            else -> sharedSong = songs.find { it.file == added.first() }
        }
    }

    /** Deletes FitTrack's copy. Songs that are only on the phone are never touched. */
    suspend fun delete(song: LocalSong) {
        song.file?.delete() ?: return
        reload() // the phone may have the same song
    }

    companion object {
        val PERMISSION = arrayOf(if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE)

        private const val SHORTEST_SONG_MS = 30_000
        private val VOICE_MESSAGES = setOf("opus", "ogg", "oga", "aac")

        /** Leaves out sound effects, unreadable files and chat apps' voice messages, which Android also lists as music. */
        fun isSong(path: String, durationMs: Long) = isAudio(path) && durationMs >= SHORTEST_SONG_MS &&
            !("/Android/media/" in path && path.substringAfterLast('.').lowercase() in VOICE_MESSAGES)

        /** One list by title. A song that's on the phone twice, or was also added to FitTrack, is listed once. */
        fun merge(added: List<LocalSong>, phone: List<LocalSong>): List<LocalSong> {
            fun key(s: LocalSong) = Triple(s.title.lowercase(), s.artist.lowercase(), s.durationSec.roundToInt())
            val seen = added.mapTo(HashSet(), ::key)
            return (added + phone.filter { seen.add(key(it)) }).sortedBy { it.title.lowercase() }
        }

        /** Formats Android can play. */
        private val EXTENSIONS = setOf("mp3", "m4a", "m4b", "aac", "wav", "flac", "ogg", "oga", "opus")
        private val TYPES = mapOf("audio/mpeg" to "mp3", "audio/mp4" to "m4a", "audio/x-m4a" to "m4a", "audio/aac" to "aac",
            "audio/wav" to "wav", "audio/x-wav" to "wav", "audio/flac" to "flac", "audio/x-flac" to "flac", "audio/ogg" to "ogg")

        fun isAudio(name: String) = name.substringAfterLast('.', "").lowercase() in EXTENSIONS

        fun sanitize(name: String): String {
            val clean = name.substringAfterLast('/').substringAfterLast('\\')
                .replace(Regex("[/\\\\:?%*|\"<>\\p{Cntrl}]"), "_").trim().takeLast(120)
            return if (clean.isEmpty() || clean.startsWith(".")) "song-${UUID.randomUUID().toString().take(6)}.mp3" else clean
        }

        /** A file in [folder] that doesn't overwrite an existing song. */
        fun uniqueDestination(folder: File, name: String): File {
            val clean = sanitize(name)
            val base = clean.substringBeforeLast('.')
            val ext = clean.substringAfterLast('.', "mp3")
            return generateSequence(1) { it + 1 }.map { File(folder, if (it == 1) clean else "$base $it.$ext") }.first { !it.exists() }
        }
    }
}
