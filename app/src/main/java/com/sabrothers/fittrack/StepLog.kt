package com.sabrothers.fittrack

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Turns the phone's step counter (which only reports steps since the last restart) into steps per day.
 * Immutable: [add] returns the updated log.
 */
@Serializable
data class StepLog(
    /** ISO day → steps. */
    val days: Map<String, Int> = emptyMap(),
    /** Every step ever seen; never goes down, so differences measure a stretch of time. */
    val total: Long = 0,
    val lastCounter: Long? = null,
    val lastBoot: Int = 0,
    val lastTime: Long = 0,
) {
    fun steps(day: LocalDate) = days[day.toString()] ?: 0

    fun add(counter: Long, boot: Int, now: Long, zone: ZoneId = ZoneId.systemDefault()): StepLog {
        val previous = lastCounter ?: return copy(lastCounter = counter, lastBoot = boot, lastTime = now)
        // After a restart the counter begins again from zero.
        val delta = if (boot != lastBoot || counter < previous) counter else counter - previous
        val updated = days.toMutableMap()
        if (delta > 0) spread(delta, minOf(lastTime, now), now, zone).forEach { (day, n) ->
            updated.merge(day.toString(), n, Int::plus)
        }
        val oldest = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().minusDays(KEEP_DAYS).toString()
        return StepLog(updated.filterKeys { it >= oldest }, total + delta, counter, boot, now)
    }

    /** Splits steps over the days between two readings, in proportion to time. */
    private fun spread(steps: Long, from: Long, to: Long, zone: ZoneId): Map<LocalDate, Int> {
        val last = to.toLocalDate(zone)
        var day = maxOf(from.toLocalDate(zone), last.minusDays(KEEP_DAYS))
        if (day == last) return mapOf(last to steps.toInt())
        val out = LinkedHashMap<LocalDate, Int>()
        var left = steps
        while (day < last) {
            val dayStart = day.atStartOfDay(zone).toInstant().toEpochMilli()
            val dayEnd = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val share = steps * (dayEnd - maxOf(from, dayStart)) / maxOf(1, to - from)
            out[day] = share.coerceIn(0, left).toInt()
            left -= out.getValue(day)
            day = day.plusDays(1)
        }
        out[last] = left.toInt()
        return out
    }

    companion object { const val KEEP_DAYS = 10L }
}

/** A recognised change of movement, with the step total at that moment. */
@Serializable
data class MovementEvent(val kind: Movement, val time: Long, val stepTotal: Long)

enum class Movement(val label: String, val activity: ActivityType? = null) {
    RUNNING("Running", ActivityType.RUNNING), CYCLING("Cycling", ActivityType.CYCLING),
    WALKING("Walking", ActivityType.WALKING), VEHICLE("In a vehicle"), STILL("Still"),
}

data class MovementSegment(val kind: ActivityType, val start: Long, val end: Long, val steps: Int) {
    val minutes: Double get() = (end - start) / 60_000.0
}

object Movements {
    /**
     * Continuous walks, runs and rides that finished before [until]. Short breaks (under 3 minutes) are bridged,
     * and stretches too short or too slow to be a workout are dropped.
     */
    fun segments(events: List<MovementEvent>, until: Long): List<MovementSegment> {
        class Open(val kind: ActivityType, val start: Long, var end: Long, val from: Long, var to: Long)
        val sorted = events.sortedBy { it.time }
        val merged = ArrayList<Open>()
        sorted.forEachIndexed { i, e ->
            val kind = e.kind.activity ?: return@forEachIndexed
            // No later event means it is still going on: leave it for next time.
            val next = sorted.getOrNull(i + 1)
            val end = next?.time ?: Long.MAX_VALUE
            val to = next?.stepTotal ?: e.stepTotal
            val last = merged.lastOrNull()
            if (last != null && last.kind == kind && last.end != Long.MAX_VALUE && e.time - last.end < BRIDGE_MS) {
                last.end = end
                last.to = to
            } else merged += Open(kind, e.time, end, e.stepTotal, to)
        }
        return merged.filter { it.end <= until - BRIDGE_MS }
            .map { MovementSegment(it.kind, it.start, it.end, (it.to - it.from).coerceAtLeast(0).toInt()) }
            .filter {
                when (it.kind) {
                    ActivityType.CYCLING -> it.minutes >= 8
                    ActivityType.RUNNING -> it.minutes >= 5 && it.steps / it.minutes >= 45
                    else -> it.minutes >= 10 && it.steps / it.minutes >= 45
                }
            }
    }

    private const val BRIDGE_MS = 180_000L
}
