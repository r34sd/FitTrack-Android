package com.sabrothers.fittrack.ui

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.sabrothers.fittrack.*
import kotlinx.coroutines.launch

private val Playlist.icon: ImageVector get() = when (id) {
    "warmup" -> Icons.Rounded.WbSunny
    "lifting" -> Icons.Rounded.FitnessCenter
    "cardio" -> Icons.Rounded.MonitorHeart
    "rock" -> Icons.Rounded.Bolt
    "cooldown" -> Icons.Rounded.Spa
    else -> Icons.Rounded.LibraryMusic
}

@Composable
fun Artwork(url: String?, image: Bitmap?, colors: List<Color>, size: Dp) = Box(
    Modifier.size(size).clip(RoundedCornerShape(size * 0.16f)).background(Brush.linearGradient(colors)), Alignment.Center,
) {
    Icon(Icons.Rounded.MusicNote, null, Modifier.size(size * 0.45f), Color.White)
    if (image != null) Image(image.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    else if (url != null) AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
}

@Composable
fun MusicScreen() = ScreenColumn {
    val player = app.player
    val open = { p: Playlist -> app.pages[Tab.MUSIC].add(Page.Mix(p)); Unit }
    val songs = app.library.songs.size
    val (list, reason) = Playlists.recommended(app.store.active)

    ScreenHeader("Soundtracks", "Music")
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PillPicker(MusicSource.entries, player.source, label = { it.label }) { player.source = it }
        Text(player.source.detail, Modifier.padding(horizontal = 6.dp), color = Ink.text3, style = Type.labelMedium)
    }
    ListCard(Icons.Rounded.LibraryMusic, Brand.aqua, "My Music", if (songs == 0) "The songs on this phone. They play with the screen locked." else "$songs song${if (songs == 1) "" else "s"} · plays with the screen locked", null, glow = Ink.aqua) {
        app.pages[Tab.MUSIC].add(Page.MyMusic)
    }
    Overline("Recommended for you", Modifier.padding(top = 8.dp))
    ListCard(list.icon, list.colors, list.name, reason, "${list.tracks.size} songs · ${list.tempo}", glow = list.colors.first(), large = true) { open(list) }
    Overline("All playlists", Modifier.padding(top = 8.dp))
    Playlists.all.forEach { p -> ListCard(p.icon, p.colors, p.name, p.subtitle, "${p.tracks.size} songs · ${p.tempo}") { open(p) } }
}

@Composable
private fun ListCard(icon: ImageVector, colors: List<Color>, title: String, subtitle: String, note: String?, glow: Color? = null, large: Boolean = false, onClick: () -> Unit) =
    PremiumCard(glow = glow, padding = 14.dp, radius = 24, onClick = onClick) {
        Row(Modifier, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            GradientTile(icon, colors, if (large) 72.dp else 52.dp)
            Column(Modifier.weight(1f)) {
                Text(title, color = Ink.text, style = if (large) Type.titleLarge else Type.titleMedium)
                Text(subtitle, color = Ink.text2, style = Type.bodySmall)
                if (note != null) Text(note, color = Ink.text3, style = Type.labelMedium)
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = Ink.text3)
        }
    }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SongRow(t: Track, detail: String, colors: List<Color>, onLongClick: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = null, image: Bitmap? = null, onClick: () -> Unit) {
    val player = app.player
    val current = player.isCurrent(t)
    Row(
        Modifier.fillMaxWidth().clip(round(12)).combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(vertical = 8.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Artwork(player.artworkUrl(t, 200), image, colors, 46.dp)
        Column(Modifier.weight(1f)) {
            Text(t.title, color = if (current) Ink.ember else Ink.text, style = Type.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, color = Ink.text2, style = Type.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (current && player.isPlaying) Icon(Icons.AutoMirrored.Rounded.VolumeUp, "Playing", tint = Ink.ember)
        trailing?.invoke()
    }
}

/** Recommended songs for the current workout, playable right here. */
@Composable
fun SoundtrackCard(playlist: Playlist, accent: List<Color> = Brand.ember) = PremiumCard {
    val player = app.player
    var expanded by remember { mutableStateOf(false) }
    val isThis = player.playlist?.id == playlist.id
    val playing = isThis && player.isPlaying
    Row(Modifier, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Overline("Soundtrack")
            Text(playlist.name, color = Ink.text, style = Type.titleLarge)
            Text(playlist.subtitle, color = Ink.text2, style = Type.bodySmall)
        }
        Row(Modifier.height(44.dp).pressable(Pill) { if (isThis) player.togglePlay() else player.play(playlist) }.background(Brush.horizontalGradient(accent)).padding(horizontal = 16.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, Modifier.size(20.dp), Color.White)
            Text(if (playing) "Pause" else "Play mix", color = Color.White, style = Type.labelLarge)
        }
    }
    PillPicker(MusicSource.entries, player.source, Modifier.padding(top = 16.dp, bottom = 8.dp), label = { it.label }) { player.source = it }
    playlist.tracks.take(if (expanded) playlist.tracks.size else 4).forEachIndexed { i, t ->
        if (i > 0) HairlineDivider()
        SongRow(t, t.artist, accent) { player.play(playlist, i) }
    }
    if (playlist.tracks.size > 4) PlainButton(if (expanded) "Show less" else "Show all ${playlist.tracks.size} songs", Modifier.fillMaxWidth(), Ink.text2) { expanded = !expanded }
}

@Composable
fun PlaylistPage(p: Playlist, onBack: () -> Unit) = PageScaffold(p.name, onBack) {
    val player = app.player
    val service = app.store.musicService
    val isThis = player.playlist?.id == p.id
    val playing = isThis && player.isPlaying
    LaunchedEffect(p.id) { player.prefetch(p) }

    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
        GradientTile(p.icon, p.colors, 110.dp)
        Text(p.subtitle, color = Ink.text2, style = Type.bodyMedium)
        Row(Modifier, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            GradientButton(if (playing) "Pause" else "Play", Modifier.weight(1f), if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow) { if (isThis) player.togglePlay() else player.play(p) }
            OutlineButton("Shuffle", Modifier.weight(1f), Icons.Rounded.Shuffle) { player.play(p, shuffled = true) }
        }
    }
    PremiumCard(padding = 16.dp, radius = 24) {
        Overline("Songs", Modifier.padding(bottom = 4.dp))
        p.tracks.forEachIndexed { i, t ->
            if (i > 0) HairlineDivider()
            SongRow(t, t.artist, p.colors, onLongClick = { app.openUrl(service.searchUrl(t.query)) }) { player.play(p, i) }
        }
    }
    Text("Tap a song to play it here. Press and hold a song to open it in ${service.label}.", color = Ink.text3, style = Type.labelMedium)
    PremiumCard(padding = 16.dp, radius = 24) {
        Overline("Other apps")
        PillPicker(MusicService.entries, service, Modifier.padding(top = 12.dp), label = { it.label }) { app.store.musicService = it }
        PlainButton("Find similar playlists in ${service.label}", color = Ink.ember, icon = Icons.AutoMirrored.Rounded.OpenInNew) { app.openUrl(service.searchUrl(p.searchQuery + " playlist")) }
    }
}

@Composable
fun MyMusicPage(onBack: () -> Unit) {
    val library = app.library
    val player = app.player
    val songs = library.songs
    var transfer by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<LocalSong?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) app.scope.launch {
            val n = library.import(uris).size
            app.store.show(if (n == 0) "No songs were added. FitTrack plays MP3, M4A, AAC, WAV, FLAC and OGG." else "Added $n song${if (n == 1) "" else "s"}")
        }
    }
    val findSongs = { app.ask(MusicLibrary.PERMISSION) { app.scope.launch { library.reload() } } }
    // Asks the first time this page is opened; after a "no", only when tapping the card below.
    LaunchedEffect(Unit) { if (app.wasAsked(MusicLibrary.PERMISSION)) library.reload() else findSongs() }

    LazyPageScaffold("My Music", onBack) {
        item {
            Row(Modifier, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                GradientButton("Play", Modifier.weight(1f), Icons.Rounded.PlayArrow, Brand.aqua, songs.isNotEmpty()) { player.playLocal(songs) }
                OutlineButton("Shuffle", Modifier.weight(1f), Icons.Rounded.Shuffle, songs.isNotEmpty()) { player.playLocal(songs, shuffled = true) }
            }
        }
        if (!library.canReadPhone && !library.isScanning) item {
            PremiumCard(Modifier.padding(top = 12.dp), glow = Ink.aqua, padding = 16.dp, radius = 24) {
                AddRow(Icons.Rounded.LibraryMusic, "Show the songs on this phone", "Allow access to music and audio, and your downloaded songs appear here. If Android doesn't ask, turn it on in FitTrack's permissions.") {
                    val before = SystemClock.elapsedRealtime()
                    app.ask(MusicLibrary.PERMISSION) {
                        app.scope.launch {
                            library.reload()
                            // Android answers at once, without asking, after two refusals.
                            if (!library.canReadPhone && SystemClock.elapsedRealtime() - before < 500) app.openSettings()
                        }
                    }
                }
            }
        }
        item {
            Overline("Songs (${songs.size})", Modifier.padding(top = 20.dp, bottom = 4.dp))
            if (songs.isEmpty()) Text(if (library.isScanning) "Loading…" else "No songs yet. Songs you download to this phone appear here, or add some using the options below.", color = Ink.text2, style = Type.bodyMedium)
        }
        itemsIndexed(songs, key = { _, s -> s.uri }) { i, s ->
            if (i > 0) HairlineDivider()
            SongRow(s.track, "${s.artist} · ${durationString(s.durationSec)}", Brand.aqua, image = s.artwork, trailing = if (s.file == null) null else {
                { RoundIconButton(Icons.Rounded.DeleteOutline, "Delete ${s.title}", container = Color.Transparent, tint = Ink.text3) { deleting = s } }
            }) { player.playLocal(songs, i) }
        }
        item {
            PremiumCard(Modifier.padding(top = 20.dp), padding = 16.dp, radius = 24) {
                Overline("Add more songs", Modifier.padding(bottom = 4.dp))
                AddRow(Icons.Rounded.Folder, "Pick files", "Add single songs, for example from Drive.") { picker.launch(arrayOf("audio/*", "application/ogg")) }
                HairlineDivider()
                AddRow(Icons.Rounded.Wifi, "Wi-Fi Transfer from computer", "Drag songs into a web page on the same Wi-Fi.") { transfer = true }
                HairlineDivider()
                AddRow(Icons.Rounded.Share, "Share from another app", "Tap Share on a song file in Files, WhatsApp or Gmail and choose FitTrack.", null)
                HairlineDivider()
                AddRow(Icons.Rounded.Usb, "Copy over USB cable", "Connect the phone to your computer, choose File transfer and copy songs into the Music or Download folder.", null)
            }
        }
    }
    deleting?.let { s ->
        ConfirmDialog("Delete \"${s.title}\"?", "This removes FitTrack's copy of the song.", "Delete", onDismiss = { deleting = null }) {
            if (player.isCurrent(s.track)) player.close()
            app.scope.launch { library.delete(s) }
        }
    }
    if (transfer) TransferSheet { transfer = false }
}

@Composable
private fun AddRow(icon: ImageVector, title: String, detail: String, onClick: (() -> Unit)?) = Row(
    Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    Icon(icon, null, Modifier.size(22.dp), if (onClick != null) Ink.aqua else Ink.text3)
    Column(Modifier.weight(1f)) {
        Text(title, color = Ink.text, style = Type.titleMedium)
        Text(detail, color = Ink.text2, style = Type.labelMedium)
    }
    if (onClick != null) Icon(Icons.Rounded.ChevronRight, null, tint = Ink.text3)
}

@Composable
private fun TransferSheet(onDismiss: () -> Unit) = InkSheet(onDismiss) {
    val server = remember { WiFiTransferServer(app, app.scope) { app.library.reload() } }
    DisposableEffect(Unit) {
        server.start()
        app.transferOpen = true // keeps the phone awake during uploads
        onDispose { server.stop(); app.transferOpen = false }
    }
    val address = server.address
    val problem = server.problem
    ScreenHeader("My Music", "Wi-Fi Transfer")
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
        Icon(if (address != null) Icons.Rounded.Wifi else Icons.Rounded.WifiOff, null, Modifier.size(48.dp), if (address != null) Ink.ember else Ink.text2)
        when {
            address != null -> {
                Text("On your computer, open this address in a web browser:", color = Ink.text2, style = Type.bodyMedium, textAlign = TextAlign.Center)
                SelectionContainer { Text(address, color = Ink.text, style = Type.titleLarge, fontFamily = FontFamily.Monospace, textAlign = TextAlign.Center) }
                Text("Your computer must be on the same Wi-Fi. Keep this screen open while songs upload.", color = Ink.text3, style = Type.bodySmall, textAlign = TextAlign.Center)
            }
            problem != null -> {
                Text(problem, color = Ink.red, style = Type.bodyMedium, textAlign = TextAlign.Center)
                OutlineButton("Try again") { server.start() }
            }
            else -> CircularProgressIndicator(color = Ink.ember)
        }
    }
    PremiumCard(padding = 16.dp, radius = 20) {
        Overline("Received (${server.received.size})")
        if (server.received.isEmpty()) Text("Songs you send will appear here.", Modifier.padding(top = 8.dp), color = Ink.text2, style = Type.bodyMedium)
        server.received.forEach { Text("✓  $it", Modifier.padding(top = 8.dp), color = Ink.text, style = Type.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
    GradientButton("Done", onClick = onDismiss)
}
