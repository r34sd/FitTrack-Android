package com.sabrothers.fittrack

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import java.time.LocalDateTime
import java.time.ZoneId

/** "Drink some water" notifications through the day, with a "Drank a glass" button. */
class WaterReminders(private val context: Context) {
    private val prefs = context.getSharedPreferences("water", Context.MODE_PRIVATE)
    private val alarms = context.getSystemService(AlarmManager::class.java)

    var enabled by Saved(prefs.getBoolean("on", false)) { v -> prefs.edit { putBoolean("on", v) }; schedule() }
    var intervalMinutes by Saved(prefs.getInt("interval", 90)) { v -> prefs.edit { putInt("interval", v) }; schedule() }
    var startHour by Saved(prefs.getInt("start", 8)) { v -> prefs.edit { putInt("start", v) }; schedule() }
    var endHour by Saved(prefs.getInt("end", 22)) { v -> prefs.edit { putInt("end", v) }; schedule() }
    var allowed by mutableStateOf(false)
        private set

    init { refreshAccess() }

    fun refreshAccess() { allowed = NotificationManagerCompat.from(context).areNotificationsEnabled() }

    /** Turns reminders on, asking for notification permission if needed. */
    fun turnOn(onRefused: () -> Unit) = app.ask(FitTrackApp.NOTIFICATIONS) {
        refreshAccess()
        enabled = allowed
        if (!allowed) onRefused()
    }

    /** Sets the alarm for the next reminder; each reminder sets the one after it. */
    fun schedule() {
        val alarm = broadcast(ACTION_REMIND, 10)
        if (!enabled) return alarms.cancel(alarm)
        val next = nextReminder(LocalDateTime.now(), startHour, endHour, intervalMinutes)
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), alarm)
    }

    fun snooze() = alarms.setAndAllowWhileIdle(
        AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + 30 * 60_000, broadcast(ACTION_SNOOZED, 11),
    )

    fun remind(snoozed: Boolean = false) {
        val glasses = app.store.waterGlasses
        val goal = app.store.body.waterGoal
        if (!enabled || glasses >= goal) return // goal met today: no more nagging
        val text = when {
            snoozed -> "Snoozed reminder: time for that glass of water."
            glasses == 0 -> "Start your day hydrated: aim for $goal glasses today."
            else -> "You've had $glasses of $goal glasses today. A glass now keeps you on track."
        }
        val open = PendingIntent.getActivity(context, 12, MainActivity.intent(context, Tab.TODAY), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        context.getSystemService(NotificationManager::class.java).notify(NOTIFICATION,
            NotificationCompat.Builder(context, FitTrackApp.CHANNEL_WATER)
                .setSmallIcon(R.drawable.ic_drop)
                .setColor(0xFF5CD6E8.toInt())
                .setContentTitle("Stay hydrated 💧")
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setContentIntent(open)
                .setAutoCancel(true)
                .addAction(0, "Drank a glass 💧", broadcast(ACTION_DRANK, 13))
                .addAction(0, "Remind me in 30 min", broadcast(ACTION_SNOOZE, 14))
                .build())
    }

    private fun broadcast(action: String, code: Int): PendingIntent = PendingIntent.getBroadcast(
        context, code, Intent(context, WaterReceiver::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        const val NOTIFICATION = 2
        const val ACTION_REMIND = "com.sabrothers.fittrack.WATER"
        const val ACTION_SNOOZED = "com.sabrothers.fittrack.WATER_SNOOZED"
        const val ACTION_DRANK = "com.sabrothers.fittrack.WATER_DRANK"
        const val ACTION_SNOOZE = "com.sabrothers.fittrack.WATER_SNOOZE"

        fun nextReminder(now: LocalDateTime, startHour: Int, endHour: Int, intervalMinutes: Int): LocalDateTime {
            val today = now.toLocalDate()
            var t = today.atTime(startHour, 0)
            val end = today.atTime(maxOf(startHour + 1, endHour).coerceAtMost(23), 0)
            while (t <= end) {
                if (t > now.plusMinutes(1)) return t
                t = t.plusMinutes(maxOf(30, intervalMinutes).toLong())
            }
            return today.plusDays(1).atTime(startHour, 0)
        }
    }
}

class WaterReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reminders = app.reminders
        app.store.refreshDay()
        when (intent.action) {
            WaterReminders.ACTION_REMIND -> { reminders.remind(); reminders.schedule() }
            WaterReminders.ACTION_SNOOZED -> reminders.remind(snoozed = true)
            WaterReminders.ACTION_DRANK -> app.store.changeWater(1)
            WaterReminders.ACTION_SNOOZE -> reminders.snooze()
            // Alarms and movement recognition don't survive a restart or an app update.
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIMEZONE_CHANGED -> {
                reminders.schedule()
                app.motion.refresh()
            }
        }
        if (intent.action == WaterReminders.ACTION_DRANK || intent.action == WaterReminders.ACTION_SNOOZE) {
            context.getSystemService(NotificationManager::class.java).cancel(WaterReminders.NOTIFICATION)
        }
        FitWidget.update(context)
    }
}
