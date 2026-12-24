package com.sabrothers.fittrack

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/** What's running right now, for the notification and the widget. */
data class LiveInfo(
    val kind: Kind,
    val title: String,
    /** Session start shifted by paused time, so a clock counting from here shows the moving time. */
    val timerStart: Long,
    /** Set while paused: the frozen moving time in seconds. */
    val pausedSec: Double? = null,
    /** Value and label pairs, most important first. */
    val metrics: List<Pair<String, String>>,
    /** What's left of the line being followed. */
    val guide: String? = null,
) {
    enum class Kind(val label: String, val tab: Int) {
        GPS("GPS", Tab.ROUTES), SENSORS("Sensors", Tab.WORKOUTS), STRENGTH("Strength", Tab.WORKOUTS)
    }

    companion object {
        fun guideText(g: PathGuide, km: Boolean): String? {
            val p = g.progress ?: return null
            val goal = if (g.back) "start" else "end"
            return when {
                p.arrived -> "You're at the $goal"
                p.offPath -> "${distanceString(p.offBy, km)} off, head ${compassPoint(p.direction)}"
                else -> "${distanceString(p.remaining, km)} to $goal"
            }
        }

        fun current(): LiveInfo? {
            val km = app.store.useKg
            app.routes.session?.let { s ->
                val metrics = mutableListOf(distanceString(s.distance, km) to "distance")
                if (s.type == ActivityType.CYCLING) metrics += speedString(s.speed, km) to if (km) "km/h" else "mph"
                else metrics += paceString(s.speed?.takeIf { it > 0.3 }?.let { 1 / it }, km) to if (km) "/km" else "/mi"
                if (s.steps > 0) metrics += grouped(s.steps) to "steps"
                return LiveInfo(Kind.GPS, s.type.label, s.start + s.pausedTotal, s.pausedAt?.let { s.movingSec(it) },
                    metrics.filter { it.first != "–" }, s.guide?.let { guideText(it, km) })
            }
            app.motion.session?.let { s ->
                return LiveInfo(Kind.SENSORS, s.type.label, s.start, null, listOf(
                    grouped(s.steps) to "steps", distanceString(s.distance, km) to "distance",
                    paceString(s.pace, km) to if (km) "/km" else "/mi",
                ).filter { it.first != "–" })
            }
            app.store.active?.let { w ->
                return LiveInfo(Kind.STRENGTH, w.name, w.start, null, listOf("${w.completedSets}" to "sets"))
            }
            return null
        }
    }
}

/** Keeps GPS and sensor sessions recording with the screen off, and shows them on the lock screen. */
class SessionService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_PAUSE) {
            app.routes.togglePause()
            return START_NOT_STICKY
        }
        val type = if (app.routes.session != null) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                   else ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH
        try {
            ServiceCompat.startForeground(this, NOTIFICATION, notification(this, LiveInfo.current()), type)
        } catch (e: Exception) {
            // Android can refuse (permission just revoked, app sent to the background). Recording goes on while the app is open.
            Log.e("FitTrack", "Couldn't keep the session running in the background", e)
            app.store.show("Keep FitTrack open: Android won't let it record in the background right now.")
            stopSelf()
            return START_NOT_STICKY
        }
        if (LiveInfo.current() == null) stopSelf()
        else if (wakeLock == null) {
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FitTrack:session").apply { acquire(12 * 3_600_000L) }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
        super.onDestroy()
    }

    companion object {
        private const val NOTIFICATION = 1
        private const val ACTION_PAUSE = "pause"

        /** Pauses or resumes the GPS session. */
        fun pauseIntent(context: Context): PendingIntent = PendingIntent.getService(
            context, 2, Intent(context, SessionService::class.java).setAction(ACTION_PAUSE), PendingIntent.FLAG_IMMUTABLE,
        )

        fun start(context: Context) {
            app.ask(FitTrackApp.NOTIFICATIONS) {
                if (LiveInfo.current() != null) {
                    ContextCompat.startForegroundService(context, Intent(context, SessionService::class.java))
                }
            }
        }

        /** Mirrors the running session in the notification, and clears it when the session ends. */
        fun publish(context: Context, info: LiveInfo?) {
            val manager = context.getSystemService(NotificationManager::class.java)
            if (info == null) {
                context.stopService(Intent(context, SessionService::class.java))
                manager.cancel(NOTIFICATION)
            } else manager.notify(NOTIFICATION, notification(context, info))
        }

        private fun notification(context: Context, info: LiveInfo?): Notification {
            val open = PendingIntent.getActivity(
                context, 1, MainActivity.intent(context, info?.kind?.tab ?: Tab.TODAY),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val b = NotificationCompat.Builder(context, FitTrackApp.CHANNEL_SESSION)
                .setSmallIcon(R.drawable.ic_dumbbell)
                .setColor(0xFFFF6A45.toInt())
                .setContentIntent(open)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(NotificationCompat.CATEGORY_WORKOUT)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                // Android 16+: shows as a Live Update (status bar chip, top of the lock screen).
                .setRequestPromotedOngoing(true)
            if (info == null) return b.setContentTitle("FitTrack").build()

            val paused = info.pausedSec
            b.setContentTitle(if (paused == null) "${info.title} · ${info.kind.label}" else "${info.title} · Paused at ${durationString(paused)}")
                .setContentText((listOfNotNull(info.guide) + info.metrics.map { (v, l) -> if (l == "distance") v else "$v $l" }).joinToString("  ·  "))
            if (paused == null) b.setWhen(info.timerStart).setUsesChronometer(true).setShowWhen(true)
            else b.setShowWhen(false)
            if (info.kind == LiveInfo.Kind.GPS) {
                b.addAction(0, if (paused == null) "Pause" else "Resume", pauseIntent(context))
            }
            return b.build()
        }
    }
}
