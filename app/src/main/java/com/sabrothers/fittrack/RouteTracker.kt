package com.sabrothers.fittrack

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat

/** GPS tracking for walks, runs, hikes and rides, plus the user's position for the map. */
class RouteTracker(private val context: Context) {
    class Session(
        val type: ActivityType,
        val start: Long,
        /** Set for the 12-minute stamina test: the session finishes itself at this moving time. */
        val testSeconds: Int?,
        val autoStarted: Boolean,
    ) {
        /** The line being followed: a planned route, a saved one, or the way back. */
        var guide by mutableStateOf<PathGuide?>(null)
        val points = mutableStateListOf<GeoPoint>()
        val altitudes = ArrayList<Double>()
        var distance by mutableDoubleStateOf(0.0)
        var elevationGain by mutableDoubleStateOf(0.0)
        var speed by mutableStateOf<Double?>(null)
        var maxAltitude by mutableStateOf<Double?>(null)
        var steps by mutableIntStateOf(0)
        var pausedAt by mutableStateOf<Long?>(null)
        var pausedTotal by mutableLongStateOf(0)
        var autoPaused by mutableStateOf(false)
        internal var firstStepTotal: Long? = null
        internal var lastMovedAt = start
        internal var anchor: Location? = null

        fun movingSec(now: Long): Double =
            maxOf(0, now - start - pausedTotal - (pausedAt?.let { now - it } ?: 0)) / 1000.0
    }

    private val manager = context.getSystemService(LocationManager::class.java)
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val barometer: Sensor? = sensors.getDefaultSensor(Sensor.TYPE_PRESSURE)
    private var climb = ClimbMeter(1.5)
    private var last: Location? = null
    private var updating = false
    private val saver = TrackSaver(context, app.scope)
    private var savedAt = 0L

    var access by mutableStateOf(Access.NOT_ASKED)
        private set
    var location by mutableStateOf<GeoPoint?>(null)
        private set
    var session by mutableStateOf<Session?>(null)
        private set
    var weakSignal by mutableStateOf(false)
        private set
    private var lastFixAt = 0L

    val hasFreshFix get() = SystemClock.elapsedRealtime() - lastFixAt < 20_000
    val isPaused get() = session?.pausedAt != null

    fun updateAccess() {
        access = when {
            has(Manifest.permission.ACCESS_FINE_LOCATION) -> Access.ALLOWED
            app.wasAsked(PERMISSIONS) -> Access.DENIED
            else -> Access.NOT_ASKED
        }
    }

    private fun has(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED

    /** Start following the user's position for the map, asking for permission the first time. */
    fun locate(askIfNeeded: Boolean = true, then: () -> Unit = {}) {
        updateAccess()
        when {
            access == Access.ALLOWED -> { startUpdates(); then() }
            askIfNeeded -> app.ask(PERMISSIONS) {
                updateAccess()
                if (access == Access.ALLOWED) { startUpdates(); then() }
            }
        }
    }

    /** Stop GPS when no session is running and the map isn't on screen (saves battery). */
    fun idle() {
        if (session != null || !updating) return
        updating = false
        manager.removeUpdates(listener)
    }

    // The empty overrides matter: before Android 11 these methods have no default implementation.
    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) = handle(location)
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    }

    @SuppressLint("MissingPermission") // Only called when access is ALLOWED.
    private fun startUpdates() {
        if (updating) return
        updating = true
        val providers = manager.allProviders
        if (location == null) {
            location = providers.mapNotNull { manager.getLastKnownLocation(it) }.maxByOrNull { it.time }?.let { GeoPoint(it.latitude, it.longitude) }
        }
        for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            if (p in providers) manager.requestLocationUpdates(p, 1000, 0f, listener, Looper.getMainLooper())
        }
    }

    // ---- Session ----

    fun start(type: ActivityType, guide: PathGuide? = null, testSeconds: Int? = null, auto: Boolean = false) {
        if (session != null || app.motion.session != null) return
        locate {
            if (session != null) return@locate
            last = null
            climb = ClimbMeter(if (barometer != null) 1.5 else 4.0)
            run(Session(type, System.currentTimeMillis(), testSeconds, auto).also { it.guide = guide })
            location?.let { OfflineMaps.saveAround(context, it) }
        }
    }

    private fun run(s: Session) {
        session = s
        barometer?.let { sensors.registerListener(pressure, it, SensorManager.SENSOR_DELAY_NORMAL) }
        app.motion.updateListening()
        SessionService.start(context)
        save(s)
    }

    /** Brings back a walk that was cut off because the app was closed or the phone switched off. */
    fun restore() {
        if (session != null || app.motion.session != null) return
        val t = saver.read() ?: return
        val now = System.currentTimeMillis()
        val s = Session(t.type, t.start, null, t.autoStarted)
        s.points += t.points
        s.altitudes += t.altitudes
        s.maxAltitude = t.maxAltitude
        s.distance = t.distance
        s.elevationGain = t.elevationGain
        s.steps = t.steps
        s.pausedTotal = t.pausedTotal
        s.guide = PathGuide.of(t.guide, t.back)
        s.lastMovedAt = now
        // After a short break carry on by itself; after a long one wait to be resumed.
        if (t.pausedAt == null && now - t.savedAt < 30 * 60_000) s.pausedTotal += now - t.savedAt
        else s.pausedAt = t.pausedAt ?: t.savedAt
        s.autoPaused = t.autoPaused // resumes by itself on moving
        last = null
        climb = ClimbMeter(if (barometer != null) 1.5 else 4.0)
        run(s)
        locate(askIfNeeded = false)
        app.store.show("Your ${t.type.label.lowercase()} session was recovered. " + when {
            s.pausedAt == null -> "Still recording."
            s.autoPaused -> "It continues when you move."
            else -> "It's paused."
        })
    }

    private fun save(s: Session) {
        savedAt = System.currentTimeMillis()
        saver.save(SavedTrack(s.type, s.start, savedAt, s.pausedAt, s.pausedTotal, s.points.toList(), s.altitudes.toList(), s.maxAltitude,
            s.distance, s.elevationGain, s.steps, s.autoStarted, s.guide?.points, s.guide?.back == true, s.autoPaused))
    }

    /** Guides the user back to the start along the track they walked. Works without internet. */
    fun takeMeBack() {
        val s = session ?: return
        s.guide = PathGuide.wayBack(s.points + listOfNotNull(location))
        location?.let { s.guide?.update(it) }
        save(s)
    }

    fun stopGuiding() {
        val s = session ?: return
        s.guide = null
        save(s)
    }

    fun togglePause() {
        val s = session ?: return
        val now = System.currentTimeMillis()
        val p = s.pausedAt
        if (p != null) {
            s.pausedTotal += now - p
            s.pausedAt = null
            last = null // don't draw a straight line across the pause
            climb.reset()
            s.lastMovedAt = now
        } else s.pausedAt = now
        s.autoPaused = false
        save(s)
    }

    /** Pause/resume without user action (when you stop or start moving). */
    fun setAutoPaused(paused: Boolean) {
        val s = session ?: return
        if (paused == (s.pausedAt != null)) return
        togglePause()
        s.autoPaused = paused
        save(s)
    }

    fun finish(): Session? {
        val s = session ?: return null
        if (s.pausedAt != null) togglePause()
        discard()
        return s
    }

    fun discard() {
        sensors.unregisterListener(pressure)
        session = null
        saver.clear()
        app.motion.updateListening()
        if (!app.foreground || app.store.selectedTab != Tab.ROUTES) idle()
    }

    /** Ends the stamina test at its time limit. Called on every tick and location. */
    fun checkTest() {
        val s = session ?: return
        val limit = s.testSeconds ?: return
        if (s.movingSec(System.currentTimeMillis()) < limit) return
        app.buzz()
        finish()?.let { app.store.logRoute(it) }
    }

    fun onStepTotal(total: Long) {
        val s = session ?: return
        if (s.type == ActivityType.CYCLING) return
        s.steps = (total - (s.firstStepTotal ?: (total - s.steps).also { s.firstStepTotal = it })).toInt()
    }

    private val pressure = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val s = session ?: return
            if (s.pausedAt != null) return
            s.elevationGain += climb.add(SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, event.values[0]).toDouble())
        }
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    private fun handle(loc: Location) {
        val s = session
        // Network positions are only good enough for "where am I" before GPS has a fix.
        if (loc.provider != LocationManager.GPS_PROVIDER && (s != null || hasFreshFix)) return
        location = GeoPoint(loc.latitude, loc.longitude)
        if (loc.provider == LocationManager.GPS_PROVIDER) lastFixAt = SystemClock.elapsedRealtime()
        if (s == null) return
        val ageMs = (SystemClock.elapsedRealtimeNanos() - loc.elapsedRealtimeNanos) / 1_000_000
        if (ageMs > 15_000) return
        weakSignal = !loc.hasAccuracy() || loc.accuracy > 30
        if (weakSignal) return

        val anchor = s.anchor
        if (anchor == null || loc.distanceTo(anchor) >= 8) {
            if (anchor != null) s.lastMovedAt = System.currentTimeMillis()
            s.anchor = loc
        }
        if (s.pausedAt == null) record(s, loc)
        s.guide?.let { g ->
            val before = g.progress
            val now = g.update(GeoPoint(loc.latitude, loc.longitude))
            if (now.arrived && before?.arrived != true) {
                app.buzz()
                app.store.show(if (g.back) "You're back where you started." else "You've reached the end of the route.")
            } else if (g.back && !now.arrived && now.offPath && before?.offPath == false) app.buzz()
        }
        if (System.currentTimeMillis() - savedAt > 10_000) save(s)
        checkTest()
    }

    private fun record(s: Session, loc: Location) {
        s.speed = if (loc.hasSpeed()) loc.speed.toDouble() else null
        last?.let {
            val d = loc.distanceTo(it)
            if (d < 3) return // jitter while standing still
            s.distance += d
        }
        last = loc
        val altitude = if (loc.hasAltitude()) loc.altitude else s.altitudes.lastOrNull()
        if (altitude != null) {
            // The first fixes may come without an altitude.
            if (s.maxAltitude == null) s.altitudes.fill(altitude)
            s.maxAltitude = maxOf(s.maxAltitude ?: altitude, altitude)
            if (barometer == null && loc.hasAltitude()) s.elevationGain += climb.add(altitude)
        }
        s.points += GeoPoint(loc.latitude, loc.longitude)
        s.altitudes += altitude ?: 0.0
    }

    companion object {
        val PERMISSIONS = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    }
}
