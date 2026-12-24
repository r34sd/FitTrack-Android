package com.sabrothers.fittrack

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.roundToInt
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }

class Toast(val message: String, val actionTitle: String? = null, val action: (() -> Unit)? = null)

/** Compose state that is also written to preferences whenever it changes. */
class Saved<T>(initial: T, private val write: (T) -> Unit) : ReadWriteProperty<Any?, T> {
    private var state by mutableStateOf(initial)
    override fun getValue(thisRef: Any?, property: KProperty<*>) = state
    override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
        if (value == state) return
        state = value
        write(value)
    }
}

enum class MusicService(val label: String) {
    SPOTIFY("Spotify"), YOUTUBE_MUSIC("YouTube Music"), APPLE_MUSIC("Apple Music");

    /** A search link that opens in the service's app when it is installed. */
    fun searchUrl(query: String): String {
        val q = android.net.Uri.encode(query)
        return when (this) {
            SPOTIFY -> "https://open.spotify.com/search/$q"
            YOUTUBE_MUSIC -> "https://music.youtube.com/search?q=$q"
            APPLE_MUSIC -> "https://music.apple.com/search?term=$q"
        }
    }
}

object Tab {
    const val TODAY = 0
    const val WORKOUTS = 1
    const val ROUTES = 2
    const val TIMER = 3
    const val MUSIC = 4
    const val YOU = 5
}

/** Workouts, goals, water and settings. Use from the main thread only. */
class WorkoutStore(context: Context, scope: CoroutineScope) {
    private val prefs = context.getSharedPreferences("fittrack", Context.MODE_PRIVATE)
    private val file = File(context.filesDir, "fittrack.json")
    private val saveRequests = Channel<Snapshot>(Channel.CONFLATED)

    @Serializable
    private data class Snapshot(val workouts: List<Workout>, val active: Workout?)

    private var workoutsState by mutableStateOf<List<Workout>>(emptyList())
    private var activeState by mutableStateOf<Workout?>(null)

    /** Newest first. */
    var workouts: List<Workout>
        get() = workoutsState
        set(v) { workoutsState = v; save() }

    /** The strength session in progress. */
    var active: Workout?
        get() = activeState
        set(v) { activeState = v; save() }

    var restEndsAt by mutableStateOf<Long?>(null)
    var selectedTab by mutableIntStateOf(Tab.TODAY)
    var toast by mutableStateOf<Toast?>(null)

    /** Kept current by the app so "today" rolls over at midnight. */
    var today: LocalDate by mutableStateOf(LocalDate.now())
        private set

    var weeklyGoal by Saved(prefs.getInt("weeklyGoal", 4)) { v -> prefs.edit().putInt("weeklyGoal", v).apply() }
    var restSeconds by Saved(prefs.getInt("restSeconds", 90)) { v -> prefs.edit().putInt("restSeconds", v).apply() }
    var useKg by Saved(prefs.getBoolean("useKg", true)) { v -> prefs.edit().putBoolean("useKg", v).apply() }
    var dailyGoalMinutes by Saved(prefs.getInt("dailyGoalMinutes", 30)) { v -> prefs.edit().putInt("dailyGoalMinutes", v).apply() }
    var weightKg by Saved(prefs.getFloat("weightKg", 70f).toDouble()) { v -> prefs.edit().putFloat("weightKg", v.toFloat()).apply() }
    var stepGoal by Saved(prefs.getInt("stepGoal", 10_000)) { v -> prefs.edit().putInt("stepGoal", v).apply() }
    var lastActivity by Saved(enumPref("lastActivity", ActivityType.RUNNING)) { v -> prefs.edit().putString("lastActivity", v.name).apply() }
    var gymProgramme by Saved(enumPref("gymProgramme", GymProgramme.DUMBBELLS)) { v -> prefs.edit().putString("gymProgramme", v.name).apply() }
    var musicService by Saved(enumPref("musicService", MusicService.SPOTIFY)) { v -> prefs.edit().putString("musicService", v.name).apply() }
    var profile by Saved(
        prefs.getString("profile", null)?.let { runCatching { json.decodeFromString<UserProfile>(it) }.getOrNull() } ?: UserProfile()
    ) { v -> prefs.edit().putString("profile", json.encodeToString(UserProfile.serializer(), v)).apply() }

    private var waterCount by Saved(prefs.getInt("waterCount", 0)) { v -> prefs.edit().putInt("waterCount", v).apply() }
    private var waterDay by Saved(prefs.getString("waterDay", "").orEmpty()) { v -> prefs.edit().putString("waterDay", v).apply() }

    private inline fun <reified E : Enum<E>> enumPref(key: String, default: E): E =
        prefs.getString(key, null)?.let { n -> enumValues<E>().find { it.name == n } } ?: default

    init {
        load()
        scope.launch(Dispatchers.IO) {
            for (snap in saveRequests) write(snap)
        }
    }

    fun refreshDay() { LocalDate.now().let { if (it != today) today = it } }

    // ---- Daily tracking ----

    /** Glasses of water today (resets each day). */
    val waterGlasses: Int get() = if (waterDay == today.toString()) waterCount else 0

    fun changeWater(delta: Int) {
        refreshDay()
        val current = waterGlasses
        waterDay = today.toString()
        waterCount = (current + delta).coerceIn(0, 30)
    }

    fun estimateCalories(type: ActivityType, minutes: Int) = (type.met * weightKg * minutes / 60).roundToInt()
    fun calories(w: Workout) = w.loggedCalories ?: estimateCalories(w.kind, w.activeMinutes)

    val todayWorkouts by derivedStateOf { workoutsState.filter { it.day() == today } }
    val todayMinutes: Int get() = todayWorkouts.sumOf { it.activeMinutes }
    val todayCalories: Int get() = todayWorkouts.sumOf { calories(it) }
    val dailyStats by derivedStateOf { Stats.daily(workoutsState, today) }
    val dayStreak by derivedStateOf { Stats.dayStreak(workoutsState, today) }
    val weeklyStats by derivedStateOf { Stats.weekly(workoutsState, today) }
    val personalRecords by derivedStateOf { Stats.personalRecords(workoutsState) }
    val stamina by derivedStateOf { today.let { staminaReport(workoutsState, profile, System.currentTimeMillis()) } }
    val body: BodyStats by derivedStateOf { BodyStats(profile, weightKg, todayMinutes) }

    fun logWorkout(type: ActivityType, minutes: Int) {
        val now = System.currentTimeMillis()
        insert(Workout(type.label, now - minutes * 60_000L, now, activity = type, loggedMinutes = minutes,
            loggedCalories = estimateCalories(type, minutes)))
        show("$minutes min of ${type.label} saved")
    }

    /** Saves a session recorded live with the motion sensors. */
    fun logTracked(s: MotionTracker.LiveSession, end: Long = System.currentTimeMillis()) {
        val minutes = maxOf(1, ((end - s.start) / 60_000.0).roundToInt())
        insert(Workout(s.type.label, s.start, end, activity = s.type, loggedMinutes = minutes,
            loggedCalories = estimateCalories(s.type, minutes), steps = s.steps,
            distanceMeters = s.distance.takeIf { it > 0 }))
        show("${s.type.label} saved · $minutes min · ${s.steps} steps")
    }

    fun logRoute(s: RouteTracker.Session, end: Long = System.currentTimeMillis()) {
        val movingSec = s.movingSec(end)
        val minutes = maxOf(1, (movingSec / 60).roundToInt())
        val (points, altitudes) = thinRoute(s.points, if (s.maxAltitude != null) s.altitudes else emptyList())
        val vo2 = if (s.testSeconds != null && movingSec >= s.testSeconds - 15 && s.distance > 600) Stats.cooperVO2(s.distance) else null
        insert(Workout(
            name = when {
                vo2 != null -> "Stamina test"
                s.autoStarted -> "${s.type.label} · auto"
                else -> "${s.type.label} · map"
            },
            start = s.start, end = end, activity = s.type, loggedMinutes = minutes,
            loggedCalories = estimateCalories(s.type, minutes),
            steps = s.steps.takeIf { it > 0 }, distanceMeters = s.distance.takeIf { it > 0 },
            route = points.takeIf { it.size > 1 }, elevationGain = s.elevationGain.takeIf { it > 1 },
            altitudes = altitudes.takeIf { it.size > 1 }, autoDetected = s.autoStarted, staminaTestVO2 = vo2,
        ))
        show(if (vo2 != null) "Stamina test done · VO₂max ≈ ${vo2.roundToInt()}"
             else "${s.type.label} saved · ${distanceString(s.distance, useKg)} in $minutes min")
    }

    fun insert(vararg added: Workout) { workouts = (workouts + added).sortedByDescending { it.start } }

    fun deleteWorkout(w: Workout) {
        workouts = workouts.filter { it.id != w.id }
        show("${w.name} removed", "Undo") { if (workouts.none { it.id == w.id }) insert(w) }
    }

    fun show(message: String, actionTitle: String? = null, action: (() -> Unit)? = null) {
        toast = Toast(message, actionTitle, action)
    }

    // ---- Persistence ----

    private fun load() {
        if (!file.exists() && !File(file.path + ".bak").exists()) return
        try {
            val snap = json.decodeFromString(Snapshot.serializer(), AtomicFile(file).readFully().decodeToString())
            workoutsState = snap.workouts
            activeState = snap.active
        } catch (e: Exception) {
            // Keep the unreadable file instead of overwriting the user's history with an empty one.
            Log.e("FitTrack", "Couldn't read the workout history", e)
            file.copyTo(File(file.path + ".unreadable-${System.currentTimeMillis()}"), overwrite = true)
        }
    }

    private fun save() { saveRequests.trySend(Snapshot(workoutsState, activeState)) }

    private fun write(snap: Snapshot) {
        val target = AtomicFile(file)
        val out = try { target.startWrite() } catch (e: java.io.IOException) { Log.e("FitTrack", "Save failed", e); return }
        try {
            out.write(json.encodeToString(Snapshot.serializer(), snap).encodeToByteArray())
            target.finishWrite(out)
        } catch (e: java.io.IOException) {
            Log.e("FitTrack", "Save failed", e)
            target.failWrite(out)
        }
    }

    // ---- Strength session ----

    fun startWorkout() {
        active = Workout(defaultName(), System.currentTimeMillis())
        selectedTab = Tab.WORKOUTS
    }

    fun startPlan(plan: GymPlan) {
        active = Workout(plan.name, System.currentTimeMillis(), exercises = plan.exercises(workouts))
        selectedTab = Tab.WORKOUTS
    }

    fun repeatWorkout(old: Workout) {
        active = Workout(old.name, System.currentTimeMillis(), exercises = old.exercises.map { ex ->
            WorkoutExercise(ex.name, ex.muscle, ex.sets.map { SetEntry(it.reps, it.weight) }, target = ex.target)
        })
        selectedTab = Tab.WORKOUTS
    }

    fun addExercise(t: ExerciseTemplate) {
        val a = active ?: return
        // Pre-fill with what you did last time.
        val last = workouts.firstNotNullOfOrNull { w -> w.exercises.find { it.name == t.name && it.sets.isNotEmpty() } }
        val sets = last?.sets?.map { SetEntry(it.reps, it.weight) }
            ?: if (t.muscle == MuscleGroup.CARDIO) listOf(SetEntry(20, 0.0)) else List(3) { SetEntry(10, 0.0) }
        active = a.copy(exercises = a.exercises + WorkoutExercise(t.name, t.muscle, sets))
    }

    fun removeExercise(id: String) { active = active?.let { a -> a.copy(exercises = a.exercises.filter { it.id != id }) } }

    fun updateSets(exerciseId: String, change: (List<SetEntry>) -> List<SetEntry>) {
        active = active?.let { a ->
            a.copy(exercises = a.exercises.map { if (it.id == exerciseId) it.copy(sets = change(it.sets)) else it })
        }
    }

    fun finishWorkout() {
        val a = active ?: return
        val done = a.exercises.map { e -> e.copy(sets = e.sets.filter { it.done }) }.filter { it.sets.isNotEmpty() }
        val w = a.copy(end = System.currentTimeMillis(), exercises = done, activity = ActivityType.STRENGTH)
        if (done.isNotEmpty()) {
            insert(w.copy(loggedCalories = estimateCalories(ActivityType.STRENGTH, w.activeMinutes)))
            show("${w.name} saved · ${w.activeMinutes} min")
        }
        discardWorkout()
        selectedTab = Tab.TODAY
    }

    fun discardWorkout() { active = null; restEndsAt = null }
    fun startRest() { restEndsAt = System.currentTimeMillis() + restSeconds * 1000L }

    // ---- Units ----

    val unit: String get() = if (useKg) "kg" else "lb"

    fun heightText(cm: Double): String {
        if (useKg) return "${cm.roundToInt()} cm"
        val inches = (cm / 2.54).roundToInt()
        return "${inches / 12}′ ${inches % 12}″"
    }

    fun weightText(kg: Double) = if (useKg) "${compact(kg)} kg" else "${(kg * LB_PER_KG).roundToInt()} lb"

    companion object {
        const val LB_PER_KG = 2.20462

        fun defaultName(): String = when (LocalTime.now().hour) {
            in 5..11 -> "Morning Workout"
            in 12..16 -> "Afternoon Workout"
            in 17..21 -> "Evening Workout"
            else -> "Night Workout"
        }

        /** Keeps a light copy of a track: points at least ~8 m apart, at most [max]. Always keeps the last one. */
        fun thinRoute(points: List<GeoPoint>, altitudes: List<Double>, max: Int = 3000): Pair<List<GeoPoint>, List<Double>> {
            val keep = ArrayList<Int>()
            for (i in points.indices) if (keep.isEmpty() || metresBetween(points[keep.last()], points[i]) >= 8) keep += i
            if (points.isNotEmpty() && keep.last() != points.lastIndex) keep += points.lastIndex
            val idx = if (keep.size <= max) keep else List(max) { keep[(it.toLong() * keep.lastIndex / (max - 1)).toInt()] }
            return idx.map { points[it] } to idx.mapNotNull { altitudes.getOrNull(it) }
        }
    }
}
