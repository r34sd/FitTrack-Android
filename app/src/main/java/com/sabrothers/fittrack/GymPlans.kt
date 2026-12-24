package com.sabrothers.fittrack

enum class Equipment(val label: String) {
    DUMBBELL("Dumbbells"), BARBELL("Barbell"), CABLE("Cable"), MACHINE("Machine"), BODYWEIGHT("Bodyweight"), OTHER("Other"),
}

data class ExerciseTemplate(
    val name: String, val muscle: MuscleGroup, val equipment: Equipment = Equipment.OTHER,
    /** One line on doing it well. */
    val tip: String? = null,
)

/** Names are what saved workouts are matched by, so don't rename them. */
val exerciseLibrary: List<ExerciseTemplate> = buildList {
    fun add(m: MuscleGroup, e: Equipment, name: String, tip: String? = null) = add(ExerciseTemplate(name, m, e, tip))
    with(MuscleGroup.CHEST) {
        add(this, Equipment.BARBELL, "Bench Press", "Feet flat, shoulder blades squeezed. Lower to mid-chest. Use a spotter or safety bars.")
        add(this, Equipment.DUMBBELL, "Dumbbell Bench Press", "Lower until your elbows are just below the bench, then press up and slightly in.")
        add(this, Equipment.DUMBBELL, "Incline Dumbbell Press", "Set the bench to about 30°. Keep your elbows about 45° from your sides.")
        add(this, Equipment.CABLE, "Chest Fly", "Keep a slight bend in the elbows and bring your hands together in a wide arc.")
        add(this, Equipment.BODYWEIGHT, "Push-up", "Keep a straight line from head to heels. Raise your hands on a bench to make it easier.")
    }
    with(MuscleGroup.BACK) {
        add(this, Equipment.BARBELL, "Deadlift", "Bar over mid-foot, back flat. Push the floor away and keep the bar close to your legs.")
        add(this, Equipment.BARBELL, "Barbell Row", "Hinge at the hips with a flat back and pull the bar to your lower ribs.")
        add(this, Equipment.DUMBBELL, "One-arm Dumbbell Row", "One hand on the bench, back flat. Pull your elbow towards your hip.")
        add(this, Equipment.DUMBBELL, "Chest-supported Dumbbell Row", "Lie face down on a low incline bench and squeeze your shoulder blades at the top.")
        add(this, Equipment.CABLE, "Lat Pulldown", "Pull the bar to your upper chest without leaning far back.")
        add(this, Equipment.CABLE, "Seated Cable Row", "Sit tall, pull to your stomach and let your arms straighten fully.")
        add(this, Equipment.BODYWEIGHT, "Pull-up", "Start from a full hang. Use a band or the assisted machine if you need to.")
    }
    with(MuscleGroup.LEGS) {
        add(this, Equipment.BARBELL, "Squat", "Brace, sit down between your hips and keep your heels down. Set the safety bars.")
        add(this, Equipment.DUMBBELL, "Goblet Squat", "Hold one dumbbell upright at your chest and squat as deep as you can with heels down.")
        add(this, Equipment.DUMBBELL, "Bulgarian Split Squat", "Back foot on a bench. Drop straight down and push through your front heel.")
        add(this, Equipment.DUMBBELL, "Dumbbell Romanian Deadlift", "Soft knees, push your hips back and stop when your hamstrings feel tight.")
        add(this, Equipment.BARBELL, "Romanian Deadlift", "Soft knees, push your hips back and keep the bar against your legs.")
        add(this, Equipment.DUMBBELL, "Dumbbell Hip Thrust", "Upper back on a bench, dumbbell on your hips. Squeeze your glutes at the top.")
        add(this, Equipment.DUMBBELL, "Lunge", "Take a long step and lower until your back knee is just above the floor.")
        add(this, Equipment.MACHINE, "Leg Press", "Lower until your knees reach about 90°. Don't lock them out at the top.")
        add(this, Equipment.MACHINE, "Leg Curl", "Curl smoothly and take about 3 seconds to lower.")
        add(this, Equipment.MACHINE, "Leg Extension", "Pause for a second at the top and lower slowly.")
        add(this, Equipment.MACHINE, "Calf Raise", "Stretch at the bottom, then pause at the top.")
    }
    with(MuscleGroup.SHOULDERS) {
        add(this, Equipment.BARBELL, "Overhead Press", "Squeeze your glutes and press straight up without leaning back.")
        add(this, Equipment.DUMBBELL, "Dumbbell Shoulder Press", "Start at ear height and press up without arching your lower back.")
        add(this, Equipment.DUMBBELL, "Lateral Raise", "Go light. Lift out to shoulder height, leading with your elbows.")
        add(this, Equipment.CABLE, "Face Pull", "Pull the rope towards your eyes and finish with your hands apart.")
    }
    with(MuscleGroup.ARMS) {
        add(this, Equipment.DUMBBELL, "Bicep Curl", "Keep your elbows by your sides and don't swing.")
        add(this, Equipment.DUMBBELL, "Hammer Curl", "Palms face each other the whole way.")
        add(this, Equipment.DUMBBELL, "Overhead Tricep Extension", "Hold one dumbbell with both hands and lower it behind your head, elbows forward.")
        add(this, Equipment.CABLE, "Tricep Pushdown", "Pin your elbows to your sides and straighten your arms fully.")
        add(this, Equipment.BODYWEIGHT, "Dips", "Lower until your upper arms are level with the floor, shoulders down.")
    }
    with(MuscleGroup.CORE) {
        add(this, Equipment.BODYWEIGHT, "Plank", "Squeeze your glutes and keep your hips level.")
        add(this, Equipment.BODYWEIGHT, "Dead Bug", "Press your lower back into the floor as the opposite arm and leg reach out.")
        add(this, Equipment.BODYWEIGHT, "Crunch", "Curl your ribs towards your hips. Don't pull on your neck.")
        add(this, Equipment.BODYWEIGHT, "Hanging Leg Raise", "Raise your legs without swinging. Bend your knees to make it easier.")
        add(this, Equipment.CABLE, "Cable Crunch", "Kneel and curl your ribs towards your hips. Your hips stay still.")
    }
    with(MuscleGroup.CARDIO) {
        add(this, Equipment.OTHER, "Running")
        add(this, Equipment.MACHINE, "Cycling")
        add(this, Equipment.MACHINE, "Rowing Machine")
        add(this, Equipment.OTHER, "Jump Rope")
    }
}

private val templates = exerciseLibrary.associateBy { it.name }
fun exerciseNamed(name: String): ExerciseTemplate? = templates[name]

data class PlanItem(val exercise: String, val sets: Int, val reps: IntRange, val eachSide: Boolean = false) {
    val target get() = "$sets × ${reps.first}–${reps.last}" + if (eachSide) " each side" else ""
}

data class GymPlan(val name: String, val short: String, val focus: String, val items: List<PlanItem>) {
    val sets get() = items.sumOf { it.sets }
    /** About three minutes a set, including rest. */
    val minutes get() = (sets * 3 + 2) / 5 * 5
}

/** Plans done in rotation. Both programmes train every big muscle group at least twice a week. */
enum class GymProgramme(val label: String, val schedule: String, val plans: List<GymPlan>) {
    DUMBBELLS("Dumbbells", "3 days a week, alternating A and B, with a rest day in between. You need dumbbells and a bench.", listOf(
        GymPlan("Dumbbell Full Body A", "Day A", "Whole body", listOf(
            PlanItem("Goblet Squat", 3, 8..12),
            PlanItem("Dumbbell Bench Press", 3, 8..12),
            PlanItem("One-arm Dumbbell Row", 3, 8..12, eachSide = true),
            PlanItem("Dumbbell Romanian Deadlift", 3, 8..12),
            PlanItem("Dumbbell Shoulder Press", 3, 8..12),
            PlanItem("Dead Bug", 2, 8..12, eachSide = true),
        )),
        GymPlan("Dumbbell Full Body B", "Day B", "Whole body and arms", listOf(
            PlanItem("Bulgarian Split Squat", 3, 8..12, eachSide = true),
            PlanItem("Incline Dumbbell Press", 3, 8..12),
            PlanItem("Chest-supported Dumbbell Row", 3, 8..12),
            PlanItem("Dumbbell Hip Thrust", 3, 10..15),
            PlanItem("Lateral Raise", 2, 12..15),
            PlanItem("Bicep Curl", 2, 10..15),
            PlanItem("Overhead Tricep Extension", 2, 10..15),
        )),
    )),
    FULL_GYM("Full gym", "4 days a week, in this order. Rest a day after Lower A. Uses dumbbells, barbell, cables and machines.", listOf(
        GymPlan("Gym Upper A", "Upper A", "Chest, back, shoulders and arms", listOf(
            PlanItem("Bench Press", 3, 6..10),
            PlanItem("Seated Cable Row", 3, 8..12),
            PlanItem("Dumbbell Shoulder Press", 3, 8..12),
            PlanItem("Lat Pulldown", 3, 8..12),
            PlanItem("Lateral Raise", 2, 12..15),
            PlanItem("Tricep Pushdown", 2, 10..15),
            PlanItem("Bicep Curl", 2, 10..15),
        )),
        GymPlan("Gym Lower A", "Lower A", "Legs and core, squat first", listOf(
            PlanItem("Squat", 3, 6..10),
            PlanItem("Dumbbell Romanian Deadlift", 3, 8..12),
            PlanItem("Leg Press", 2, 10..15),
            PlanItem("Leg Curl", 3, 10..15),
            PlanItem("Calf Raise", 3, 10..15),
            PlanItem("Cable Crunch", 2, 10..15),
        )),
        GymPlan("Gym Upper B", "Upper B", "Back, chest, shoulders and arms", listOf(
            PlanItem("Incline Dumbbell Press", 3, 8..12),
            PlanItem("Pull-up", 3, 5..10),
            PlanItem("Chest Fly", 2, 10..15),
            PlanItem("One-arm Dumbbell Row", 3, 8..12, eachSide = true),
            PlanItem("Face Pull", 3, 12..15),
            PlanItem("Hammer Curl", 2, 10..15),
            PlanItem("Overhead Tricep Extension", 2, 10..15),
        )),
        GymPlan("Gym Lower B", "Lower B", "Legs and core, deadlift first", listOf(
            PlanItem("Deadlift", 3, 5..8),
            PlanItem("Bulgarian Split Squat", 3, 8..12, eachSide = true),
            PlanItem("Leg Extension", 3, 10..15),
            PlanItem("Leg Curl", 2, 10..15),
            PlanItem("Calf Raise", 3, 10..15),
            PlanItem("Hanging Leg Raise", 2, 8..15),
        )),
    ));

    /** The plan after the last one done. [history] is newest first. */
    fun next(history: List<Workout>): GymPlan {
        val last = history.firstNotNullOfOrNull { w -> plans.indexOfFirst { it.name == w.name }.takeIf { it >= 0 } } ?: -1
        return plans[(last + 1) % plans.size]
    }
}

/** The plan's exercises, filled in with the weights and reps from the last time each was done. [history] is newest first. */
fun GymPlan.exercises(history: List<Workout>): List<WorkoutExercise> = items.map { item ->
    val last = history.firstNotNullOfOrNull { w -> w.exercises.find { it.name == item.exercise && it.sets.isNotEmpty() } }?.sets
    WorkoutExercise(
        item.exercise, exerciseNamed(item.exercise)?.muscle ?: MuscleGroup.OTHER,
        List(item.sets) { i -> (last?.getOrNull(i) ?: last?.last()).let { SetEntry(it?.reps ?: item.reps.first, it?.weight ?: 0.0) } },
        target = item.target,
    )
}
