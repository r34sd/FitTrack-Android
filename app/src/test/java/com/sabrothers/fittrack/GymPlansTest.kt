package com.sabrothers.fittrack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GymPlansTest {
    private val all = GymProgramme.entries.flatMap { it.plans }

    @Test fun plansUseKnownExercises() {
        assertEquals(exerciseLibrary.size, exerciseLibrary.map { it.name }.toSet().size)
        assertEquals(all.size, all.map { it.name }.toSet().size)
        for (p in all) for (i in p.items) assertNotNull("${p.name}: ${i.exercise}", exerciseNamed(i.exercise)?.tip)
    }

    @Test fun dumbbellPlansNeedNoOtherEquipment() {
        val used = GymProgramme.DUMBBELLS.plans.flatMap { it.items }.map { exerciseNamed(it.exercise)!!.equipment }.toSet()
        assertEquals(setOf(Equipment.DUMBBELL, Equipment.BODYWEIGHT), used)
    }

    @Test fun nextPlanRotates() {
        val gym = GymProgramme.FULL_GYM
        fun done(vararg names: String) = gym.next(names.map { Workout(it, 0) }).name
        assertEquals("Gym Upper A", done())
        assertEquals("Gym Lower A", done("Running", "Gym Upper A", "Gym Lower B"))
        assertEquals("Gym Upper A", done("Gym Lower B"))
    }

    @Test fun startsFromLastWeights() {
        val plan = GymProgramme.DUMBBELLS.plans[0]
        val fresh = plan.exercises(emptyList())
        assertEquals(plan.sets, fresh.sumOf { it.sets.size })
        assertTrue(fresh.all { e -> e.sets.none { it.done || it.weight != 0.0 } })
        val old = Workout("x", 0, exercises = listOf(WorkoutExercise("Goblet Squat", MuscleGroup.LEGS, listOf(SetEntry(12, 20.0, true), SetEntry(10, 22.5, true)))))
        val squat = plan.exercises(listOf(old)).first()
        assertEquals(listOf(20.0, 22.5, 22.5), squat.sets.map { it.weight })
        assertEquals(listOf(12, 10, 10), squat.sets.map { it.reps })
        assertTrue(squat.sets.none { it.done })
        assertEquals("3 × 8–12", squat.target)
    }
}
