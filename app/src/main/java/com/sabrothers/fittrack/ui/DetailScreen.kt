package com.sabrothers.fittrack.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.UTurnLeft
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sabrothers.fittrack.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
fun WorkoutDetail(w: Workout, onBack: () -> Unit) = PageScaffold(w.name, onBack) {
    val store = app.store
    val km = store.useKg
    PremiumCard(glow = Ink.ember) {
        Row(Modifier, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            IconBadge(w.kind.icon, Ink.ember, 52.dp)
            Column {
                Overline(w.kind.label, color = Ink.ember)
                Text(w.name, color = Ink.text, style = Type.titleLarge)
                Text(Instant.ofEpochMilli(w.start).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)), color = Ink.text2, style = Type.bodySmall)
            }
        }
        Row(Modifier.padding(top = 20.dp)) {
            Metric("${w.activeMinutes}", "min")
            Metric("${store.calories(w)}", "kcal")
            if (w.isStrengthSession) {
                Metric("${w.completedSets}", "sets")
                Metric(compact(w.volume), store.unit)
            }
        }
        if (w.steps != null || w.distanceMeters != null) Row(Modifier.padding(top = 16.dp)) {
            w.steps?.let { Metric(grouped(it), "steps") }
            w.distanceMeters?.let {
                Metric(distanceString(it, km), "distance")
                // Active minutes, so pauses don't count against the pace.
                Metric(paceString(w.activeMinutes * 60 / maxOf(it, 1.0), km), if (km) "pace /km" else "pace /mi")
            }
        }
    }
    w.staminaTestVO2?.let { v ->
        PremiumCard(glow = Ink.gold, padding = 18.dp, radius = 24) {
            Overline("Stamina test result", color = Ink.gold)
            Row {
                Text(fixed(v, 0), Modifier.alignByBaseline(), color = Ink.text, style = Type.displaySmall)
                Text("  VO₂max · ${Stats.vo2Rating(v, store.profile)}", Modifier.alignByBaseline(), color = Ink.gold, style = Type.titleMedium)
            }
            Text("Estimated from ${distanceString(w.distanceMeters ?: 0.0, km)} in 12 minutes (Cooper test). Retest every 4–8 weeks to see your stamina improve.", color = Ink.text2, style = Type.bodySmall)
        }
    }
    w.route?.let { route ->
        InkMap(Modifier.fillMaxWidth().height(220.dp).clip(round(22)).border(1.dp, Ink.hairlineBright, round(22)), track = route, fit = MapTarget.Fit(route), interactive = false, end = route.last())
        val gps = w.kind.takeIf { it.usesGPS } ?: ActivityType.WALKING
        fun follow(points: List<GeoPoint>, back: Boolean) {
            app.routes.start(gps, PathGuide.of(points, back))
            store.selectedTab = Tab.ROUTES
        }
        val free = app.routes.session == null && app.motion.session == null
        GradientButton("Guide me back to the start", icon = Icons.Rounded.UTurnLeft, colors = Brand.aqua, enabled = free) { follow(route.asReversed(), true) }
        OutlineButton("Follow this route again", icon = Icons.Rounded.Route, enabled = free) { follow(route, false) }
        Text("The line you ${if (gps == ActivityType.CYCLING) "rode" else "walked"} is saved on this phone, so both work without internet.",
            Modifier.fillMaxWidth(), color = Ink.text3, style = Type.labelMedium, textAlign = TextAlign.Center)
    }
    val alts = w.altitudes
    if (alts != null && alts.size > 2) ElevationCard(alts, w)
    else w.elevationGain?.let { Text("${it.toInt()} m climbed", color = Ink.text2, style = Type.labelMedium) }

    w.exercises.forEach { e ->
        PremiumCard(padding = 18.dp, radius = 24) {
            Row(Modifier.padding(bottom = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Icon(e.muscle.icon, null, Modifier.size(20.dp), Ink.ember)
                Text(e.name, color = Ink.text, style = Type.titleMedium)
            }
            e.sets.forEachIndexed { i, s ->
                if (i > 0) HairlineDivider()
                Row(Modifier.padding(vertical = 9.dp)) {
                    Text("Set ${i + 1}", Modifier.weight(1f), color = Ink.text2, style = Type.bodyMedium)
                    Text("${compact(s.weight)} ${store.unit} × ${s.reps}", color = Ink.text, style = Type.bodyMedium)
                }
            }
        }
    }
    if (w.isStrengthSession) {
        GradientButton("Repeat this workout", icon = Icons.Rounded.Refresh, enabled = store.active == null) { onBack(); store.repeatWorkout(w) }
        if (store.active != null) Text("Finish your current workout first.", Modifier.fillMaxWidth(), color = Ink.text3, style = Type.labelMedium, textAlign = TextAlign.Center)
    }
}

/** Elevation profile with climb stats and, for hikes, a difficulty rating. */
@Composable
private fun ElevationCard(alts: List<Double>, w: Workout) = PremiumCard(padding = 18.dp, radius = 24) {
    val lo = alts.min()
    val hi = alts.max()
    val gain = w.elevationGain ?: 0.0
    Row(verticalAlignment = Alignment.CenterVertically) {
        Overline("Elevation", Modifier.weight(1f), Ink.gold)
        val d = w.distanceMeters
        if (d != null && (w.kind == ActivityType.HIKING || gain > 100)) {
            // Distance in km plus 1 "km" per 100 m of climb (like Naismith's rule).
            val effort = d / 1000 + gain / 100
            val (label, color) = when {
                effort < 6 -> "Easy" to Ink.green
                effort < 12 -> "Moderate" to Ink.aqua
                effort < 18 -> "Hard" to Ink.gold
                else -> "Very hard" to Ink.ember
            }
            Text(label, Modifier.background(color.copy(alpha = 0.14f), Pill).padding(horizontal = 10.dp, vertical = 4.dp), color = color, style = Type.labelMedium)
        }
    }
    Canvas(Modifier.padding(top = 12.dp).fillMaxWidth().height(120.dp)) {
        val bottom = lo - 5
        val span = (hi + 5 - bottom)
        val line = Path()
        alts.forEachIndexed { i, a ->
            val x = size.width * i / (alts.size - 1)
            val y = (size.height * (1 - (a - bottom) / span)).toFloat()
            if (i == 0) line.moveTo(x, y) else line.lineTo(x, y)
        }
        val area = Path().apply { addPath(line); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
        drawPath(area, Brush.verticalGradient(listOf(Ink.gold.copy(alpha = 0.5f), Ink.gold.copy(alpha = 0.02f))))
        drawPath(line, Ink.gold, style = Stroke(2.dp.toPx(), join = StrokeJoin.Round))
    }
    Row(Modifier.padding(top = 12.dp)) {
        Metric("${gain.toInt()} m", "climb", Type.titleMedium)
        Metric("${hi.toInt()} m", "highest", Type.titleMedium)
        Metric("${(hi - lo).toInt()} m", "range", Type.titleMedium)
    }
}
