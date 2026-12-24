package com.sabrothers.fittrack.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sabrothers.fittrack.*
import kotlinx.coroutines.delay

/** A page opened on top of a tab. */
sealed interface Page {
    data class Detail(val workout: Workout) : Page
    data class Mix(val playlist: Playlist) : Page
    data object MyMusic : Page
}

private class TabItem(val label: String, val icon: ImageVector)

private val tabs = listOf(
    TabItem("Today", Icons.Rounded.Home), TabItem("Workouts", Icons.Rounded.FitnessCenter), TabItem("Routes", Icons.Rounded.Map),
    TabItem("Timer", Icons.Rounded.Timer), TabItem("Music", Icons.Rounded.MusicNote), TabItem("You", Icons.Rounded.AccountCircle),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppRoot() {
    val store = app.store
    val holder = rememberSaveableStateHolder()
    val floating = app.floating
    BackHandler(store.selectedTab != Tab.TODAY) { store.selectedTab = Tab.TODAY }

    Box(Modifier.fillMaxSize().background(Ink.bg)) {
        Column {
            Box(Modifier.weight(1f)) {
                Crossfade(store.selectedTab, animationSpec = tween(200), label = "tab") { tab ->
                    val pages = app.pages[tab]
                    val page = pages.lastOrNull()
                    // Keeps scroll positions when switching tabs.
                    holder.SaveableStateProvider("$tab/${pages.size}") {
                        val back = { pages.removeLastOrNull(); Unit }
                        when (page) {
                            is Page.Detail -> WorkoutDetail(page.workout, back)
                            is Page.Mix -> PlaylistPage(page.playlist, back)
                            Page.MyMusic -> MyMusicPage(back)
                            null -> when (tab) {
                                Tab.TODAY -> TodayScreen()
                                Tab.WORKOUTS -> WorkoutsScreen()
                                Tab.ROUTES -> RoutesScreen()
                                Tab.TIMER -> TimerScreen()
                                Tab.MUSIC -> MusicScreen()
                                else -> YouScreen()
                            }
                        }
                    }
                }
                if (!floating) {
                    PlayerBubble(Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = 10.dp))
                    ToastHost(Modifier.align(Alignment.BottomCenter))
                }
            }
            if (!floating && !WindowInsets.isImeVisible) {
                MiniPlayer()
                TabBar()
            }
        }
        if (!floating) NowPlaying()
    }
    if (floating) return

    val library = app.library
    library.sharedSong?.let { song ->
        ConfirmDialog("Added to My Music", "\"${song.title}\" by ${song.artist} is saved in FitTrack and plays with the screen locked.", "Play now", destructive = false, dismiss = "Later", onDismiss = { library.sharedSong = null }) {
            app.player.playLocal(library.songs, library.songs.indexOfFirst { it.file == song.file }.coerceAtLeast(0))
        }
    }
    library.shareProblem?.let { ConfirmDialog("Couldn't add the song", it, "OK", destructive = false, dismiss = "Close", onDismiss = { library.shareProblem = null }) {} }
}

@Composable
private fun TabBar() = Column(Modifier.background(Ink.bg)) {
    HairlineDivider()
    Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        tabs.forEachIndexed { i, t ->
            val on = app.store.selectedTab == i
            val bg by animateColorAsState(if (on) Ink.raised else Color.Transparent, label = "tab")
            Row(
                Modifier.semantics { selected = on; contentDescription = t.label }
                    .pressable(Pill, role = Role.Tab, haptic = HapticFeedbackType.SegmentTick) { if (on) app.pages[i].clear() else app.store.selectedTab = i }
                    .background(bg).height(48.dp).padding(horizontal = if (on) 14.dp else 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(t.icon, null, Modifier.size(24.dp), if (on) Ink.ember else Ink.text2)
                AnimatedVisibility(on) { Text(t.label, Modifier.padding(start = 8.dp), color = Ink.text, style = Type.labelLarge, maxLines = 1, softWrap = false) }
            }
        }
    }
}

@Composable
private fun ToastHost(modifier: Modifier) {
    val store = app.store
    val toast = store.toast
    // Remember the last message so it stays readable while sliding out.
    var shown by remember { mutableStateOf<Toast?>(null) }
    if (toast != null) shown = toast
    LaunchedEffect(toast) {
        if (toast == null) return@LaunchedEffect
        delay(if (toast.action != null) 6000 else 4000)
        if (store.toast === toast) store.toast = null
    }
    AnimatedVisibility(toast != null, modifier, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
        val t = shown ?: return@AnimatedVisibility
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp).fillMaxWidth().clip(round(18)).background(Ink.high).border(1.dp, Ink.hairline, round(18))
                .semantics { liveRegion = LiveRegionMode.Polite }.padding(start = 18.dp, end = 8.dp).heightIn(min = 52.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(t.message, Modifier.weight(1f).padding(vertical = 10.dp), color = Ink.text, style = Type.bodyMedium)
            if (t.actionTitle != null) PlainButton(t.actionTitle, color = Ink.ember) { t.action?.invoke(); if (store.toast === t) store.toast = null }
        }
    }
}
