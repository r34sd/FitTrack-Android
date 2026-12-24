package com.sabrothers.fittrack.ui

import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sabrothers.fittrack.*
import kotlin.math.roundToInt

/** Live map, GPS tracking, and the best tracks nearby or anywhere. */
@Composable
fun RoutesScreen() {
    val routes = app.routes
    val finder = app.finder
    val density = LocalDensity.current
    var top by remember { mutableStateOf(0.dp) }
    var bottom by remember { mutableStateOf(0.dp) }
    var follow by remember { mutableIntStateOf(0) }
    var target by remember { mutableStateOf<MapTarget?>(MapTarget.Follow(0)) }
    val session = routes.session
    val following = session?.guide
    var blankMap by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        routes.locate()
        onDispose { routes.idle() }
    }
    val floating = app.floating
    LaunchedEffect(floating) { if (session != null) target = MapTarget.Follow(++follow) }
    // Move the camera to whatever just changed: tracking, a chosen place, or new search results.
    LaunchedEffect(session != null, finder.places, finder.selected, finder.route) {
        val place = finder.selected
        target = when {
            session != null -> MapTarget.Follow(++follow)
            place != null -> MapTarget.Fit(finder.route?.points ?: listOf(place.point))
            finder.places.isNotEmpty() -> MapTarget.Fit(finder.places.map { it.point })
            else -> return@LaunchedEffect
        }
    }
    val choose = { p: TrackFinder.Place -> finder.select(p, routes.location) }
    val findNearMe = {
        routes.locate {
            val here = routes.location
            if (here == null) finder.message = "Getting your location… try again in a moment." else finder.search(here, null)
        }
    }

    Box(Modifier.fillMaxSize()) {
        InkMap(
            Modifier.fillMaxSize(), track = session?.points ?: emptyList(), guide = when {
                following != null -> { following.progress; following.ahead() }
                session != null -> emptyList()
                else -> finder.route?.points ?: emptyList()
            }, guideOnTop = following?.back == true,
            pins = if (session != null) emptyList() else remember(finder.places, finder.selected) { finder.places.map { MapPin(it.name, it.point, it == finder.selected) } },
            user = routes.location, fit = target, topInset = top, bottomInset = bottom, onBlank = { blankMap = it },
        ) { i -> finder.places.getOrNull(i)?.let(choose) }

        if (floating) {
            FloatingStrip(session, Modifier.align(Alignment.BottomCenter).onSizeChanged { top = 0.dp; bottom = with(density) { it.height.toDp() } })
            return@Box
        }

        Column(
            Modifier.fillMaxWidth().onSizeChanged { top = with(density) { it.height.toDp() } }
                .background(Brush.verticalGradient(listOf(Ink.bg, Ink.bg.copy(alpha = 0.85f), Color.Transparent)))
                .statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 20.dp),
            Arrangement.spacedBy(10.dp),
        ) {
            ScreenHeader(if (session != null) "Live · GPS" else finder.areaName?.let { "Exploring · $it" } ?: "Explore", session?.type?.label ?: "Routes")
            if (session == null) SearchBar(findNearMe)
        }

        Column(
            Modifier.align(Alignment.BottomCenter).onSizeChanged { bottom = with(density) { it.height.toDp() } }.padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
            Arrangement.spacedBy(10.dp), Alignment.End,
        ) {
            if (routes.access == Access.ALLOWED) RoundIconButton(Icons.Rounded.MyLocation, "Centre on me", tint = Ink.aqua, container = Ink.card) { target = MapTarget.Follow(++follow) }
            val place = finder.selected
            when {
                session != null -> LivePanel(session, blankMap)
                place != null -> PlacePanel(place)
                routes.access == Access.DENIED && finder.places.isEmpty() && !finder.isSearching -> DeniedPanel()
                else -> ExplorePanel(findNearMe, choose)
            }
        }
    }
}

@Composable
private fun SearchBar(findNearMe: () -> Unit) {
    val finder = app.finder
    val focus = LocalFocusManager.current
    var query by rememberSaveable { mutableStateOf("") }
    InkField(
        query, { query = it }, Modifier.fillMaxWidth().height(48.dp), placeholder = "Search any area, park or city", radius = 24, leading = Icons.Rounded.Search,
        options = KeyboardOptions(imeAction = ImeAction.Search), actions = KeyboardActions(onSearch = { focus.clearFocus(); finder.searchArea(query) }),
        trailing = {
            if (query.isEmpty()) RoundIconButton(Icons.Rounded.NearMe, "Search near me", size = 40.dp, container = Color.Transparent, tint = Ink.aqua) { focus.clearFocus(); findNearMe() }
            else RoundIconButton(Icons.Rounded.Cancel, "Clear", size = 40.dp, container = Color.Transparent, tint = Ink.text3) { query = "" }
        },
    )
    PillPicker(TrackFinder.Mode.entries, finder.mode, height = 34.dp, label = { it.label }) { finder.changeMode(it) }
}

@Composable
private fun ExplorePanel(findNearMe: () -> Unit, choose: (TrackFinder.Place) -> Unit) = PremiumCard(padding = 16.dp, radius = 26) {
    val finder = app.finder
    val mode = finder.mode
    when {
        finder.isSearching -> Row(Modifier.padding(bottom = 12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(20.dp), Ink.aqua, strokeWidth = 2.dp)
            Text("Finding the best ${mode.label.lowercase()} tracks…", color = Ink.text2, style = Type.bodySmall)
        }
        finder.places.isNotEmpty() -> {
            Row {
                Overline("Best ${mode.label} tracks", Modifier.weight(1f), Ink.aqua)
                Text("${finder.places.size} found", color = Ink.text3, style = Type.labelMedium)
            }
            LazyRow(Modifier.padding(top = 10.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                itemsIndexed(finder.places) { i, p ->
                    Column(Modifier.size(164.dp, 108.dp).pressable(round(18)) { choose(p) }.background(Ink.raised).border(1.dp, Ink.hairline, round(18)).padding(12.dp)) {
                        Row(Modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                            Icon(p.kind.icon, null, Modifier.size(16.dp), Ink.aqua)
                            Text("#${i + 1}", color = if (i == 0) Ink.gold else Ink.text3, style = Type.labelMedium)
                        }
                        Text(p.name, Modifier.weight(1f).padding(top = 4.dp), color = Ink.text, style = Type.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        FitText("${p.category} · ${distanceString(p.distance, app.store.useKg)}", Type.labelMedium, color = Ink.text2)
                    }
                }
            }
        }
        else -> Text(finder.message ?: "Find parks, trails and bike paths near you, or search any area above.", Modifier.padding(bottom = 12.dp), color = Ink.text2, style = Type.bodySmall)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlineButton("Best tracks", Modifier.weight(1f), Icons.Rounded.TravelExplore, onClick = findNearMe)
        GradientButton("Start", Modifier.weight(0.8f), mode.activity.icon) { app.routes.start(mode.activity) }
    }
}

@Composable
private fun PlacePanel(place: TrackFinder.Place) = PremiumCard(glow = Ink.aqua, padding = 16.dp, radius = 26) {
    val finder = app.finder
    val km = app.store.useKg
    val route = finder.route
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        IconBadge(place.kind.icon, Ink.aqua, 44.dp)
        Column(Modifier.weight(1f)) {
            Text(place.name, color = Ink.text, style = Type.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("${place.category} · ${distanceString(place.distance, km)} away", color = Ink.text2, style = Type.bodySmall)
        }
        RoundIconButton(Icons.Rounded.Close, "Close", size = 40.dp) { finder.select(null, null) }
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).padding(vertical = 12.dp), Arrangement.Center, Alignment.CenterVertically) {
        when {
            route != null -> {
                Metric(distanceString(route.distance, km), "route")
                Metric(minutesText(route.seconds), finder.mode.label)
                Metric(distanceString(route.distance * 2, km), "there & back")
            }
            finder.routeLoading -> CircularProgressIndicator(Modifier.size(24.dp), Ink.aqua, strokeWidth = 2.dp)
            else -> Text(if (app.routes.location == null) "Turn on location to see the way there." else "No route found, but you can still open it in Google Maps.", Modifier.fillMaxWidth(), color = Ink.text2, style = Type.bodySmall)
        }
    }
    GradientButton(if (route != null) "Start & follow route" else "Start ${finder.mode.label.lowercase()}", icon = Icons.Rounded.Navigation, colors = Brand.aqua) { app.routes.start(finder.mode.activity, guide = PathGuide.of(route?.points)) }
    Spacer(Modifier.height(10.dp))
    OutlineButton("Open in Google Maps", icon = Icons.Rounded.Map) { app.openUrl(finder.googleMapsUrl(place)) }
}

private fun minutesText(sec: Double): String {
    val m = maxOf(1, (sec / 60).roundToInt())
    return if (m < 60) "$m min" else "${m / 60} h ${m % 60} min"
}

@Composable
private fun LivePanel(s: RouteTracker.Session, blankMap: Boolean) {
    val routes = app.routes
    val km = app.store.useKg
    val now = rememberNow()
    var discard by remember { mutableStateOf(false) }
    val paused = s.pausedAt != null
    PremiumCard(glow = Ink.ember, padding = 16.dp, radius = 26) {
        Row(Modifier, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Overline(when {
                paused -> if (s.autoPaused) "Auto-paused" else "Paused"
                s.testSeconds != null -> "Stamina test"
                s.autoStarted -> "Recording · auto"
                else -> "Recording"
            }, color = if (paused) Ink.gold else Ink.ember)
            Text(when { !routes.hasFreshFix && s.points.isEmpty() -> "Waiting for GPS…"; routes.weakSignal -> "Weak GPS"; else -> "" }, Modifier.weight(1f), color = Ink.gold, style = Type.labelMedium)
        }
        val seconds = s.testSeconds?.let { maxOf(0.0, it - s.movingSec(now)) } ?: s.movingSec(now)
        Text(durationString(seconds), Modifier.fillMaxWidth().padding(top = 6.dp), color = if (s.testSeconds != null) Ink.gold else Ink.text, style = Type.displaySmall, textAlign = TextAlign.Center)
        if (s.testSeconds != null) Text("left · go as far as you can", Modifier.fillMaxWidth(), color = Ink.text2, style = Type.labelMedium, textAlign = TextAlign.Center)
        Row(Modifier.padding(top = 6.dp, bottom = 14.dp)) {
            Metric(distanceString(s.distance, km), "distance")
            when (s.type) {
                ActivityType.HIKING -> {
                    Metric("${s.elevationGain.toInt()} m", "climb")
                    Metric(s.maxAltitude?.let { "${it.toInt()} m" } ?: "–", "altitude")
                }
                ActivityType.CYCLING -> {
                    Metric(speedString(s.speed, km), if (km) "km/h" else "mph")
                    Metric("${s.elevationGain.toInt()} m", "climb")
                }
                else -> {
                    Metric(paceString(s.speed?.takeIf { it > 0.3 }?.let { 1 / it }, km), if (km) "pace /km" else "pace /mi")
                    if (app.motion.access == Access.ALLOWED) Metric(grouped(s.steps), "steps") else Metric("${s.elevationGain.toInt()} m", "climb")
                }
            }
        }
        val guide = s.guide
        if (guide != null) GuideStrip(guide)
        else if (s.points.size > 5 && s.testSeconds == null) OutlineButton("Take me back the way I came", icon = Icons.Rounded.UTurnLeft) { routes.takeMeBack() }
        if (blankMap) Text("No internet, so the map can't load here. Your path is still recorded and guides you back.", Modifier.padding(top = 8.dp), color = Ink.text3, style = Type.labelMedium)
        Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            RoundIconButton(Icons.Rounded.DeleteOutline, "Discard", size = 52.dp, tint = Ink.text2) { discard = true }
            RoundIconButton(if (paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, if (paused) "Resume" else "Pause", size = 52.dp) { routes.togglePause() }
            GradientButton("Finish", Modifier.weight(1f), Icons.Rounded.Check) { routes.finish()?.let { app.store.logRoute(it) } }
        }
    }
    if (discard) ConfirmDialog("Discard this session?", confirm = "Discard", onDismiss = { discard = false }) { routes.discard() }
}

/** Time, distance and guidance under the small floating map. */
@Composable
private fun FloatingStrip(s: RouteTracker.Session?, modifier: Modifier) = Column(modifier.fillMaxWidth().background(Ink.card).padding(horizontal = 10.dp, vertical = 6.dp)) {
    if (s == null) {
        FitText("Session ended", Type.titleMedium)
        FitText("Tap to open FitTrack", Type.labelMedium, color = Ink.text2)
        return@Column
    }
    val km = app.store.useKg
    val now = rememberNow()
    val paused = s.pausedAt != null
    Row(Modifier, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        val seconds = s.testSeconds?.let { maxOf(0.0, it - s.movingSec(now)) } ?: s.movingSec(now)
        FitText(durationString(seconds), Type.titleMedium, Modifier.weight(1f), if (paused) Ink.gold else Ink.text)
        FitText(distanceString(s.distance, km), Type.titleMedium)
    }
    val guide = s.guide
    val p = guide?.progress
    when {
        // Directions stay while paused: that's when someone lost stops to look.
        guide != null && p != null -> Row(Modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            val heading = rememberHeading(app.routes.location)
            val tint = if (p.offPath) Ink.gold else Ink.aqua
            if (heading != null && !p.arrived) Icon(Icons.Rounded.Navigation, null, Modifier.size(16.dp).rotate((p.direction - heading).toFloat()), tint)
            FitText(LiveInfo.guideText(guide, km).orEmpty(), Type.labelMedium, color = tint)
        }
        paused -> FitText(if (s.autoPaused) "Auto-paused" else "Paused", Type.labelMedium, color = Ink.gold)
        !app.routes.hasFreshFix && s.points.isEmpty() -> FitText("Waiting for GPS…", Type.labelMedium, color = Ink.gold)
        else -> FitText(s.type.label, Type.labelMedium, color = Ink.text2)
    }
}

@Composable
private fun DeniedPanel() = PremiumCard(padding = 16.dp, radius = 26) {
    Text("Precise location is off for FitTrack", color = Ink.text, style = Type.titleMedium)
    Text("Allow precise location in Settings to track routes and find tracks near you. You can still search any area above.", Modifier.padding(top = 2.dp, bottom = 12.dp), color = Ink.text2, style = Type.bodySmall)
    OutlineButton("Open Settings", icon = Icons.Rounded.Settings) { app.openSettings() }
}

/** Which way to go, how far is left, and a warning when off the line. */
@Composable
private fun GuideStrip(guide: PathGuide) {
    val km = app.store.useKg
    val p = guide.progress
    val heading = rememberHeading(app.routes.location)
    val tint = if (p?.offPath == true) Ink.gold else Ink.aqua
    val goal = if (guide.back) "start" else "end"
    Row(
        Modifier.fillMaxWidth().background(tint.copy(alpha = 0.12f), round(18)).border(1.dp, tint.copy(alpha = 0.35f), round(18)).padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        if (p?.arrived == true) Icon(Icons.Rounded.Flag, null, Modifier.size(34.dp), Ink.green)
        // The arrow turns with the phone. Without a compass sensor, only the words are shown.
        else if (p != null && heading != null) Icon(Icons.Rounded.Navigation, null, Modifier.size(34.dp).rotate((p.direction - heading).toFloat()), tint)
        else Icon(Icons.Rounded.Route, null, Modifier.size(30.dp), tint)
        Column(Modifier.weight(1f)) {
            Text(when {
                p == null -> "Finding you on the route…"
                p.arrived -> "You're at the $goal"
                else -> "${distanceString(p.remaining, km)} to the $goal"
            }, color = Ink.text, style = Type.titleMedium)
            if (p != null && !p.arrived) Text(
                if (p.offPath) "${distanceString(p.offBy, km)} off the line. Head ${compassPoint(p.direction)} to rejoin it." else "Head ${compassPoint(p.direction)}",
                color = if (p.offPath) Ink.gold else Ink.text2, style = Type.bodySmall)
        }
        RoundIconButton(Icons.Rounded.Close, "Stop guiding", size = 40.dp, container = Color.Transparent, tint = Ink.text2) { app.routes.stopGuiding() }
    }
}

/** Which way the top of the phone points, in degrees from true north. Null without a compass sensor. */
@Composable
private fun rememberHeading(at: GeoPoint?): Double? {
    var magnetic by remember { mutableStateOf<Int?>(null) }
    DisposableEffect(Unit) {
        val sensors = app.getSystemService(SensorManager::class.java)
        val listener = object : SensorEventListener {
            private val matrix = FloatArray(9)
            private val angles = FloatArray(3)
            override fun onSensorChanged(e: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(matrix, e.values)
                SensorManager.getOrientation(matrix, angles)
                magnetic = Math.toDegrees(angles[0].toDouble()).roundToInt()
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)?.let { sensors.registerListener(listener, it, SensorManager.SENSOR_DELAY_UI) }
        onDispose { sensors.unregisterListener(listener) }
    }
    val declination = remember(at?.lat?.roundToInt(), at?.lon?.roundToInt()) {
        at?.let { GeomagneticField(it.lat.toFloat(), it.lon.toFloat(), 0f, System.currentTimeMillis()).declination } ?: 0f
    }
    return magnetic?.let { it.toDouble() + declination }
}
