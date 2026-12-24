package com.sabrothers.fittrack

import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.core.content.IntentCompat
import com.sabrothers.fittrack.ui.AppRoot
import com.sabrothers.fittrack.ui.FitTrackTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val waiting = ArrayDeque<Pair<Array<String>, () -> Unit>>()
    private val requestPermissions: ActivityResultLauncher<Array<String>> = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        waiting.removeFirstOrNull()?.second?.invoke()
        waiting.firstOrNull()?.let { launchRequest(it.first) }
    }
    // Android shows one permission question at a time, so requests queue up.
    private val launcher: (Array<String>, () -> Unit) -> Unit = { permissions: Array<String>, done: () -> Unit ->
        waiting += permissions to done
        if (waiting.size == 1) launchRequest(permissions)
    }

    private fun launchRequest(permissions: Array<String>) { requestPermissions.launch(permissions) }

    override fun onCreate(savedInstanceState: Bundle?) {
        val dark = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(dark, dark)
        super.onCreate(savedInstanceState)
        app.permissionLauncher = launcher
        addOnPictureInPictureModeChangedListener { app.onFloating(it.isInPictureInPictureMode) }
        setContent {
            // YouTube stops when the screen locks, and an interval timer is no use on a dark screen.
            val keepOn = (app.player.mode == MusicPlayer.Mode.YOUTUBE && app.player.isPlaying) || app.timer.running || app.transferOpen
            LaunchedEffect(keepOn) {
                if (keepOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            val recording = app.routes.session != null
            val paused = app.routes.isPaused
            LaunchedEffect(recording, paused) { if (canFloat) setPictureInPictureParams(floatingMap(recording, paused)) }
            FitTrackTheme { AppRoot() }
        }
        if (savedInstanceState == null) handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    // ---- Floating map while a GPS session is recording ----

    private val canFloat by lazy { packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) }

    private fun floatingMap(recording: Boolean, paused: Boolean): PictureInPictureParams {
        val label = if (paused) "Resume" else "Pause"
        val icon = Icon.createWithResource(this, if (paused) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause)
        return PictureInPictureParams.Builder().setAspectRatio(Rational(4, 5))
            .setActions(if (recording) listOf(RemoteAction(icon, label, label, SessionService.pauseIntent(this))) else emptyList())
            .apply { if (Build.VERSION.SDK_INT >= 31) setAutoEnterEnabled(recording).setSeamlessResizeEnabled(false) }
            .build()
    }

    /** Before Android 12 the app has to ask for the floating window itself. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT >= 31 || !canFloat || app.routes.session == null || waiting.isNotEmpty()) return
        try {
            enterPictureInPictureMode(floatingMap(true, app.routes.isPaused))
        } catch (e: IllegalStateException) {
            // Turned off for FitTrack in the phone's settings. The notification still shows the session.
            android.util.Log.w("FitTrack", "No floating map", e)
        }
    }

    override fun onStart() {
        super.onStart()
        app.onForeground()
    }

    override fun onStop() {
        // Turning the phone also stops the activity; that isn't leaving the app.
        if (!isChangingConfigurations) app.onBackground()
        super.onStop()
    }

    override fun onDestroy() {
        if (app.permissionLauncher === launcher) app.permissionLauncher = null
        super.onDestroy()
    }

    private fun handle(intent: Intent) {
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val shared: List<Uri> = when (intent.action) {
            Intent.ACTION_VIEW -> listOfNotNull(intent.data)
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> {
                intent.getIntExtra(TAB, -1).takeIf { it in Tab.TODAY..Tab.YOU }?.let { app.store.selectedTab = it }
                return
            }
        }
        app.scope.launch { app.library.receiveShared(shared) }
    }

    companion object {
        private const val TAB = "tab"

        fun intent(context: Context, tab: Int): Intent =
            Intent(context, MainActivity::class.java).putExtra(TAB, tab).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
