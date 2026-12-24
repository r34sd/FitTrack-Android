package com.sabrothers.fittrack.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.sabrothers.fittrack.*
import java.time.format.DateTimeFormatter
import kotlin.math.abs

private fun shortDate(ms: Long): String {
    val d = ms.toLocalDate()
    return d.format(DateTimeFormatter.ofPattern(if (d.year == app.store.today.year) "d MMM" else "d MMM yyyy"))
}

private fun GymMetric.text(v: Double) = "${compact(v)} ${if (this == GymMetric.REPS) (if (v == 1.0) "rep" else "reps") else app.store.unit}"

private fun setText(s: SetEntry) = if (s.weight > 0) "${compact(s.weight)} ${app.store.unit} × ${s.reps}" else "${s.reps} ${if (s.reps == 1) "rep" else "reps"}"

/** How one exercise has gone over its latest sessions. */
@Composable
fun GymProgressCard() = PremiumCard(glow = Ink.ember) {
    val store = app.store
    val all = remember(store.workouts) { gymProgress(store.workouts) }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    var wanted by rememberSaveable { mutableStateOf(GymMetric.EST_MAX) }
    var picking by remember { mutableStateOf(false) }
    var table by rememberSaveable { mutableStateOf(false) }
    Overline("Gym progress", color = Ink.ember)
    val ex = all.find { it.name == chosen } ?: all.firstOrNull()
    if (ex == null) {
        Text("Finish a strength session with sets ticked off, and each exercise gets a chart here.", Modifier.padding(top = 12.dp), color = Ink.text2, style = Type.bodyMedium)
        return@PremiumCard
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).pressable(round(12)) { picking = true }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Text(ex.name, Modifier.weight(1f), color = Ink.text, style = Type.titleLarge)
        Text("Change", color = Ink.text2, style = Type.labelLarge)
        Icon(Icons.Rounded.ExpandMore, null, tint = Ink.text2)
    }
    val metric = wanted.takeIf { it in ex.metrics } ?: ex.metrics.first()
    if (ex.metrics.size > 1) PillPicker(ex.metrics, metric, Modifier.padding(top = 4.dp), label = { it.label }) { wanted = it }

    val points = ex.points(metric)
    var selected by remember(ex, metric) { mutableStateOf<Int?>(null) }
    val shown = points[selected ?: points.lastIndex]
    val change = shown.value(metric) - points.first().value(metric)
    Text(metric.text(shown.value(metric)), Modifier.padding(top = 14.dp), color = Ink.text, style = Type.headlineLarge)
    Text(
        shortDate(shown.date) + when {
            shown === points.first() -> if (points.size > 1) "  ·  first of ${points.size} sessions shown" else ""
            abs(change) < 0.05 -> "  ·  same as ${shortDate(points.first().date)}"
            else -> "  ·  ${if (change > 0) "up" else "down"} ${metric.text(abs(change))} since ${shortDate(points.first().date)}"
        }, color = Ink.text2, style = Type.bodyMedium,
    )
    if (points.size > 1) LineChart(points.map { it.date to it.value(metric) }, metric, selected) { selected = it }
    else Text("Do this exercise once more to see a line.", Modifier.padding(top = 12.dp), color = Ink.text2, style = Type.bodySmall)
    Text(metric.detail, Modifier.padding(top = 12.dp), color = Ink.text3, style = Type.labelMedium)

    Row(Modifier.padding(top = 4.dp).fillMaxWidth().heightIn(min = 48.dp).pressable(round(12)) { table = !table }, verticalAlignment = Alignment.CenterVertically) {
        Text(if (table) "Hide sessions" else "Show sessions", Modifier.weight(1f), color = Ink.text, style = Type.labelLarge)
        Icon(if (table) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = Ink.text3)
    }
    if (table) points.asReversed().forEachIndexed { i, s ->
        if (i > 0) HairlineDivider()
        Row(Modifier.padding(vertical = 9.dp), Arrangement.spacedBy(12.dp)) {
            Text(shortDate(s.date), Modifier.weight(1f), color = Ink.text2, style = Type.bodyMedium)
            Text("best ${setText(s.best)}", color = Ink.text2, style = Type.bodyMedium)
            Text(metric.text(s.value(metric)), color = Ink.text, style = Type.bodyMedium)
        }
    }
    if (picking) InkSheet({ picking = false }) {
        ScreenHeader("Gym progress", "Choose an exercise")
        Column {
            all.forEach { e ->
                Row(Modifier.fillMaxWidth().clickable { chosen = e.name; picking = false }.heightIn(min = 56.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                    Icon(e.muscle.icon, null, Modifier.size(20.dp), Ink.ember)
                    Column(Modifier.weight(1f)) {
                        Text(e.name, color = Ink.text, style = Type.bodyLarge)
                        Text("${e.sessions.size} ${if (e.sessions.size == 1) "session" else "sessions"} · last ${shortDate(e.sessions.last().date)}", color = Ink.text2, style = Type.labelMedium)
                    }
                    if (e.name == ex.name) Icon(Icons.Rounded.Check, "Selected", tint = Ink.ember)
                }
            }
        }
    }
}

/** One line over time. Tap or drag sideways to read a session. */
@Composable
private fun LineChart(data: List<Pair<Long, Double>>, metric: GymMetric, selected: Int?, onSelect: (Int) -> Unit) {
    val measurer = rememberTextMeasurer()
    val label = Type.labelMedium.copy(color = Ink.text3)
    val scale = remember(data) { axisScale(data.map { it.second }, if (metric == GymMetric.REPS) 1.0 else 0.5) }
    val ticks = remember(scale) { generateSequence(scale.bottom) { it + scale.step }.takeWhile { it <= scale.top + scale.step / 100 }.toList() }
    val axis = remember(ticks) { ticks.maxOf { measurer.measure(compact(it), label).size.width } }
    val from = data.first().first
    val span = (data.last().first - from).coerceAtLeast(1)
    val edge = 8.dp
    fun Density.nearest(x: Float, axis: Int, width: Int): Int {
        val left = axis + 16.dp.toPx()
        val right = width - edge.toPx()
        return data.indices.minBy { abs(left + (right - left) * (data[it].first - from) / span - x) }
    }
    Canvas(
        Modifier.padding(top = 16.dp).fillMaxWidth().height(180.dp)
            .semantics { contentDescription = "${metric.label} chart. " + data.joinToString { "${shortDate(it.first)}: ${metric.text(it.second)}" } }
            .pointerInput(data) { detectTapGestures { onSelect(nearest(it.x, axis, size.width)) } }
            .pointerInput(data) { detectHorizontalDragGestures { change, _ -> change.consume(); onSelect(nearest(change.position.x, axis, size.width)) } },
    ) {
        val left = axis + 16.dp.toPx()
        val right = size.width - edge.toPx()
        val head = 8.dp.toPx()
        val bottom = size.height - 24.dp.toPx()
        fun at(i: Int) = Offset(
            left + (right - left) * (data[i].first - from) / span,
            (bottom - (bottom - head) * ((data[i].second - scale.bottom) / (scale.top - scale.bottom))).toFloat(),
        )
        ticks.forEach { v ->
            val y = (bottom - (bottom - head) * ((v - scale.bottom) / (scale.top - scale.bottom))).toFloat()
            drawLine(Ink.hairline, Offset(axis + 8.dp.toPx(), y), Offset(size.width, y), 1.dp.toPx())
            val t = measurer.measure(compact(v), label)
            drawText(t, topLeft = Offset(axis - t.size.width.toFloat(), y - t.size.height / 2))
        }
        val first = measurer.measure(shortDate(from), label)
        drawText(first, topLeft = Offset(left - edge.toPx(), size.height - first.size.height))
        if (shortDate(from) != shortDate(data.last().first)) {
            val last = measurer.measure(shortDate(data.last().first), label)
            drawText(last, topLeft = Offset(size.width - last.size.width, size.height - last.size.height))
        }
        selected?.let { drawLine(Ink.text3, Offset(at(it).x, head), Offset(at(it).x, bottom), 1.dp.toPx()) }
        val line = Path()
        data.indices.forEach { i -> at(i).let { if (i == 0) line.moveTo(it.x, it.y) else line.lineTo(it.x, it.y) } }
        drawPath(line, Ink.ember, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        // Only the session being read gets a marker; a dot on all of them would hide the line.
        val dot = at(selected ?: data.lastIndex)
        drawCircle(Ink.card, 7.dp.toPx(), dot)
        drawCircle(Ink.ember, 5.dp.toPx(), dot)
    }
}
