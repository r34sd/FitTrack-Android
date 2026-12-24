package com.sabrothers.fittrack

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/** What a progress chart can show for an exercise. Each has its own chart, never two scales on one. */
enum class GymMetric(val label: String, val detail: String) {
    EST_MAX("Est. max", "Roughly the most you could lift once, worked out from your best set. It rises when you add weight or reps."),
    WEIGHT("Weight", "Your heaviest set in each session."),
    VOLUME("Volume", "Weight × reps, added up over all sets in each session."),
    REPS("Reps", "Your most reps in one set in each session."),
}

/** One workout's ticked-off sets of an exercise. */
data class ExerciseSession(val date: Long, val sets: List<SetEntry>) {
    /** The set with the highest estimated max or, without weights, the most reps. */
    val best: SetEntry get() = sets.maxWith(compareBy({ estimatedMax(it) }, { it.reps }))

    /** Zero means there is nothing to plot. */
    fun value(m: GymMetric): Double = when (m) {
        GymMetric.EST_MAX -> sets.maxOf { estimatedMax(it) }
        GymMetric.WEIGHT -> sets.maxOf { it.weight }
        GymMetric.VOLUME -> sets.sumOf { it.weight * it.reps }
        GymMetric.REPS -> sets.maxOf { it.reps }.toDouble()
    }
}

/** [sessions] are oldest first. */
data class ExerciseProgress(val name: String, val muscle: MuscleGroup, val sessions: List<ExerciseSession>) {
    /** Bodyweight moves are measured in reps, since the weight entered is only what was added. */
    val metrics: List<GymMetric> get() {
        val weighted = sessions.any { it.value(GymMetric.WEIGHT) > 0 }
        return when {
            !weighted -> listOf(GymMetric.REPS)
            exerciseNamed(name)?.equipment == Equipment.BODYWEIGHT -> listOf(GymMetric.REPS, GymMetric.WEIGHT)
            else -> listOf(GymMetric.EST_MAX, GymMetric.WEIGHT, GymMetric.VOLUME)
        }
    }

    /** The latest sessions that have a value to show. */
    fun points(m: GymMetric, limit: Int = 20): List<ExerciseSession> = sessions.filter { it.value(m) > 0 }.takeLast(limit)
}

/** Epley's formula. */
fun estimatedMax(s: SetEntry): Double = if (s.reps <= 1) s.weight * s.reps else s.weight * (1 + s.reps / 30.0)

/** Every strength exercise done, the most recent first. */
fun gymProgress(workouts: List<Workout>): List<ExerciseProgress> {
    val byName = LinkedHashMap<String, Pair<MuscleGroup, MutableList<ExerciseSession>>>()
    for (w in workouts.sortedByDescending { it.start }) {
        for ((name, items) in w.exercises.filter { it.muscle != MuscleGroup.CARDIO }.groupBy { it.name }) {
            val sets = items.flatMap { it.sets }.filter { it.done && it.reps > 0 }
            if (sets.isNotEmpty()) byName.getOrPut(name) { items[0].muscle to mutableListOf() }.second += ExerciseSession(w.start, sets)
        }
    }
    return byName.map { (name, v) -> ExerciseProgress(name, v.first, v.second.reversed()) }
}

data class AxisScale(val bottom: Double, val top: Double, val step: Double)

/** Tidy axis limits around the values. It doesn't start at zero, because changes in strength are small. */
fun axisScale(values: List<Double>, minStep: Double): AxisScale {
    var lo = values.min()
    var hi = values.max()
    if (hi - lo < minStep) { val pad = maxOf(hi * 0.05, minStep); lo -= pad; hi += pad }
    val raw = (hi - lo) / 3
    val p = 10.0.pow(floor(log10(raw)))
    val step = maxOf(minStep, listOf(1.0, 2.0, 5.0, 10.0).first { it * p >= raw * 0.999 } * p)
    return AxisScale(maxOf(0.0, floor(lo / step) * step), ceil(hi / step) * step, step)
}
