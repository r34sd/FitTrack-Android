package com.sabrothers.fittrack

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

enum class MuscleGroup(val label: String) {
    CHEST("Chest"), BACK("Back"), LEGS("Legs"), SHOULDERS("Shoulders"),
    ARMS("Arms"), CORE("Core"), CARDIO("Cardio"), OTHER("Other"),
}

data class ExerciseTemplate(val name: String, val muscle: MuscleGroup)

private fun newId() = UUID.randomUUID().toString()

@Serializable
data class SetEntry(val reps: Int, val weight: Double, val done: Boolean = false, val id: String = newId())

@Serializable
data class WorkoutExercise(
    val name: String,
    val muscle: MuscleGroup,
    val sets: List<SetEntry>,
    val id: String = newId(),
) {
    val volume: Double get() = sets.filter { it.done }.sumOf { it.reps * it.weight }
    val bestWeight: Double get() = sets.filter { it.done }.maxOfOrNull { it.weight } ?: 0.0
}

/** Activity types for quick logging. [met] is the metabolic equivalent used for the calorie estimate. */
enum class ActivityType(val label: String, val met: Double) {
    RUNNING("Running", 9.8), WALKING("Walking", 3.5), HIKING("Hiking", 6.0),
    CYCLING("Cycling", 7.5), SWIMMING("Swimming", 8.0), STRENGTH("Strength", 5.0),
    HIIT("HIIT", 8.0), YOGA("Yoga", 2.5), OTHER("Other", 4.0);

    /** Activities the step counter can measure (on foot). */
    val usesStepSensors get() = this == RUNNING || this == WALKING || this == HIKING || this == HIIT || this == OTHER

    /** Outdoor activities worth drawing on a map. */
    val usesGPS get() = this == RUNNING || this == WALKING || this == HIKING || this == CYCLING
}

@Serializable
data class GeoPoint(val lat: Double, val lon: Double)

/** A saved or running workout. Times are epoch milliseconds. */
@Serializable
data class Workout(
    val name: String,
    val start: Long,
    val end: Long? = null,
    val exercises: List<WorkoutExercise> = emptyList(),
    val activity: ActivityType? = null,
    val loggedMinutes: Int? = null,
    val loggedCalories: Int? = null,
    val steps: Int? = null,
    val distanceMeters: Double? = null,
    val route: List<GeoPoint>? = null,
    val elevationGain: Double? = null,
    /** Altitude samples (metres) along the route, for the elevation profile. */
    val altitudes: List<Double>? = null,
    /** Logged automatically from recognised movement. */
    val autoDetected: Boolean = false,
    /** Result of the 12-minute stamina test, if this run was one. */
    val staminaTestVO2: Double? = null,
    val id: String = newId(),
) {
    val volume: Double get() = exercises.sumOf { it.volume }
    val completedSets: Int get() = exercises.sumOf { e -> e.sets.count { it.done } }
    val durationSec: Double get() = ((end ?: System.currentTimeMillis()) - start) / 1000.0
    val kind: ActivityType get() = activity ?: ActivityType.STRENGTH
    val activeMinutes: Int get() = loggedMinutes ?: maxOf(1, (durationSec / 60).roundToInt())
    val isStrengthSession: Boolean get() = exercises.isNotEmpty()
    fun day(zone: ZoneId = ZoneId.systemDefault()): LocalDate = start.toLocalDate(zone)
}

fun Long.toLocalDate(zone: ZoneId = ZoneId.systemDefault()): LocalDate =
    Instant.ofEpochMilli(this).atZone(zone).toLocalDate()

data class DayStat(val day: LocalDate, val value: Int)
data class PersonalRecord(val name: String, val weight: Double, val date: Long)
data class WeekStat(val weekStart: LocalDate, val volume: Double, val count: Int)

val exerciseLibrary: List<ExerciseTemplate> = listOf(
    MuscleGroup.CHEST to listOf("Bench Press", "Incline Dumbbell Press", "Push-up", "Chest Fly"),
    MuscleGroup.BACK to listOf("Deadlift", "Pull-up", "Barbell Row", "Lat Pulldown"),
    MuscleGroup.LEGS to listOf("Squat", "Leg Press", "Lunge", "Romanian Deadlift", "Calf Raise"),
    MuscleGroup.SHOULDERS to listOf("Overhead Press", "Lateral Raise", "Face Pull"),
    MuscleGroup.ARMS to listOf("Bicep Curl", "Hammer Curl", "Tricep Pushdown", "Dips"),
    MuscleGroup.CORE to listOf("Plank", "Crunch", "Hanging Leg Raise"),
    MuscleGroup.CARDIO to listOf("Running", "Cycling", "Rowing Machine", "Jump Rope"),
).flatMap { (m, names) -> names.map { ExerciseTemplate(it, m) } }

// ---- Formatting ----

fun fixed(value: Double, decimals: Int): String = String.format(Locale.US, "%.${decimals}f", value)

fun grouped(n: Int): String = String.format(Locale.US, "%,d", n)

/** Up to one decimal: 60, 62.5, 1,250. */
fun compact(value: Double): String {
    val tenths = Math.round(value * 10)
    return if (tenths % 10 == 0L) String.format(Locale.US, "%,d", tenths / 10)
    else String.format(Locale.US, "%,.1f", tenths / 10.0)
}

fun durationString(seconds: Double): String {
    val s = maxOf(0, seconds.toInt())
    val h = s / 3600
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, s % 3600 / 60, s % 60)
    else String.format(Locale.US, "%d:%02d", s / 60, s % 60)
}

private const val MILE = 1609.344

fun distanceString(metres: Double, useKm: Boolean): String = when {
    !useKm -> fixed(metres / MILE, 2) + " mi"
    metres < 1000 -> "${metres.toInt()} m"
    else -> fixed(metres / 1000, 2) + " km"
}

/** Pace from seconds-per-metre, as min/km or min/mi. */
fun paceString(secondsPerMetre: Double?, useKm: Boolean): String {
    if (secondsPerMetre == null || secondsPerMetre <= 0 || !secondsPerMetre.isFinite()) return "–"
    val perUnit = secondsPerMetre * if (useKm) 1000.0 else MILE
    if (perUnit >= 3600) return "–"
    return String.format(Locale.US, "%d:%02d", perUnit.toInt() / 60, perUnit.toInt() % 60)
}

fun speedString(metresPerSecond: Double?, useKm: Boolean): String =
    if (metresPerSecond == null || metresPerSecond < 0) "–" else fixed(metresPerSecond * if (useKm) 3.6 else 2.23694, 1)

/** Great-circle distance in metres. */
fun metresBetween(a: GeoPoint, b: GeoPoint): Double {
    val dLat = Math.toRadians(b.lat - a.lat)
    val dLon = Math.toRadians(b.lon - a.lon)
    val h = Math.sin(dLat / 2).let { it * it } +
        Math.cos(Math.toRadians(a.lat)) * Math.cos(Math.toRadians(b.lat)) * Math.sin(dLon / 2).let { it * it }
    return 2 * 6_371_000 * Math.asin(Math.sqrt(minOf(1.0, h)))
}
