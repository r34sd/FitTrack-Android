package com.sabrothers.fittrack

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import com.sabrothers.fittrack.ui.Page
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch

lateinit var app: FitTrackApp
    private set

/** Owns the long-lived models, so notifications, services and the widget share them with the screens. */
class FitTrackApp : Application() {
    val scope = MainScope()
    lateinit var store: WorkoutStore
    lateinit var motion: MotionTracker
    lateinit var routes: RouteTracker
    lateinit var auto: AutoTracker
    lateinit var reminders: WaterReminders
    lateinit var player: MusicPlayer
    lateinit var library: MusicLibrary
    val timer by lazy { IntervalTimer(scope) }
    val finder by lazy { TrackFinder(scope) }

    /** Open pages on top of each tab. */
    val pages = List(6) { mutableStateListOf<Page>() }

    var foreground by mutableStateOf(false)
        private set
    /** The app is minimised to the small floating map. */
    var floating by mutableStateOf(false)
        private set
    var transferOpen by mutableStateOf(false)

    /** Set by the activity while it exists. */
    var permissionLauncher: ((Array<String>, () -> Unit) -> Unit)? = null

    private val asked by lazy { getSharedPreferences("permissions", Context.MODE_PRIVATE) }

    override fun onCreate() {
        super.onCreate()
        app = this
        getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(
            NotificationChannel(CHANNEL_SESSION, "Running session", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Shows the workout you're recording"
                setSound(null, null)
                enableVibration(false)
            },
            NotificationChannel(CHANNEL_WATER, "Water reminders", NotificationManager.IMPORTANCE_DEFAULT),
        ))
        store = WorkoutStore(this, scope)
        routes = RouteTracker(this)
        motion = MotionTracker(this)
        auto = AutoTracker(this)
        reminders = WaterReminders(this)
        library = MusicLibrary(this)
        player = MusicPlayer(this, scope)
        routes.updateAccess()

        scope.launch {
            var n = 0
            while (true) {
                if (foreground || routes.session != null || motion.session != null) {
                    Snapshot.sendApplyNotifications()
                    store.refreshDay()
                    routes.checkTest()
                    if (n++ % 5 == 0) auto.tick()
                }
                delay(1000)
            }
        }
        scope.launch {
            snapshotFlow { LiveInfo.current() }.conflate().collect {
                SessionService.publish(this@FitTrackApp, it)
                delay(1000)
            }
        }
        scope.launch {
            snapshotFlow { WidgetState.current() }.conflate().collect {
                FitWidget.update(this@FitTrackApp)
                delay(3000)
            }
        }
    }

    fun onForeground() {
        foreground = true
        store.refreshDay()
        routes.updateAccess()
        routes.restore()
        reminders.refreshAccess()
        reminders.schedule()
        motion.refresh()
        auto.importHistory()
        scope.launch { library.reload() }
        if (store.selectedTab == Tab.ROUTES) routes.locate(askIfNeeded = false)
    }

    fun onFloating(on: Boolean) {
        floating = on
        if (!on) return
        store.selectedTab = Tab.ROUTES
        // YouTube's player has to be visible to play.
        player.onBackground()
    }

    fun onBackground() {
        foreground = false
        // YouTube's rules don't allow its player to keep going in the background.
        player.onBackground()
        motion.updateListening()
        routes.idle()
    }

    // ---- Permissions ----

    fun wasAsked(permissions: Array<String>) = permissions.any { asked.getBoolean(it, false) }

    /** Requests [permissions] if any are missing, then calls [done] whatever the answer was. */
    fun ask(permissions: Array<String>, done: () -> Unit) {
        val missing = permissions.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        val launcher = permissionLauncher
        if (missing.isEmpty() || launcher == null) return done()
        launcher(permissions) {
            asked.edit { permissions.forEach { putBoolean(it, true) } }
            done()
        }
    }

    fun openSettings() = open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))

    fun openUrl(url: String) = open(Intent(Intent.ACTION_VIEW, url.toUri()))

    private fun open(intent: Intent) {
        try {
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: android.content.ActivityNotFoundException) {
            store.show("No app on this phone can open that.")
        }
    }

    /** A strong buzz for phase changes, felt even when the phone is in a pocket. */
    fun buzz() {
        @Suppress("DEPRECATION")
        getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createOneShot(350, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    companion object {
        const val CHANNEL_SESSION = "session"
        const val CHANNEL_WATER = "water"
        val NOTIFICATIONS = if (Build.VERSION.SDK_INT >= 33) arrayOf(android.Manifest.permission.POST_NOTIFICATIONS) else emptyArray()
    }
}
