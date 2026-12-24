package com.sabrothers.fittrack

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SweepGradient
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.core.graphics.createBitmap

/** Everything the home screen widget shows. */
data class WidgetState(
    val minutes: Int, val goal: Int, val calories: Int, val water: Int, val waterGoal: Int, val streak: Int,
    val steps: Int?, val stepGoal: Int, val distance: String, val live: LiveInfo?,
) {
    companion object {
        fun current(): WidgetState {
            val s = app.store
            val m = app.motion
            return WidgetState(
                s.todayMinutes, s.dailyGoalMinutes, s.todayCalories, s.waterGlasses, s.body.waterGoal, s.dayStreak,
                if (m.access == Access.ALLOWED) m.stepsToday else null, s.stepGoal, distanceString(m.distanceToday, s.useKg), LiveInfo.current(),
            )
        }
    }
}

class FitWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        app.store.refreshDay()
        ids.forEach { render(context, manager, it) }
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle?) =
        render(context, manager, id)

    companion object {
        private const val EMBER = 0xFFFF6A45.toInt()
        private const val GOLD = 0xFFE6C07E.toInt()

        fun update(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            manager.getAppWidgetIds(ComponentName(context, FitWidget::class.java)).forEach { render(context, manager, it) }
        }

        private fun render(context: Context, manager: AppWidgetManager, id: Int) {
            val state = WidgetState.current()
            val views = if (Build.VERSION.SDK_INT >= 31) RemoteViews(mapOf(
                SizeF(110f, 110f) to views(context, state, R.layout.widget_small),
                SizeF(250f, 110f) to views(context, state, R.layout.widget_medium),
            )) else {
                val wide = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) >= 240
                views(context, state, if (wide) R.layout.widget_medium else R.layout.widget_small)
            }
            manager.updateAppWidget(id, views)
        }

        private fun views(context: Context, s: WidgetState, layout: Int) = RemoteViews(context.packageName, layout).apply {
            val medium = layout == R.layout.widget_medium
            setOnClickPendingIntent(android.R.id.background, PendingIntent.getActivity(
                context, 20, MainActivity.intent(context, s.live?.kind?.tab ?: Tab.TODAY),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ))
            setViewVisibility(R.id.today, if (s.live == null) View.VISIBLE else View.GONE)
            setViewVisibility(R.id.live, if (s.live == null) View.GONE else View.VISIBLE)

            val live = s.live
            if (live != null) {
                val paused = live.pausedSec
                setTextViewText(R.id.live_status, if (paused == null) "● LIVE · ${live.kind.label.uppercase()}" else "● PAUSED")
                setTextColor(R.id.live_status, if (paused == null) EMBER else GOLD)
                setTextViewText(R.id.live_title, live.title)
                val base = SystemClock.elapsedRealtime() -
                    (paused?.let { (it * 1000).toLong() } ?: (System.currentTimeMillis() - live.timerStart))
                setChronometer(R.id.live_clock, base, null, paused == null)
                setTextViewText(R.id.live_metrics,
                    live.metrics.take(if (medium) 3 else 1).joinToString("   ") { (v, l) -> "$v $l" })
                return@apply
            }

            setImageViewBitmap(R.id.ring, ring(s.minutes.toFloat() / maxOf(s.goal, 1)))
            setContentDescription(R.id.ring, "${s.minutes} of ${s.goal} minutes")
            setTextViewText(R.id.minutes, "${s.minutes}")
            setTextViewText(R.id.goal, "of ${s.goal} min")
            if (medium) {
                setViewVisibility(R.id.steps_row, if (s.steps != null) View.VISIBLE else View.GONE)
                setTextViewText(R.id.steps, "${grouped(s.steps ?: 0)} steps")
                setTextViewText(R.id.distance, s.distance)
                setProgressBar(R.id.steps_bar, maxOf(s.stepGoal, 1), s.steps ?: 0, false)
                setTextViewText(R.id.calories, "${s.calories} kcal")
                setTextViewText(R.id.water, "${s.water}/${s.waterGoal} glasses")
                setTextViewText(R.id.streak, if (s.streak == 1) "1 day streak" else "${s.streak} days streak")
            } else {
                setTextViewText(R.id.footer, if (s.steps != null) "${grouped(s.steps)} steps" else "${s.calories} kcal")
            }
        }

        private fun ring(progress: Float): Bitmap {
            val size = 300f
            val stroke = 30f
            val bitmap = createBitmap(size.toInt(), size.toInt())
            val canvas = Canvas(bitmap)
            val box = RectF(stroke / 2 + 2, stroke / 2 + 2, size - stroke / 2 - 2, size - stroke / 2 - 2)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = stroke
                strokeCap = Paint.Cap.ROUND
                color = 0x14FFFFFF
            }
            canvas.drawOval(box, paint)
            if (progress > 0) {
                paint.color = -1
                paint.shader = SweepGradient(size / 2, size / 2, intArrayOf(0xFFFF8A4C.toInt(), 0xFFFF3D71.toInt(), 0xFFFF8A4C.toInt()), floatArrayOf(0f, 0.85f, 1f))
                    .apply { setLocalMatrix(Matrix().apply { setRotate(-90f, size / 2, size / 2) }) }
                canvas.drawArc(box, -90f, 360 * progress.coerceAtMost(1f), false, paint)
            }
            return bitmap
        }
    }
}
