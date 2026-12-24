package com.sabrothers.fittrack.ui

import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.sabrothers.fittrack.*

/** The shared YouTube view. Only one of these is on screen at a time. */
@Composable
private fun YouTubeVideo(modifier: Modifier) {
    val youtube = app.player.youtube
    AndroidView({ FrameLayout(it).apply { setBackgroundColor(android.graphics.Color.BLACK) } }, modifier, update = { youtube.attach(it) })
}

/** Small player above the tab bar. YouTube's video stays visible in it, as YouTube requires. */
@Composable
fun MiniPlayer() {
    val player = app.player
    val track = player.current ?: return
    val video = player.mode == MusicPlayer.Mode.YOUTUBE
    if (player.expanded || (player.collapsed && !video)) return
    Column(
        Modifier.padding(horizontal = 8.dp).padding(bottom = 6.dp).fillMaxWidth().clip(round(18)).background(Ink.raised).border(1.dp, Ink.hairlineBright, round(18))
            .pointerInput(video) { // swipe down to hide
                if (!video) detectVerticalDragGestures { _, dy -> if (dy > 12) player.collapsed = true }
            }
            .clickable(onClickLabel = "Open player") { player.expanded = true },
    ) {
        Row(Modifier.padding(8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            if (video) YouTubeVideo(Modifier.size(112.dp, 63.dp).clip(round(8)))
            else Artwork(player.artworkUrl(track, 200), player.localImage(track), player.playlist?.colors ?: Brand.ember, 42.dp)
            Column(Modifier.weight(1f).padding(start = 6.dp)) {
                Text(track.title, color = Ink.text, style = Type.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (player.mode == MusicPlayer.Mode.PREVIEWS) "${track.artist} · Preview" else track.artist, color = Ink.text2, style = Type.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                player.message?.let { Text(it, color = Ink.gold, style = Type.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
            if (player.isLoading) Box(Modifier.size(44.dp), Alignment.Center) { CircularProgressIndicator(Modifier.size(22.dp), Ink.ember, strokeWidth = 2.dp) }
            else PlainIcon(if (player.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (player.isPlaying) "Pause" else "Play") { player.togglePlay() }
            PlainIcon(Icons.Rounded.SkipNext, "Next") { player.next() }
            if (!video) PlainIcon(Icons.Rounded.KeyboardArrowDown, "Hide player") { player.collapsed = true }
        }
        Box(Modifier.fillMaxWidth().height(3.dp).background(Ink.high)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(player.progress).background(if (video) Color.Red else Ink.ember))
        }
    }
}

@Composable
private fun PlainIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) =
    IconButton(onClick, Modifier.size(44.dp)) { Icon(icon, label, Modifier.size(28.dp), Ink.text) }

/** Shown while the mini player is hidden: tap to bring it back, hold to play or pause. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PlayerBubble(modifier: Modifier) {
    val player = app.player
    val track = player.current ?: return
    if (!player.collapsed || player.mode == MusicPlayer.Mode.YOUTUBE || player.expanded) return
    Box(
        modifier.size(56.dp).clip(CircleShape).background(Ink.raised)
            .combinedClickable(onClick = { player.collapsed = false }, onLongClick = { player.togglePlay() })
            .semantics { contentDescription = "Now playing: ${track.title}. Tap to show player." },
        Alignment.Center,
    ) {
        Box(Modifier.clip(CircleShape)) { Artwork(player.artworkUrl(track, 200), player.localImage(track), player.playlist?.colors ?: Brand.ember, 46.dp) }
        CircularProgressIndicator({ player.progress }, Modifier.fillMaxSize(), Ink.ember, 3.dp, Color.Transparent)
        if (!player.isPlaying) Icon(Icons.Rounded.Pause, null, tint = Color.White)
    }
}

/** Full-screen player. */
@Composable
fun NowPlaying() {
    val player = app.player
    val track = player.current
    if (!player.expanded || track == null) return
    BackHandler { player.expanded = false }
    val video = player.mode == MusicPlayer.Mode.YOUTUBE
    val short = LocalConfiguration.current.screenHeightDp < 700
    Column(
        Modifier.fillMaxSize().background(Ink.bg).pointerInput(Unit) {}.systemBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp),
        Arrangement.spacedBy(20.dp), Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlainIcon(Icons.Rounded.KeyboardArrowDown, "Minimise") { player.expanded = false }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                if (video) Text("Playing from YouTube", color = Ink.text2, style = Type.labelMedium)
                Text(player.playlist?.name.orEmpty(), color = Ink.text, style = Type.labelLarge)
            }
            PlainIcon(Icons.Rounded.Close, "Stop music") { player.close() }
        }
        if (video) YouTubeVideo(Modifier.fillMaxWidth().aspectRatio(16f / 9).clip(round(14)))
        else Artwork(player.artworkUrl(track, 600), player.localImage(track), player.playlist?.colors ?: Brand.ember, if (short) 200.dp else 290.dp)

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(track.title, color = Ink.text, style = Type.headlineSmall, textAlign = TextAlign.Center)
            Text(track.artist, color = Ink.text2, style = Type.bodyLarge, textAlign = TextAlign.Center)
        }
        Column {
            // While dragging, show the finger's position and only seek on release.
            var drag by remember { mutableStateOf<Float?>(null) }
            val max = maxOf(player.duration, 1.0).toFloat()
            val at = drag ?: player.elapsed.toFloat().coerceIn(0f, max)
            Slider(at, { drag = it }, Modifier.semantics { contentDescription = "Position" }, valueRange = 0f..max, onValueChangeFinished = { drag?.let { player.seek(it.toDouble()) }; drag = null },
                colors = SliderDefaults.colors(thumbColor = if (video) Color.Red else Ink.ember, activeTrackColor = if (video) Color.Red else Ink.ember, inactiveTrackColor = Ink.high))
            Row {
                Text(durationString(at.toDouble()), Modifier.weight(1f), color = Ink.text2, style = Type.labelMedium)
                Text("-" + durationString(maxOf(0.0, player.duration - at)), color = Ink.text2, style = Type.labelMedium)
            }
        }
        Row(Modifier, Arrangement.spacedBy(32.dp), Alignment.CenterVertically) {
            RoundIconButton(Icons.Rounded.SkipPrevious, "Previous", size = 60.dp, container = Color.Transparent) { player.previous() }
            Box(Modifier.size(76.dp).pressable(CircleShape) { player.togglePlay() }.background(if (video) Brush.linearGradient(listOf(Color.Red, Color(0xFFD00000))) else Brush.linearGradient(Brand.ember)), Alignment.Center) {
                if (player.isLoading) CircularProgressIndicator(Modifier.size(32.dp), Color.White, strokeWidth = 3.dp)
                else Icon(if (player.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (player.isPlaying) "Pause" else "Play", Modifier.size(42.dp), Color.White)
            }
            RoundIconButton(Icons.Rounded.SkipNext, "Next", size = 60.dp, container = Color.Transparent) { player.next() }
        }
        val list = player.playlist
        val upcoming = list?.tracks.orEmpty().drop(player.index + 1).take(3)
        if (list != null && upcoming.isNotEmpty()) Column(Modifier.fillMaxWidth()) {
            Text("Up next", color = Ink.text, style = Type.titleMedium)
            upcoming.forEachIndexed { i, t ->
                Text("${t.title}  ·  ${t.artist}", Modifier.fillMaxWidth().clickable { player.jump(player.index + 1 + i) }.padding(vertical = 10.dp), color = Ink.text2, style = Type.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        player.message?.let { Text(it, color = Ink.red, style = Type.bodySmall, textAlign = TextAlign.Center) }
        Text(player.modeNote, color = Ink.text3, style = Type.bodySmall, textAlign = TextAlign.Center)
    }
}
