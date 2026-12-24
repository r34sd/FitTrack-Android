package com.sabrothers.fittrack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GymProgressTest {
    private fun set(reps: Int, weight: Double, done: Boolean = true) = SetEntry(reps, weight, done)
    private fun workout(at: Long, name: String, vararg sets: SetEntry, muscle: MuscleGroup = MuscleGroup.CHEST) =
        Workout("w", at, exercises = listOf(WorkoutExercise(name, muscle, sets.toList())))

    @Test fun values() {
        assertEquals(100.0, estimatedMax(set(1, 100.0)), 0.001)
        assertEquals(80.0, estimatedMax(set(10, 60.0)), 0.001)
        val s = ExerciseSession(0, listOf(set(10, 60.0), set(5, 65.0)))
        assertEquals(80.0, s.value(GymMetric.EST_MAX), 0.001)
        assertEquals(65.0, s.value(GymMetric.WEIGHT), 0.001)
        assertEquals(925.0, s.value(GymMetric.VOLUME), 0.001)
        assertEquals(60.0, s.best.weight, 0.001)
    }

    @Test fun sessionsAreGroupedAndOrdered() {
        val p = gymProgress(listOf(
            workout(3, "Bench Press", set(8, 50.0), set(8, 90.0, done = false)),
            workout(2, "Push-up", set(20, 0.0)),
            workout(1, "Bench Press", set(8, 45.0)),
            workout(4, "Cycling", set(20, 0.0), muscle = MuscleGroup.CARDIO),
            workout(5, "Squat", set(0, 50.0)),
        ))
        assertEquals(listOf("Bench Press", "Push-up"), p.map { it.name })
        assertEquals(listOf(45.0, 50.0), p[0].points(GymMetric.WEIGHT).map { it.value(GymMetric.WEIGHT) })
        assertEquals(listOf(GymMetric.EST_MAX, GymMetric.WEIGHT, GymMetric.VOLUME), p[0].metrics)
        assertEquals(listOf(GymMetric.REPS), p[1].metrics)
    }

    @Test fun addedWeightOnBodyweightMoves() {
        val p = gymProgress(listOf(workout(1, "Pull-up", set(8, 0.0)), workout(2, "Pull-up", set(5, 10.0)))).single()
        assertEquals(listOf(GymMetric.REPS, GymMetric.WEIGHT), p.metrics)
        assertEquals(1, p.points(GymMetric.WEIGHT).size)
        assertEquals(2, p.points(GymMetric.REPS).size)
    }

    @Test fun keepsTheLatestSessions() {
        val p = gymProgress((1L..30L).map { workout(it, "Squat", set(5, it.toDouble())) }).single()
        assertEquals((11L..30L).toList(), p.points(GymMetric.WEIGHT).map { it.date })
    }

    @Test fun axisIsTidyAndCoversTheData() {
        assertEquals(AxisScale(40.0, 60.0, 10.0), axisScale(listOf(42.0, 60.0), 0.5))
        for (v in listOf(listOf(50.0), listOf(1.0, 1.0), listOf(0.5), listOf(8.0, 12.0), listOf(900.0, 5230.0))) for (min in listOf(0.5, 1.0)) {
            val a = axisScale(v, min)
            assertTrue("$v $a", a.bottom <= v.min() && a.top >= v.max() && a.top > a.bottom && a.bottom >= 0 && a.step >= min)
            assertTrue("$v $a", (a.top - a.bottom) / a.step in 0.99..5.01)
        }
    }
}
