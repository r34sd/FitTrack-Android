package com.sabrothers.fittrack.ui

import android.content.Context
import android.graphics.Color as AndroidColor
import android.graphics.RectF
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.view.Gravity
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.sabrothers.fittrack.GeoPoint
import com.sabrothers.fittrack.OfflineMaps
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import kotlin.coroutines.resume

/** Used when the map can't load, so the walked line still shows without internet. */
private const val BLANK = """{"version":8,"sources":{},"layers":[{"id":"bg","type":"background","paint":{"background-color":"#0C0C10"}}]}"""

/** Where the map should look. A new value moves the camera. */
sealed interface MapTarget {
    data class Fit(val points: List<GeoPoint>) : MapTarget
    /** Keep the user in the middle until they drag the map. */
    data class Follow(val id: Int) : MapTarget
}

data class MapPin(val name: String, val point: GeoPoint, val selected: Boolean)

/** OpenStreetMap map in the app's dark style (MapLibre with OpenFreeMap tiles). */
@Composable
fun InkMap(
    modifier: Modifier, track: List<GeoPoint> = emptyList(), guide: List<GeoPoint> = emptyList(), guideOnTop: Boolean = false, pins: List<MapPin> = emptyList(),
    user: GeoPoint? = null, fit: MapTarget? = null, interactive: Boolean = true, end: GeoPoint? = null,
    topInset: Dp = 0.dp, bottomInset: Dp = 0.dp, onBlank: (Boolean) -> Unit = {}, onPin: (Int) -> Unit = {},
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val pinClick by rememberUpdatedState(onPin)
    val blank by rememberUpdatedState(onBlank)
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    var following by remember { mutableStateOf(false) }
    // Set when following starts; afterwards the user's own zoom level is kept.
    var zoomIn by remember { mutableStateOf(false) }
    val view = remember {
        MapLibre.getInstance(context)
        // A texture (not a surface) so the map can be clipped and scrolled like any other view.
        MapView(context, MapLibreMapOptions.createFromAttributes(context).textureMode(true).foregroundLoadColor(Ink.bg.toArgb())).apply { onCreate(null) }
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> view.onStart()
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                Lifecycle.Event.ON_STOP -> view.onStop()
                else -> {}
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) view.onPause()
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) view.onStop()
            map = null
            style = null
            view.onDestroy()
        }
    }

    LaunchedEffect(view) {
        view.getMapAsync { m ->
            m.uiSettings.apply {
                setAllGesturesEnabled(interactive)
                isLogoEnabled = false
                isCompassEnabled = false
                // The attribution button credits OpenStreetMap, as its licence requires.
                attributionGravity = Gravity.BOTTOM or Gravity.START
                setAttributionTintColor(AndroidColor.WHITE)
            }
            m.addOnCameraMoveStartedListener { if (it == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) following = false }
            m.addOnMapClickListener { at ->
                val p = m.projection.toScreenLocation(at)
                val r = 24 * density.density
                val hit = m.queryRenderedFeatures(RectF(p.x - r, p.y - r, p.x + r, p.y + r), "pins").firstOrNull()
                hit?.getNumberProperty("index")?.let { pinClick(it.toInt()) }
                hit != null
            }
            map = m
        }
    }

    LaunchedEffect(map) {
        val m = map ?: return@LaunchedEffect
        // Needs the internet or a saved copy. MapLibre waits without an error when there's neither, so after a moment
        // draw on a plain background instead, and try again once there's a connection.
        while (true) {
            style = null
            style = withTimeoutOrNull(4000) { m.load(Style.Builder().fromUri(OfflineMaps.STYLE)) }
            blank(style == null)
            if (style != null) break
            style = m.load(Style.Builder().fromJson(BLANK))
            do delay(5000) while (!context.isOnline())
        }
    }

    AndroidView({ view }, modifier)

    LaunchedEffect(map, topInset, bottomInset) {
        map?.uiSettings?.apply {
            val gap = with(density) { 8.dp.roundToPx() }
            setAttributionMargins(gap, 0, 0, with(density) { bottomInset.roundToPx() } + gap)
        }
    }

    // Track size is the key: the live list grows in place.
    LaunchedEffect(style, track.size, track.firstOrNull()) { style?.line("track", track) }
    LaunchedEffect(style, guide, guideOnTop) {
        style?.line("guide", if (guideOnTop) emptyList() else guide)
        style?.line("back", if (guideOnTop) guide else emptyList())
    }
    LaunchedEffect(style, user) { style?.points("user", listOfNotNull(user)) }
    val start = track.firstOrNull()
    LaunchedEffect(style, start, end) {
        val marks = listOfNotNull(start, end)
        style?.points("ends", marks)
        style?.points("end-names", marks)
    }
    LaunchedEffect(style, pins) {
        style?.getSourceAs<GeoJsonSource>("pins")?.setGeoJson(FeatureCollection.fromFeatures(pins.mapIndexed { i, p ->
            Feature.fromGeometry(p.point.geo()).apply { addNumberProperty("index", i); addStringProperty("name", p.name); addBooleanProperty("selected", p.selected) }
        }))
    }

    LaunchedEffect(map, fit) {
        val m = map ?: return@LaunchedEffect
        when (fit) {
            is MapTarget.Follow -> { following = true; zoomIn = true }
            is MapTarget.Fit -> {
                following = false
                val spread = fit.points.distinct()
                if (spread.isEmpty()) return@LaunchedEffect
                val update = if (spread.size == 1) CameraUpdateFactory.newLatLngZoom(spread[0].latLng(), 14.5)
                else {
                    val edge = with(density) { (if (interactive) 48.dp else 28.dp).roundToPx() }
                    CameraUpdateFactory.newLatLngBounds(LatLngBounds.Builder().includes(spread.map { it.latLng() }).build(),
                        edge, edge + with(density) { topInset.roundToPx() }, edge, edge + with(density) { bottomInset.roundToPx() })
                }
                if (interactive) m.animateCamera(update, 700) else view.post { m.moveCamera(update) }
            }
            null -> {}
        }
    }
    LaunchedEffect(map, user, following, fit) {
        val m = map ?: return@LaunchedEffect
        if (!following || user == null) return@LaunchedEffect
        val zoom = m.cameraPosition.zoom.let { if (zoomIn) maxOf(it, 15.5) else it }
        val shift = with(density) { ((bottomInset - topInset) / 2).toPx() }
        m.animateCamera(CameraUpdateFactory.newCameraPosition(org.maplibre.android.camera.CameraPosition.Builder().target(user.latLng()).zoom(zoom)
            .padding(0.0, maxOf(0f, -2 * shift).toDouble(), 0.0, maxOf(0f, 2 * shift).toDouble()).build()), 600)
        zoomIn = false
    }
}

private suspend fun MapLibreMap.load(builder: Style.Builder): Style = suspendCancellableCoroutine { cont ->
    setStyle(builder) { if (cont.isActive) { addLayers(it); cont.resume(it) } }
}

private fun Context.isOnline(): Boolean {
    val manager = getSystemService(ConnectivityManager::class.java)
    return manager.getNetworkCapabilities(manager.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
}

private fun GeoPoint.latLng() = LatLng(lat, lon)
private fun GeoPoint.geo(): Point = Point.fromLngLat(lon, lat)

private fun Style.line(id: String, points: List<GeoPoint>) {
    val features = if (points.size > 1) listOf(Feature.fromGeometry(LineString.fromLngLats(points.map { it.geo() }))) else emptyList()
    getSourceAs<GeoJsonSource>(id)?.setGeoJson(FeatureCollection.fromFeatures(features))
}

private fun Style.points(id: String, points: List<GeoPoint>) {
    getSourceAs<GeoJsonSource>(id)?.setGeoJson(FeatureCollection.fromFeatures(points.mapIndexed { i, p -> Feature.fromGeometry(p.geo()).apply { addNumberProperty("index", i) } }))
}

private fun addLayers(style: Style) {
    listOf("guide", "track", "back", "ends", "end-names", "pins", "user").forEach { style.addSource(GeoJsonSource(it)) }
    val round = arrayOf(lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND))
    style.addLayer(LineLayer("guide", "guide").withProperties(*round, lineColor(Ink.aqua.toArgb()), lineWidth(5f), lineDasharray(arrayOf(0.2f, 2f))))
    style.addLayer(LineLayer("track", "track").withProperties(*round, lineColor(Color(0xFFFF5A5F).toArgb()), lineWidth(6f)))
    style.addLayer(LineLayer("back", "back").withProperties(*round, lineColor(Ink.aqua.toArgb()), lineWidth(6f), lineDasharray(arrayOf(0.2f, 1.8f))))
    style.addLayer(CircleLayer("ends", "ends").withProperties(
        // A bigger start dot and names on opposite sides, so both show when a walk ends where it began.
        circleRadius(Expression.match(Expression.get("index"), Expression.literal(10f), Expression.stop(1, 6f))), circleStrokeWidth(2.5f), circleStrokeColor(AndroidColor.WHITE),
        circleColor(Expression.match(Expression.get("index"), Expression.color(Ink.green.toArgb()), Expression.stop(1, Expression.color(Ink.ember.toArgb()))))))
    style.addLayer(CircleLayer("pins", "pins").withProperties(circleRadius(9f), circleStrokeWidth(2.5f), circleStrokeColor(AndroidColor.WHITE),
        circleColor(Expression.switchCase(Expression.get("selected"), Expression.color(Ink.ember.toArgb()), Expression.color(Ink.aqua.toArgb())))))
    style.addLayer(SymbolLayer("pin-names", "pins").withProperties(textField(Expression.get("name")), textFont(arrayOf("Noto Sans Regular")), textSize(12f),
        textColor(Ink.text.toArgb()), textHaloColor(Ink.bg.toArgb()), textHaloWidth(1.5f), textOffset(arrayOf(0f, 1.1f)), textAnchor(Property.TEXT_ANCHOR_TOP), textMaxWidth(9f), textOptional(true)))
    // Names have a source of their own: without internet the font may be missing, which must not hide the dots.
    style.addLayer(SymbolLayer("end-names", "end-names").withProperties(
        textField(Expression.match(Expression.get("index"), Expression.literal("Start"), Expression.stop(1, "End"))), textFont(arrayOf("Noto Sans Regular")), textSize(13f),
        textColor(Ink.text.toArgb()), textHaloColor(Ink.bg.toArgb()), textHaloWidth(1.5f), textAllowOverlap(true),
        textAnchor(Expression.match(Expression.get("index"), Expression.literal(Property.TEXT_ANCHOR_BOTTOM), Expression.stop(1, Property.TEXT_ANCHOR_TOP))),
        textOffset(Expression.match(Expression.get("index"), Expression.literal(arrayOf(0f, -1.1f)), Expression.stop(1, Expression.literal(arrayOf(0f, 1.1f)))))))
    style.addLayer(CircleLayer("user", "user").withProperties(circleRadius(8f), circleColor(Color(0xFF3B8BFF).toArgb()), circleStrokeWidth(3f), circleStrokeColor(AndroidColor.WHITE)))
}
