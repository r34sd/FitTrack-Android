package com.sabrothers.fittrack

import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.android.gms.location.ActivityRecognition
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionRequest
import com.google.android.gms.location.ActivityTransitionResult
import com.google.android.gms.location.DetectedActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.ListSerializer
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

enum class Access { NOT_ASKED, ALLOWED, DENIED, UNAVAILABLE }

/**
 * Steps, distance, floors and current activity from the phone's sensors,
 * plus live sensor-tracked walk/run sessions.
 */
class MotionTracker(private val context: Context) : SensorEventListener {
    class LiveSession(val type: ActivityType, val start: Long) {
        internal var firstTotal: Long? = null
        var steps by mutableIntStateOf(0)
        var distance by mutableDoubleStateOf(0.0)
        /** Steps per second. */
        var cadence by mutableStateOf<Double?>(null)
        /** Seconds per metre. */
        var pace by mutableStateOf<Double?>(null)
    }

    private val prefs = context.getSharedPreferences("motion", Context.MODE_PRIVATE)
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val stepSensor: Sensor? = sensors.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
    private val pressureSensor: Sensor? = sensors.getDefaultSensor(Sensor.TYPE_PRESSURE)
    private val climb = ClimbMeter(3.0)
    private var climbTotal = 0L
    private var listening = false
    private val recent = ArrayDeque<Pair<Long, Long>>()

    var access by mutableStateOf(Access.NOT_ASKED)
        private set
    var log by mutableStateOf(
        prefs.getString("steps", null)?.let { runCatching { json.decodeFromString<StepLog>(it) }.getOrNull() } ?: StepLog()
    )
        private set
    var movement by mutableStateOf<Movement?>(null)
        private set
    var session by mutableStateOf<LiveSession?>(null)
        private set
    private var floorsDay by mutableStateOf(prefs.getString("floorsDay", "").orEmpty())
    private var floors by mutableIntStateOf(prefs.getInt("floors", 0))

    val isAvailable get() = stepSensor != null
    val hasBarometer get() = pressureSensor != null
    val stepsToday get() = log.steps(app.store.today)
    val distanceToday get() = stepsToday * stride(ActivityType.WALKING)
    val floorsToday get() = if (floorsDay == app.store.today.toString()) floors else 0
    val week get() = (6 downTo 0).map { i -> app.store.today.minusDays(i.toLong()).let { DayStat(it, log.steps(it)) } }

    init { updateAccess() }

    /** Average step length in metres for the user's height. */
    private fun stride(type: ActivityType): Double =
        (app.store.profile.heightCm ?: 170.0) / 100 * if (type == ActivityType.RUNNING) 0.65 else 0.414

    fun updateAccess() {
        access = when {
            stepSensor == null -> Access.UNAVAILABLE
            granted(context) -> Access.ALLOWED
            app.wasAsked(PERMISSIONS) -> Access.DENIED
            else -> Access.NOT_ASKED
        }
    }

    /** Asks for access if needed, then starts counting. */
    fun enable(then: () -> Unit = {}) {
        app.ask(PERMISSIONS) {
            refresh()
            if (access == Access.ALLOWED) then()
        }
    }

    /** Call when the app starts or comes back to the foreground. */
    fun refresh() {
        updateAccess()
        updateListening()
        if (access != Access.ALLOWED) return
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "steps", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<StepWorker>(15, TimeUnit.MINUTES).build(),
        )
        MovementReceiver.subscribe(context)
    }

    /** Sensors run while the app is open or a session is recording; [StepWorker] covers the rest of the day. */
    fun updateListening() {
        val want = access == Access.ALLOWED && (app.foreground || session != null || app.routes.session != null)
        if (want == listening) return
        listening = want
        if (want) {
            climb.reset()
            sensors.registerListener(this, stepSensor, SensorManager.SENSOR_DELAY_NORMAL)
            pressureSensor?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
        } else sensors.unregisterListener(this)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_STEP_COUNTER -> onCounter(event.values[0].toLong(), event.timestamp / 1_000_000)
            Sensor.TYPE_PRESSURE -> onPressure(event.values[0])
        }
    }

    fun onCounter(counter: Long, eventMs: Long = SystemClock.elapsedRealtime()) {
        val boot = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
        app.store.refreshDay()
        val updated = log.add(counter, boot, System.currentTimeMillis())
        if (updated.days != log.days || updated.lastCounter != log.lastCounter) {
            prefs.edit { putString("steps", json.encodeToString(StepLog.serializer(), updated)) }
        }
        log = updated
        session?.let { updateSession(it, eventMs) }
        app.routes.onStepTotal(log.total)
    }

    private fun updateSession(s: LiveSession, eventMs: Long) {
        val first = s.firstTotal ?: log.total.also { s.firstTotal = it }
        s.steps = (log.total - first).toInt()
        s.distance = s.steps * stride(s.type)
        recent.addLast(eventMs to log.total)
        while (recent.size > 2 && eventMs - recent.first().first > 15_000) recent.removeFirst()
        val (t0, n0) = recent.first()
        val perSec = if (eventMs - t0 >= 3000) (log.total - n0) * 1000.0 / (eventMs - t0) else null
        s.cadence = perSec
        s.pace = perSec?.takeIf { it > 0.3 }?.let { 1 / (it * stride(s.type)) }
    }

    /** Three metres up with steps taken along the way counts as a floor (lifts don't). */
    private fun onPressure(hPa: Float) {
        val altitude = SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, hPa).toDouble()
        if (climb.add(altitude) <= 0) return
        val walked = log.total - climbTotal
        climbTotal = log.total
        if (walked < 6 || walked > 120) return
        val today = app.store.today.toString()
        floors = if (floorsDay == today) floors + 1 else 1
        floorsDay = today
        prefs.edit { putString("floorsDay", floorsDay).putInt("floors", floors) }
    }

    // ---- Movement recognition ----

    val movementEvents: List<MovementEvent>
        get() = prefs.getString("movements", null)
            ?.let { runCatching { json.decodeFromString(ListSerializer(MovementEvent.serializer()), it) }.getOrNull() }.orEmpty()

    fun onMovement(events: List<MovementEvent>) {
        if (events.isEmpty()) return
        movement = events.maxBy { it.time }.kind
        val cutoff = System.currentTimeMillis() - 8 * 86_400_000L
        val all = (movementEvents + events).filter { it.time > cutoff }
        prefs.edit { putString("movements", json.encodeToString(ListSerializer(MovementEvent.serializer()), all)) }
    }

    // ---- Live session ----

    fun startSession(type: ActivityType) {
        if (session != null || app.routes.session != null) return
        enable {
            recent.clear()
            session = LiveSession(type, System.currentTimeMillis())
            updateListening()
            SessionService.start(context)
        }
    }

    /** Ends the live session and returns what was recorded. */
    fun finishSession(): LiveSession? {
        val s = session
        session = null
        updateListening()
        return s
    }

    companion object {
        val PERMISSIONS = if (Build.VERSION.SDK_INT >= 29) arrayOf(Manifest.permission.ACTIVITY_RECOGNITION) else emptyArray()

        fun granted(context: Context) = PERMISSIONS.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }

        /** Reads the step counter once (used in the background). */
        suspend fun readCounter(context: Context): Long? {
            if (!granted(context)) return null
            val sensors = context.getSystemService(SensorManager::class.java)
            val sensor = sensors.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) ?: return null
            return withTimeoutOrNull(5000) {
                suspendCancellableCoroutine { cont ->
                    val listener = object : SensorEventListener {
                        override fun onSensorChanged(event: SensorEvent) {
                            sensors.unregisterListener(this)
                            if (cont.isActive) cont.resume(event.values[0].toLong())
                        }
                        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
                    }
                    cont.invokeOnCancellation { sensors.unregisterListener(listener) }
                    sensors.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_FASTEST)
                }
            }
        }
    }
}

/** Reads the step counter through the day so steps land on the right date, and refreshes the widget. */
class StepWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.Main) {
        MotionTracker.readCounter(applicationContext)?.let { app.motion.onCounter(it) }
        app.store.refreshDay()
        FitWidget.update(applicationContext)
        Result.success()
    }
}

/** Receives "started walking / running / cycling…" from Google Play services, also while the app is closed. */
class MovementReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = ActivityTransitionResult.extractResult(intent) ?: return
        val pending = goAsync()
        app.scope.launch {
            try {
                MotionTracker.readCounter(context)?.let { app.motion.onCounter(it) }
                val offset = System.currentTimeMillis() - SystemClock.elapsedRealtime()
                app.motion.onMovement(result.transitionEvents.mapNotNull { e ->
                    KINDS[e.activityType]?.let { MovementEvent(it, offset + e.elapsedRealTimeNanos / 1_000_000, app.motion.log.total) }
                })
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private val KINDS = mapOf(
            DetectedActivity.WALKING to Movement.WALKING, DetectedActivity.RUNNING to Movement.RUNNING,
            DetectedActivity.ON_BICYCLE to Movement.CYCLING, DetectedActivity.IN_VEHICLE to Movement.VEHICLE,
            DetectedActivity.STILL to Movement.STILL,
        )

        fun subscribe(context: Context) {
            if (!MotionTracker.granted(context)) return
            val request = ActivityTransitionRequest(KINDS.keys.map {
                ActivityTransition.Builder().setActivityType(it)
                    .setActivityTransition(ActivityTransition.ACTIVITY_TRANSITION_ENTER).build()
            })
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            val pi = PendingIntent.getBroadcast(context, 0, Intent(context, MovementReceiver::class.java), flags)
            try {
                ActivityRecognition.getClient(context).requestActivityTransitionUpdates(request, pi)
                    .addOnFailureListener { Log.w("FitTrack", "Movement recognition unavailable: ${it.message}") }
            } catch (e: SecurityException) {
                Log.w("FitTrack", "Movement recognition not permitted", e)
            }
        }
    }
}
