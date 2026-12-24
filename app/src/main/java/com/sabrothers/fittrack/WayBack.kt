package com.sabrothers.fittrack

import android.content.Context
import android.util.AtomicFile
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.io.File
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Compass direction from [a] to [b] in degrees (0 = north, 90 = east). */
fun bearing(a: GeoPoint, b: GeoPoint): Double {
    val la = Math.toRadians(a.lat)
    val lb = Math.toRadians(b.lat)
    val d = Math.toRadians(b.lon - a.lon)
    return (Math.toDegrees(atan2(sin(d) * cos(lb), cos(la) * sin(lb) - sin(la) * cos(lb) * cos(d))) + 360) % 360
}

fun compassPoint(degrees: Double) =
    listOf("north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west")[((degrees + 22.5) / 45).toInt() % 8]

/**
 * Guides someone along a line of points, using only GPS: no map or internet needed.
 * [back] means the line leads back to where the session started.
 */
class PathGuide(val points: List<GeoPoint>, val back: Boolean) {
    /** [remaining] metres along the line, [offBy] metres away from it, and which way to head ([direction], degrees). */
    data class Progress(val remaining: Double, val offBy: Double, val direction: Double, val offPath: Boolean, val arrived: Boolean)

    private class Hit(val segment: Int, val along: Double, val off: Double, val point: GeoPoint)

    /** Metres from the beginning to each point. */
    private val reach = DoubleArray(points.size).also { for (i in 1 until points.size) it[i] = it[i - 1] + metresBetween(points[i - 1], points[i]) }
    private var last: Hit? = null

    var progress by mutableStateOf<Progress?>(null)
        private set

    val length get() = reach.last()

    fun update(here: GeoPoint): Progress {
        val hit = locate(here)
        last = hit
        val remaining = length - hit.along
        val before = progress
        // Different limits for leaving and rejoining, so GPS noise doesn't flip it back and forth.
        val offPath = hit.off > if (before?.offPath == true) 20 else 40
        // On the line: aim a little ahead. Off it: aim for the nearest part of it.
        val target = if (hit.off > 25) hit.point else pointAt(hit.along + 25)
        val arrived = before?.arrived == true || (remaining < 20 && hit.off < 25)
        return Progress(remaining, hit.off, bearing(here, target), offPath, arrived).also { progress = it }
    }

    /** What's left of the line, for drawing. */
    fun ahead(): List<GeoPoint> {
        val hit = last ?: return points
        return listOf(hit.point) + points.subList(hit.segment + 1, points.size)
    }

    private fun locate(here: GeoPoint): Hit {
        val all = (0 until points.size - 1).map { project(here, it) }
        val nearest = all.minBy { it.off }
        val before = last
            // A loop begins and ends in the same place: take the earliest part that fits.
            ?: return all.first { it.off <= nearest.off + 15 }
        // Stay near the last position, so paths that cross or double back don't make progress jump.
        val nearby = all.filter { it.along in before.along - 60..before.along + 300 }.minByOrNull { it.off } ?: return nearest
        return if (nearest.off < nearby.off - 20) nearest else nearby
    }

    /** The closest point to [here] on segment [i]. */
    private fun project(here: GeoPoint, i: Int): Hit {
        val a = points[i]
        val b = points[i + 1]
        val kx = M_PER_DEGREE * cos(Math.toRadians(here.lat))
        val ax = (a.lon - here.lon) * kx
        val ay = (a.lat - here.lat) * M_PER_DEGREE
        val dx = (b.lon - a.lon) * kx
        val dy = (b.lat - a.lat) * M_PER_DEGREE
        val lengthSq = dx * dx + dy * dy
        val t = if (lengthSq == 0.0) 0.0 else (-(ax * dx + ay * dy) / lengthSq).coerceIn(0.0, 1.0)
        return Hit(i, reach[i] + t * (reach[i + 1] - reach[i]), hypot(ax + t * dx, ay + t * dy),
            GeoPoint(a.lat + t * (b.lat - a.lat), a.lon + t * (b.lon - a.lon)))
    }

    private fun pointAt(metres: Double): GeoPoint {
        val i = reach.indexOfFirst { it >= metres }
        if (i <= 0) return if (i == 0) points.first() else points.last()
        val t = (metres - reach[i - 1]) / (reach[i] - reach[i - 1])
        return GeoPoint(points[i - 1].lat + t * (points[i].lat - points[i - 1].lat), points[i - 1].lon + t * (points[i].lon - points[i - 1].lon))
    }

    companion object {
        private const val M_PER_DEGREE = 6_371_000 * PI / 180

        /** Null if there's no line to follow. */
        fun of(points: List<GeoPoint>?, back: Boolean = false) =
            points?.takeIf { it.size > 1 && it.any { p -> p != it.first() } }?.let { PathGuide(it, back) }

        /**
         * The way back along a walked track. Detours are left out: where the track passes within 10 m of itself,
         * it goes straight on, so walking up a dead end and back isn't repeated.
         */
        fun wayBack(walked: List<GeoPoint>): PathGuide? {
            if (walked.size < 2) return null
            val line = WorkoutStore.thinRoute(walked, emptyList(), max = 4000).first.asReversed()
            val out = ArrayList<GeoPoint>()
            var i = 0
            while (i < line.size) {
                out += line[i]
                val here = line[i]
                val kx = M_PER_DEGREE * cos(Math.toRadians(here.lat))
                var next = i + 1
                for (j in line.lastIndex downTo i + 2) {
                    if (hypot((line[j].lon - here.lon) * kx, (line[j].lat - here.lat) * M_PER_DEGREE) < 10) { next = j; break }
                }
                i = next
            }
            return of(out, back = true)
        }
    }
}

/** The walk being recorded, as kept on disk in case the app is closed or the battery dies. */
@Serializable
data class SavedTrack(
    val type: ActivityType, val start: Long, val savedAt: Long, val pausedAt: Long?, val pausedTotal: Long,
    val points: List<GeoPoint>, val altitudes: List<Double>, val maxAltitude: Double?, val distance: Double,
    val elevationGain: Double, val steps: Int, val autoStarted: Boolean, val guide: List<GeoPoint>?, val back: Boolean,
    val autoPaused: Boolean = false,
)

/** Reads and writes the current walk. Writes happen in order on a background thread. */
class TrackSaver(context: Context, scope: CoroutineScope) {
    private val file = AtomicFile(File(context.filesDir, "track.json"))
    private val requests = Channel<SavedTrack?>(Channel.CONFLATED)

    init {
        scope.launch(Dispatchers.IO) {
            for (track in requests) {
                if (track == null) { file.delete(); continue }
                val bytes = json.encodeToString(track).encodeToByteArray()
                try {
                    val out = file.startWrite()
                    try { out.write(bytes); file.finishWrite(out) } catch (e: java.io.IOException) { file.failWrite(out) }
                } catch (e: java.io.IOException) {
                    android.util.Log.e("FitTrack", "Couldn't save the current track", e)
                }
            }
        }
    }

    fun save(track: SavedTrack) { requests.trySend(track) }
    fun clear() { requests.trySend(null) }

    fun read(): SavedTrack? = try {
        json.decodeFromString<SavedTrack>(file.readFully().decodeToString())
    } catch (e: java.io.IOException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }
}
