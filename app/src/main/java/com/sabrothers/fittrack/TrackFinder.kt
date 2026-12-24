package com.sabrothers.fittrack

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException

object Http {
    private const val AGENT = "FitnessRouteFinder/1.0 (Android)"

    /** Fetches [url] (POSTing [form] if given) and returns the body. Throws IOException on any failure. */
    suspend fun text(url: String, form: String? = null): String = withContext(Dispatchers.IO) {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 25_000
            c.setRequestProperty("User-Agent", AGENT)
            if (form != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                c.outputStream.use { it.write(form.encodeToByteArray()) }
            }
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode} from ${c.url.host}")
            c.inputStream.use { it.readBytes().decodeToString() }
        } finally {
            c.disconnect()
        }
    }
}

enum class PlaceKind { PARK, PEAK, TRAIL, NATIONAL_PARK, BEACH, STADIUM, TRACK, CYCLEWAY, PROMENADE }

/**
 * Finds good places to walk, run, hike or cycle around a point, ranks them, and gets directions there.
 * Data comes from OpenStreetMap (Overpass for places, Photon for area names, OSRM for directions).
 */
class TrackFinder(private val scope: CoroutineScope) {
    enum class Mode(val label: String, val activity: ActivityType) {
        WALKING("Walking", ActivityType.WALKING), RUNNING("Running", ActivityType.RUNNING),
        HIKING("Hiking", ActivityType.HIKING), CYCLING("Cycling", ActivityType.CYCLING);

        /** Search radius in metres. */
        val radius get() = if (this == HIKING) 30_000 else 6_000
    }

    data class Place(val name: String, val category: String, val kind: PlaceKind, val point: GeoPoint, val distance: Double, val score: Double)
    data class Route(val points: List<GeoPoint>, val distance: Double, val seconds: Double)

    var mode by mutableStateOf(Mode.WALKING)
        private set
    var places by mutableStateOf<List<Place>>(emptyList())
        private set
    var isSearching by mutableStateOf(false)
        private set
    var areaName by mutableStateOf<String?>(null)
        private set
    var message by mutableStateOf<String?>(null)
    var selected by mutableStateOf<Place?>(null)
        private set
    var route by mutableStateOf<Route?>(null)
        private set
    var routeLoading by mutableStateOf(false)
        private set

    private var center: GeoPoint? = null
    private var searchJob: Job? = null
    private var routeJob: Job? = null

    fun changeMode(m: Mode) {
        mode = m
        center?.let { search(it, areaName) }
    }

    /** Finds an area by name ("Hyde Park", "Riyadh", "Brooklyn") and searches tracks there. */
    fun searchArea(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        run {
            val body = Http.text("https://photon.komoot.io/api/?limit=1&q=" + URLEncoder.encode(q, "UTF-8"))
            val hit = json.parseToJsonElement(body).jsonObject["features"]?.jsonArray?.firstOrNull()?.jsonObject
            if (hit == null) { message = "Couldn't find \"$q\"."; return@run }
            val (lon, lat) = hit.getValue("geometry").jsonObject.getValue("coordinates").jsonArray.map { it.jsonPrimitive.double }
            find(GeoPoint(lat, lon), hit["properties"]?.jsonObject?.text("name") ?: q)
        }
    }

    fun search(around: GeoPoint, name: String?) = run { find(around, name) }

    private fun run(block: suspend () -> Unit) {
        searchJob?.cancel()
        searchJob = scope.launch {
            isSearching = true
            message = null
            select(null, null)
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                places = emptyList()
                message = "Couldn't reach the map service. Check your internet connection and try again."
            }
            isSearching = false
        }
    }

    private suspend fun find(around: GeoPoint, name: String?) {
        center = around
        areaName = name
        val mode = mode
        val form = "data=" + URLEncoder.encode(query(mode, around), "UTF-8")
        val body = try {
            Http.text("https://overpass-api.de/api/interpreter", form)
        } catch (e: IOException) {
            Http.text("https://overpass.private.coffee/api/interpreter", form) // the main server is sometimes busy
        }
        places = withContext(Dispatchers.Default) { parse(body, mode, around, Locale.getDefault().language) }
        if (places.isEmpty()) message = "No tracks found here. Try another area."
    }

    /** Chooses a place and loads the way there. */
    fun select(place: Place?, from: GeoPoint?) {
        routeJob?.cancel()
        selected = place
        route = null
        routeLoading = false
        if (place == null || from == null) return
        routeLoading = true
        val mode = mode
        routeJob = scope.launch {
            route = try {
                val profile = if (mode == Mode.CYCLING) "routed-bike/route/v1/driving" else "routed-foot/route/v1/driving"
                parseRoute(Http.text("https://routing.openstreetmap.de/$profile/${from.lon},${from.lat};${place.point.lon},${place.point.lat}?overview=full&geometries=geojson"), mode)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            routeLoading = false
        }
    }

    fun googleMapsUrl(place: Place) =
        "https://www.google.com/maps/dir/?api=1&destination=${place.point.lat},${place.point.lon}&travelmode=" +
            if (mode == Mode.CYCLING) "bicycling" else "walking"

    companion object {
        private fun JsonObject.text(key: String) = this[key]?.jsonPrimitive?.contentOrNull

        fun query(mode: Mode, c: GeoPoint): String {
            fun near(radius: Int) = String.format(Locale.US, "(around:%d,%.5f,%.5f)", radius, c.lat, c.lon)
            val filters = when (mode) {
                Mode.WALKING -> listOf("""nwr["leisure"~"^(park|garden|nature_reserve)$"]""", """way["highway"~"^(footway|path|pedestrian)$"]""",
                    """relation["route"~"^(foot|hiking)$"]""", """nwr["natural"="beach"]""")
                Mode.RUNNING -> listOf("""nwr["leisure"~"^(park|track|stadium)$"]""", """way["highway"~"^(footway|path|pedestrian)$"]""",
                    """relation["route"~"^(foot|running)$"]""")
                Mode.HIKING -> listOf("""node["natural"="peak"]""", """relation["route"="hiking"]""", """nwr["leisure"="nature_reserve"]""",
                    """nwr["boundary"="national_park"]""", """way["highway"="path"]""")
                Mode.CYCLING -> listOf("""way["highway"="cycleway"]""", """relation["route"="bicycle"]""", """nwr["leisure"="park"]""")
            }
            // Cities have thousands of named paths. Look for those closer in, and limit each kind separately,
            // so they can't crowd out the parks.
            return "[out:json][timeout:20];" + filters.joinToString("") {
                val paths = it.startsWith("way[\"highway\"~") || it.startsWith("way[\"highway\"=\"path\"")
                "$it[\"name\"]${near(if (paths) mode.radius / 3 else mode.radius)};out center tags ${if (paths) 400 else 1000};"
            }
        }

        fun parse(body: String, mode: Mode, center: GeoPoint, language: String): List<Place> {
            val limit = if (mode == Mode.HIKING) 70_000.0 else 15_000.0
            val found = (json.parseToJsonElement(body).jsonObject["elements"] as? JsonArray).orEmpty().mapNotNull { el ->
                val o = el.jsonObject
                val at = o["center"]?.jsonObject ?: o
                val point = GeoPoint(at["lat"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null, at["lon"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null)
                val tags = o["tags"]?.jsonObject ?: return@mapNotNull null
                val name = tags.text("name:$language") ?: tags.text("name") ?: return@mapNotNull null
                val distance = metresBetween(center, point)
                if (distance > limit) return@mapNotNull null
                val (category, kind, bonus) = classify(tags.mapValues { it.value.jsonPrimitive.content }, name, mode)
                Place(name, category, kind, point, distance, bonus - distance / 1000 * if (mode == Mode.HIKING) 0.12 else 0.55)
            }
            // Best first, without duplicates (same name, or within 150 m of a better one).
            val out = ArrayList<Place>()
            for (p in found.sortedByDescending { it.score }) {
                if (out.size == 12) break
                if (out.none { it.name.equals(p.name, ignoreCase = true) || metresBetween(it.point, p.point) < 150 }) out += p
            }
            return out
        }

        private val trailWords = listOf("trail", "track", "walk", "path", "promenade", "corniche", "greenway", "boardwalk", "waterfront", "loop")
        private val bikeWords = listOf("bike", "cycl", "bicycle", "velo")

        private fun classify(tags: Map<String, String>, name: String, mode: Mode): Triple<String, PlaceKind, Double> {
            val lower = name.lowercase()
            var bonus = 0.0
            if (trailWords.any { it in lower }) bonus += 3
            if (mode == Mode.CYCLING && bikeWords.any { it in lower }) bonus += 3
            return when {
                tags["natural"] == "peak" -> Triple("Mountain", PlaceKind.PEAK, bonus + 4)
                tags["boundary"] == "national_park" -> Triple("National park", PlaceKind.NATIONAL_PARK, bonus + 3)
                tags["leisure"] == "nature_reserve" -> Triple("Nature reserve", PlaceKind.NATIONAL_PARK, bonus + 2.5)
                tags["leisure"] == "track" -> Triple("Running track", PlaceKind.TRACK, bonus + 3)
                tags["leisure"] == "stadium" -> Triple("Stadium", PlaceKind.STADIUM, bonus + 1.5)
                tags["leisure"] == "park" -> Triple("Park", PlaceKind.PARK, bonus + 2.5)
                tags["leisure"] == "garden" -> Triple("Garden", PlaceKind.PARK, bonus + 1)
                tags["natural"] == "beach" -> Triple("Beach", PlaceKind.BEACH, bonus + 2)
                tags["highway"] == "cycleway" || tags["route"] == "bicycle" -> Triple("Cycling track", PlaceKind.CYCLEWAY, bonus + 2)
                tags["route"] != null -> Triple("Trail", PlaceKind.TRAIL, bonus + 2)
                tags["highway"] == "pedestrian" -> Triple("Promenade", PlaceKind.PROMENADE, bonus)
                else -> Triple("Path", PlaceKind.TRAIL, bonus + 0.5)
            }
        }

        fun parseRoute(body: String, mode: Mode): Route? {
            val r = json.parseToJsonElement(body).jsonObject["routes"]?.jsonArray?.firstOrNull()?.jsonObject ?: return null
            val points = r.getValue("geometry").jsonObject.getValue("coordinates").jsonArray.map {
                val (lon, lat) = it.jsonArray.map { n -> n.jsonPrimitive.double }
                GeoPoint(lat, lon)
            }
            val seconds = r.getValue("duration").jsonPrimitive.double
            return Route(points, r.getValue("distance").jsonPrimitive.double, when (mode) {
                Mode.RUNNING -> seconds / 2.1
                Mode.HIKING -> seconds * 1.35 // slower on rough, climbing ground
                else -> seconds
            })
        }
    }
}
