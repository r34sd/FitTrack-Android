package com.sabrothers.fittrack

import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale
import kotlin.math.exp
import kotlin.math.roundToInt

enum class Sex(val label: String) { MALE("Male"), FEMALE("Female"), OTHER("Other") }

/** [factor] multiplies basal to total daily energy use. */
enum class ActivityLevel(val label: String, val detail: String, val factor: Double) {
    SEDENTARY("Mostly sitting", "Desk job, little exercise", 1.2),
    LIGHT("Lightly active", "Exercise 1–3 days a week", 1.375),
    MODERATE("Active", "Exercise 3–5 days a week", 1.55),
    VERY("Very active", "Hard exercise 6–7 days a week", 1.725),
}

@Serializable
data class UserProfile(
    val name: String = "",
    val birthYear: Int? = null,
    val sex: Sex? = null,
    val heightCm: Double? = null,
    val restingHR: Int? = null,
    val activityLevel: ActivityLevel = ActivityLevel.LIGHT,
) {
    val age: Int? get() = birthYear?.let { LocalDate.now().year - it }
    val isComplete get() = birthYear != null && sex != null && heightCm != null
}

/** Meaning of a rating; the UI turns it into a colour. */
enum class Tone { NEUTRAL, COOL, GOOD, WARN, HIGH }

data class HeartZone(val number: Int, val name: String, val purpose: String, val low: Int, val high: Int, val tone: Tone)

/** Body numbers worked out from the profile with standard formulas. */
class BodyStats(val profile: UserProfile, val weightKg: Double, private val todayMinutes: Int) {
    val bmi: Double? = profile.heightCm?.takeIf { it > 0 }?.let { weightKg / ((it / 100) * (it / 100)) }

    val bmiCategory: Pair<String, Tone>? = bmi?.let {
        when {
            it < 18.5 -> "Underweight" to Tone.COOL
            it < 25 -> "Healthy" to Tone.GOOD
            it < 30 -> "Overweight" to Tone.WARN
            else -> "Obese" to Tone.HIGH
        }
    }

    val healthyWeightKg: Pair<Double, Double>? = profile.heightCm?.takeIf { it > 0 }?.let {
        val m2 = (it / 100) * (it / 100)
        18.5 * m2 to 24.9 * m2
    }

    /** Basal metabolic rate (Mifflin–St Jeor), kcal/day. */
    val bmr: Double? = run {
        val h = profile.heightCm ?: return@run null
        val age = profile.age ?: return@run null
        10 * weightKg + 6.25 * h - 5 * age + when (profile.sex) {
            Sex.MALE -> 5
            Sex.FEMALE -> -161
            else -> -78
        }
    }

    val dailyCalories: Int? = bmr?.let { (it * profile.activityLevel.factor).roundToInt() }

    val protein: IntRange = run {
        val low = if (profile.activityLevel == ActivityLevel.SEDENTARY) 0.8 else 1.2
        val high = if (profile.activityLevel == ActivityLevel.VERY) 2.0 else 1.6
        (weightKg * low).toInt()..(weightKg * high).toInt()
    }

    /** About 35 ml per kg of body weight, plus a glass per 30 minutes of exercise today. */
    val waterLitres: Double = weightKg * 0.035 + (todayMinutes / 30) * 0.25

    /** Today's water goal in 250 ml glasses. */
    val waterGoal: Int = (waterLitres / 0.25).roundToInt().coerceIn(6, 16)

    val maxHeartRate: Int? = profile.age?.let { (208 - 0.7 * it).roundToInt() }

    /** Heart-rate zones (Karvonen when resting HR is known, otherwise % of max). */
    val heartZones: List<HeartZone> = maxHeartRate?.let { max ->
        val rest = profile.restingHR
        fun bpm(pct: Double) = if (rest != null) (rest + (max - rest) * pct).roundToInt() else (max * pct).roundToInt()
        listOf(
            HeartZone(1, "Recovery", "Warm-ups, easy walks", bpm(0.5), bpm(0.6), Tone.NEUTRAL),
            HeartZone(2, "Endurance", "Fat burn, long easy cardio", bpm(0.6), bpm(0.7), Tone.COOL),
            HeartZone(3, "Aerobic", "Builds stamina", bpm(0.7), bpm(0.8), Tone.GOOD),
            HeartZone(4, "Threshold", "Tempo runs, harder efforts", bpm(0.8), bpm(0.9), Tone.WARN),
            HeartZone(5, "Maximum", "Short sprints only", bpm(0.9), max, Tone.HIGH),
        )
    } ?: emptyList()

    val sleep: String = profile.age.let {
        when {
            it == null -> "7–9 h"
            it < 14 -> "9–11 h"
            it < 18 -> "8–10 h"
            it < 65 -> "7–9 h"
            else -> "7–8 h"
        }
    }
}

/** Numbers derived from the workout history. */
object Stats {
    fun weekStart(day: LocalDate, locale: Locale = Locale.getDefault()): LocalDate =
        day.with(TemporalAdjusters.previousOrSame(WeekFields.of(locale).firstDayOfWeek))

    /** Active minutes per day for the last 7 days, oldest first. */
    fun daily(workouts: List<Workout>, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): List<DayStat> {
        val byDay = workouts.groupBy { it.day(zone) }
        return (6 downTo 0).map { i ->
            val day = today.minusDays(i.toLong())
            DayStat(day, byDay[day].orEmpty().sumOf { it.activeMinutes })
        }
    }

    fun dayStreak(workouts: List<Workout>, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Int {
        val days = workouts.mapTo(HashSet()) { it.day(zone) }
        var day = if (today in days) today else today.minusDays(1)
        var count = 0
        while (day in days) {
            count++
            day = day.minusDays(1)
        }
        return count
    }

    fun weekly(
        workouts: List<Workout>, today: LocalDate, zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
    ): List<WeekStat> {
        val byWeek = workouts.groupBy { weekStart(it.day(zone), locale) }
        val thisWeek = weekStart(today, locale)
        return (7 downTo 0).map { i ->
            val ws = thisWeek.minusWeeks(i.toLong())
            val items = byWeek[ws].orEmpty()
            WeekStat(ws, items.sumOf { it.volume }, items.size)
        }
    }

    fun personalRecords(workouts: List<Workout>): List<PersonalRecord> {
        val best = HashMap<String, PersonalRecord>()
        for (w in workouts) for (e in w.exercises) {
            val b = e.bestWeight
            if (b > 0 && b > (best[e.name]?.weight ?: 0.0)) best[e.name] = PersonalRecord(e.name, b, w.start)
        }
        return best.values.sortedByDescending { it.weight }
    }

    /** 12-minute Cooper test: VO₂max from the distance covered. */
    fun cooperVO2(metres: Double) = ((metres - 504.9) / 44.73).coerceIn(10.0, 85.0)

    /** VO₂max from a run (Daniels' VDOT formula), or null if the run is too short or implausible. */
    fun runVO2(metres: Double, minutes: Int): Double? {
        if (metres < 1500 || minutes < 8) return null
        val t = minutes.toDouble()
        val v = metres / t
        val cost = -4.60 + 0.182258 * v + 0.000104 * v * v
        val pct = 0.8 + 0.1894393 * exp(-0.012778 * t) + 0.2989558 * exp(-0.1932605 * t)
        return (cost / pct).takeIf { it.isFinite() && it > 15 && it < 85 }
    }

    /** Rough VO₂max rating for age and sex (Cooper Institute norms, simplified). */
    fun vo2Rating(v: Double, profile: UserProfile): String {
        val drop = maxOf(0, (profile.age ?: 30) - 25) * 0.32 + if (profile.sex == Sex.FEMALE) 6 else 0
        return when {
            v < 35 - drop -> "Poor"
            v < 40 - drop -> "Fair"
            v < 45 - drop -> "Good"
            v < 50 - drop -> "Excellent"
            else -> "Superior"
        }
    }

    fun load(w: Workout) = w.kind.met * w.activeMinutes
}

data class StaminaReport(
    val score: Int, val level: String,
    val vo2max: Double?, val vo2Date: Long?, val vo2FromTest: Boolean, val vo2Rating: String?,
    val weeklyMinutes: Int, val longestRecent: Int, val activeDays14: Int, val acuteLoad: Int,
    val readiness: String, val readinessDetail: String, val readinessTone: Tone,
    /** Last 8 weeks, oldest first. */
    val weeklyLoads: List<Int>,
)

/** Stamina and fitness picture worked out from the sessions and profile. */
fun staminaReport(
    workouts: List<Workout>, profile: UserProfile, now: Long,
    zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault(),
): StaminaReport {
    fun since(days: Int) = workouts.filter { it.start >= now - days * 86_400_000L }
    val last7 = since(7)
    val weeklyMinutes = last7.sumOf { it.activeMinutes }
    val longest = since(30).maxOfOrNull { it.activeMinutes } ?: 0
    val activeDays = since(14).mapTo(HashSet()) { it.day(zone) }.size
    val acute = last7.sumOf { Stats.load(it) }
    val chronic = since(28).sumOf { Stats.load(it) } / 4

    // A recent stamina test wins; otherwise the best run.
    val test = since(120).filter { it.staminaTestVO2 != null }.maxByOrNull { it.start }
    var vo2 = test?.staminaTestVO2
    var vo2Date = test?.start
    if (test == null) {
        for (w in since(60)) {
            if (w.kind != ActivityType.RUNNING) continue
            val est = Stats.runVO2(w.distanceMeters ?: continue, w.activeMinutes) ?: continue
            if (est > (vo2 ?: 0.0)) { vo2 = est; vo2Date = w.start }
        }
    }

    val volume = minOf(weeklyMinutes / 150.0, 1.5) / 1.5 * 35
    val endurance = minOf(longest / 60.0, 1.0) * 20
    val consistency = minOf(activeDays / 10.0, 1.0) * 20
    val aerobic = vo2?.let { ((it - 25) / 35).coerceIn(0.0, 1.0) * 25 } ?: ((volume / 35 + consistency / 20) / 2 * 15)
    val score = (volume + endurance + consistency + aerobic).roundToInt()
    val level = when {
        score < 30 -> "Building"
        score < 50 -> "Fair"
        score < 70 -> "Good"
        score < 85 -> "Strong"
        else -> "Elite"
    }

    // Training load balance (this week vs the 4-week average).
    val ratio = if (chronic < 1) null else acute / chronic
    val (readiness, detail, tone) = when {
        ratio == null -> Triple("Getting started", "Log a few sessions to see your training balance.", Tone.NEUTRAL)
        ratio < 0.8 -> Triple("Fresh", "Lighter week than usual. You have room to push.", Tone.COOL)
        ratio < 1.3 -> Triple("In the zone", "Training at a sustainable level. Keep it up.", Tone.GOOD)
        ratio < 1.5 -> Triple("Pushing hard", "Big jump in training. Sleep and eat well.", Tone.WARN)
        else -> Triple("Overreaching", "Much more than usual. Take an easy day to avoid injury.", Tone.HIGH)
    }

    val byWeek = workouts.groupBy { Stats.weekStart(it.day(zone), locale) }
    val thisWeek = Stats.weekStart(now.toLocalDate(zone), locale)
    val loads = (7 downTo 0).map { i -> byWeek[thisWeek.minusWeeks(i.toLong())].orEmpty().sumOf { Stats.load(it) }.toInt() }

    return StaminaReport(
        score, level, vo2, vo2Date, test != null, vo2?.let { Stats.vo2Rating(it, profile) },
        weeklyMinutes, longest, activeDays, acute.toInt(), readiness, detail, tone, loads,
    )
}

/** Adds up climb, ignoring wobbles smaller than [threshold] metres. */
class ClimbMeter(private val threshold: Double) {
    private var base: Double? = null

    fun reset() { base = null }

    /** Returns the climb (metres) to add for this altitude sample. */
    fun add(altitude: Double): Double {
        val b = base
        if (b == null || altitude < b) { base = altitude; return 0.0 }
        if (altitude - b < threshold) return 0.0
        base = altitude
        return altitude - b
    }
}
