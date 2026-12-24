package com.sabrothers.fittrack

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import kotlin.math.roundToInt

/**
 * Automatic tracking:
 *  • logs finished walks, runs and rides that the phone recognised, even while the app was closed,
 *  • starts GPS tracking when you start moving with FitTrack open,
 *  • auto-pauses a GPS session while you stand still.
 */
class AutoTracker(context: Context) {
    private val prefs = context.getSharedPreferences("auto", Context.MODE_PRIVATE)

    var importEnabled by Saved(prefs.getBoolean("import", true)) { v -> prefs.edit { putBoolean("import", v) } }
    var autoStart by Saved(prefs.getBoolean("start", true)) { v -> prefs.edit { putBoolean("start", v) } }
    var autoPause by Saved(prefs.getBoolean("pause", true)) { v -> prefs.edit { putBoolean("pause", v) } }
    var lastImportCount by mutableStateOf<Int?>(null)
        private set

    private var movingKind: ActivityType? = null
    private var movingSince = 0L

    /** Logs any untracked movement since the last check. */
    fun importHistory() {
        if (!importEnabled || app.motion.access != Access.ALLOWED) return
        val now = System.currentTimeMillis()
        val checked = prefs.getLong("checked", 0)
        val store = app.store
        val added = Movements.segments(app.motion.movementEvents, now)
            .filter { it.end > checked }
            .filter { seg ->
                // Skip anything that overlaps a session you already have.
                store.workouts.none { w -> w.start < seg.end && (w.end ?: (w.start + w.activeMinutes * 60_000L)) > seg.start }
            }
            .map { seg ->
                val minutes = maxOf(1, seg.minutes.roundToInt())
                val onFoot = seg.kind != ActivityType.CYCLING
                Workout(
                    "${seg.kind.label} · auto", seg.start, seg.end, activity = seg.kind, loggedMinutes = minutes,
                    loggedCalories = store.estimateCalories(seg.kind, minutes),
                    steps = seg.steps.takeIf { onFoot },
                    distanceMeters = if (onFoot) seg.steps * (store.profile.heightCm ?: 170.0) / 100 *
                        (if (seg.kind == ActivityType.RUNNING) 0.65 else 0.414) else null,
                    autoDetected = true,
                )
            }
        // segments() leaves out anything that ended in the last few minutes; look at that again next time.
        prefs.edit { putLong("checked", now - 180_000) }
        if (added.isNotEmpty()) {
            store.insert(*added.toTypedArray())
            store.show("Auto-tracked ${added.size} session${if (added.size == 1) "" else "s"} from your movement")
        }
        lastImportCount = added.size
    }

    /** Called every few seconds while the app is open or a session is recording. */
    fun tick() {
        val now = System.currentTimeMillis()
        val movement = app.motion.movement
        val kind = movement?.activity
        if (kind != movingKind) { movingKind = kind; movingSince = now }

        val routes = app.routes
        val s = routes.session
        if (s != null) {
            val stillFor = now - s.lastMovedAt
            if (autoPause && s.testSeconds == null) {
                if (stillFor >= 45_000 && s.pausedAt == null && routes.hasFreshFix) routes.setAutoPaused(true)
                else if (stillFor < 10_000 && s.autoPaused) routes.setAutoPaused(false)
            }
            // An auto-started session ends itself after 5 minutes still, or once you get in a vehicle.
            if (s.autoStarted && (stillFor >= 300_000 || movement == Movement.VEHICLE)) {
                routes.finish()?.let { app.store.logRoute(it) }
            }
            return
        }

        // Android only allows GPS tracking to begin while the app is on screen.
        if (!autoStart || !app.foreground || kind == null || now - movingSince < 90_000) return
        if (routes.access != Access.ALLOWED || app.store.active != null || app.motion.session != null) return
        routes.start(kind, auto = true)
        movingSince = now
        app.store.show("Started tracking your ${kind.label.lowercase()} automatically", "Cancel") { routes.discard() }
    }
}
