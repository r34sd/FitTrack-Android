package com.sabrothers.fittrack.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.sabrothers.fittrack.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

@Composable
fun YouScreen() = ScreenColumn {
    val store = app.store
    ScreenHeader("Profile · stamina · progress", "You")
    AboutYouCard()
    StaminaCard()
    if (app.motion.access != Access.UNAVAILABLE) AutoTrackingCard()

    Overline("Progress", Modifier.padding(top = 6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StatTile(Icons.Rounded.SportsGymnastics, Ink.ember, store.workouts.size, "sessions", Modifier.weight(1f))
        StatTile(Icons.Rounded.Schedule, Ink.aqua, store.workouts.sumOf { it.activeMinutes }, "minutes", Modifier.weight(1f))
        StatTile(Icons.Rounded.LocalFireDepartment, Ink.gold, store.workouts.sumOf { store.calories(it) }, "kcal", Modifier.weight(1f))
    }
    val weeks = store.weeklyStats
    PremiumCard(glow = Ink.ember) {
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Overline("Workouts per week")
                Row {
                    Text("${weeks.last().count}", Modifier.alignByBaseline(), color = Ink.text, style = Type.headlineLarge)
                    Text(" of ${store.weeklyGoal}", Modifier.alignByBaseline(), color = Ink.text2, style = Type.titleMedium)
                }
            }
            Text("Last 8 weeks", color = Ink.text2, style = Type.labelMedium)
        }
        WeekChart(weeks.map { it.weekStart to it.count.toDouble() }, Brand.ember, Ink.ember, store.weeklyGoal)
    }
    PremiumCard {
        Overline("Weekly volume · ${store.unit}")
        WeekChart(weeks.map { it.weekStart to it.volume }, Brand.aqua, Ink.aqua, null)
    }
    GymProgressCard()
    PremiumCard {
        Overline("Personal records")
        if (store.personalRecords.isEmpty()) Text("Track a strength session and tick off sets with a weight to start setting records.", Modifier.padding(top = 12.dp), color = Ink.text2, style = Type.bodyMedium)
        store.personalRecords.forEachIndexed { i, pr ->
            if (i > 0) HairlineDivider()
            Row(Modifier.padding(vertical = 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                IconBadge(Icons.Rounded.MilitaryTech, Ink.gold, 38.dp)
                Column(Modifier.weight(1f)) {
                    Text(pr.name, color = Ink.text, style = Type.titleMedium)
                    Text(pr.date.toLocalDate().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)), color = Ink.text2, style = Type.bodySmall)
                }
                Text("${compact(pr.weight)} ${store.unit}", color = Ink.gold, style = Type.titleLarge)
            }
        }
    }
}

/** Rounds up to 1, 2 or 5 times a power of ten, so three grid lines land on tidy numbers. */
private fun niceStep(max: Double): Double {
    val raw = maxOf(max, 1.0) / 3
    val p = 10.0.pow(floor(log10(raw)))
    return maxOf(1.0, listOf(1.0, 2.0, 5.0, 10.0).first { it * p >= raw } * p)
}

@Composable
private fun WeekChart(data: List<Pair<LocalDate, Double>>, colors: List<Color>, accent: Color, goal: Int?) {
    val measurer = rememberTextMeasurer()
    val label = Type.labelMedium.copy(color = Ink.text3)
    val dates = DateTimeFormatter.ofPattern("d MMM")
    Canvas(Modifier.padding(top = 18.dp).fillMaxWidth().height(170.dp).semantics { contentDescription = data.joinToString { "${it.first.format(dates)}: ${compact(it.second)}" } }) {
        val max = maxOf(data.maxOf { it.second }, goal?.toDouble() ?: 0.0)
        val step = niceStep(max)
        val top = ceil(maxOf(max, 1.0) / step) * step
        val left = measurer.measure(compact(top), label).size.width + 8.dp.toPx()
        val bottom = size.height - 22.dp.toPx()
        val head = 8.dp.toPx()
        fun y(v: Double) = (bottom - (bottom - head) * (v / top)).toFloat()
        var v = 0.0
        while (v <= top + 0.001) {
            drawLine(Ink.hairline, Offset(left, y(v)), Offset(size.width, y(v)))
            val t = measurer.measure(compact(v), label)
            drawText(t, topLeft = Offset(left - 8.dp.toPx() - t.size.width, y(v) - t.size.height / 2))
            v += step
        }
        val slot = (size.width - left) / data.size
        val w = slot * 0.6f
        data.forEachIndexed { i, (week, value) ->
            val x = left + slot * i + (slot - w) / 2
            if (value > 0) drawRoundRect(if (goal == null || value >= goal) Brush.verticalGradient(colors, y(value), bottom) else SolidColor(accent.copy(alpha = 0.38f)),
                Offset(x, y(value)), Size(w, bottom - y(value)), CornerRadius(6.dp.toPx()))
            if (i % 2 == 1) {
                val t = measurer.measure(week.format(dates), label)
                drawText(t, topLeft = Offset((x + w / 2 - t.size.width / 2).coerceIn(0f, size.width - t.size.width), size.height - t.size.height))
            }
        }
        if (goal != null) drawLine(Color.White.copy(alpha = 0.35f), Offset(left, y(goal.toDouble())), Offset(size.width, y(goal.toDouble())), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 14f)))
    }
}

// ---- About you ----

@Composable
fun ProfilePrompt() {
    if (app.store.profile.isComplete) return
    var editing by remember { mutableStateOf(false) }
    PremiumCard(glow = Ink.gold, padding = 16.dp, onClick = { editing = true }) {
        Row(Modifier, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            IconBadge(Icons.Rounded.PersonAdd, Ink.gold, 44.dp)
            Column(Modifier.weight(1f)) {
                Text("Tell FitTrack about you", color = Ink.text, style = Type.titleMedium)
                Text("Get your calorie needs, water target, heart zones and stamina rating.", color = Ink.text2, style = Type.bodySmall)
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = Ink.text3)
        }
    }
    if (editing) ProfileSheet { editing = false }
}

private class BodyTile(val title: String, val value: String, val caption: String, val tint: Color)

@Composable
private fun AboutYouCard() {
    val store = app.store
    val p = store.profile
    val body = store.body
    var editing by remember { mutableStateOf(false) }
    var zones by remember { mutableStateOf(false) }
    PremiumCard(glow = Ink.ember) {
        Row(Modifier, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Box(Modifier.size(52.dp).background(Brush.linearGradient(Brand.ember), CircleShape), Alignment.Center) {
                val initials = p.name.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1) }.uppercase()
                if (initials.isEmpty()) Icon(Icons.Rounded.Person, null, tint = Color.White) else Text(initials, color = Color.White, style = Type.titleLarge)
            }
            Column(Modifier.weight(1f)) {
                Overline("About you", color = Ink.ember)
                FitText(p.name.ifBlank { "Your profile" }, Type.titleLarge)
                FitText(listOfNotNull(p.age?.let { "$it yrs" }, p.sex?.takeIf { it != Sex.OTHER }?.label, p.heightCm?.let { store.heightText(it) }, store.weightText(store.weightKg)).joinToString(" · "), Type.bodySmall, color = Ink.text2)
            }
            RoundIconButton(Icons.Rounded.Edit, "Edit profile") { editing = true }
        }
        if (!p.isComplete) {
            Text("Add your age, sex and height so FitTrack can work out your calories, water, heart-rate zones and stamina rating.", Modifier.padding(vertical = 14.dp), color = Ink.text2, style = Type.bodySmall)
            GradientButton("Complete your profile", icon = Icons.Rounded.PersonAdd) { editing = true }
        } else {
            val tiles = buildList {
                val b = body.bmi
                val cat = body.bmiCategory
                if (b != null && cat != null) add(BodyTile("BMI", fixed(b, 1), cat.first, cat.second.color))
                body.healthyWeightKg?.let { (lo, hi) ->
                    val f = if (store.useKg) 1.0 else WorkoutStore.LB_PER_KG
                    add(BodyTile("Healthy weight", "${(lo * f).toInt()}–${(hi * f).toInt()}", "${store.unit} for your height", Ink.green))
                }
                body.dailyCalories?.let { add(BodyTile("Daily calories", grouped(it), "to maintain weight", Ink.ember)) }
                body.bmr?.let { add(BodyTile("Resting burn", grouped(it.toInt()), "kcal/day at rest", Ink.gold)) }
                add(BodyTile("Water", "${fixed(body.waterLitres, 1)} L", "${body.waterGoal} glasses today", Ink.aqua))
                add(BodyTile("Protein", "${body.protein.first}–${body.protein.last} g", "per day", Ink.gold))
                body.maxHeartRate?.let { add(BodyTile("Max heart rate", "$it", "bpm (estimated)", Ink.ember)) }
                add(BodyTile("Sleep", body.sleep, "per night", Ink.violet))
            }
            Column(Modifier.padding(top = 16.dp), Arrangement.spacedBy(10.dp)) {
                tiles.chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { t ->
                            Column(Modifier.weight(1f).background(Ink.raised, round(16)).border(1.dp, Ink.hairline, round(16)).padding(12.dp)) {
                                FitText(t.title.uppercase(), Type.overline, color = t.tint)
                                FitText(t.value, Type.titleLarge)
                                FitText(t.caption, Type.labelMedium, color = Ink.text3)
                            }
                        }
                    }
                }
            }
            Row(Modifier.padding(top = 6.dp).fillMaxWidth().heightIn(min = 48.dp).pressable { zones = !zones }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Icon(Icons.Rounded.Favorite, null, Modifier.size(20.dp), Ink.ember)
                Text("Heart-rate zones", Modifier.weight(1f), color = Ink.text, style = Type.labelLarge)
                Icon(if (zones) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, if (zones) "Hide" else "Show", tint = Ink.text3)
            }
            if (zones) {
                body.heartZones.forEach { z ->
                    if (z.number > 1) HairlineDivider()
                    Row(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Box(Modifier.size(34.dp, 26.dp).background(z.tone.color, Pill), Alignment.Center) { Text("Z${z.number}", color = Ink.bg, style = Type.labelLarge) }
                        Column(Modifier.weight(1f)) {
                            Text(z.name, color = Ink.text, style = Type.titleMedium)
                            Text(z.purpose, color = Ink.text2, style = Type.labelMedium)
                        }
                        Text("${z.low}–${z.high}", color = Ink.text, style = Type.titleMedium)
                        Text("bpm", color = Ink.text3, style = Type.labelMedium)
                    }
                }
                if (p.restingHR == null) Text("Add your resting heart rate in your profile for more accurate zones.", color = Ink.text3, style = Type.labelMedium)
            }
        }
    }
    if (editing) ProfileSheet { editing = false }
}

@Composable
private fun ProfileSheet(onDismiss: () -> Unit) = InkSheet(onDismiss) {
    val store = app.store
    var p by remember { mutableStateOf(store.profile) }
    var age by remember { mutableIntStateOf(p.age ?: 30) }
    var height by remember { mutableDoubleStateOf(p.heightCm ?: 170.0) }
    var weight by remember { mutableDoubleStateOf(store.weightKg) }
    var knowsResting by remember { mutableStateOf(p.restingHR != null) }
    var resting by remember { mutableIntStateOf(p.restingHR ?: 65) }
    val dh = if (store.useKg) 1.0 else 2.54
    val dw = if (store.useKg) 0.5 else 1 / WorkoutStore.LB_PER_KG

    ScreenHeader("About you", "Your profile")
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Overline("Name (optional)")
        InkField(p.name, { p = p.copy(name = it) }, Modifier.fillMaxWidth().height(50.dp), placeholder = "Your name")
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Overline("Sex")
        PillPicker(Sex.entries, p.sex, label = { it.label }) { p = p.copy(sex = it) }
        Text("Used for calorie and fitness-rating formulas.", color = Ink.text3, style = Type.labelMedium)
    }
    PremiumCard(padding = 16.dp, radius = 20) {
        StepperRow("Age", "$age yrs", minus = { age = maxOf(10, age - 1) }, plus = { age = minOf(100, age + 1) })
        HairlineDivider()
        StepperRow("Height", store.heightText(height), minus = { height = maxOf(100.0, height - dh) }, plus = { height = minOf(230.0, height + dh) })
        HairlineDivider()
        StepperRow("Weight", store.weightText(weight), minus = { weight = maxOf(25.0, weight - dw) }, plus = { weight = minOf(300.0, weight + dw) })
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Overline("How active are you?")
        ActivityLevel.entries.forEach { level ->
            val on = p.activityLevel == level
            Row(
                Modifier.fillMaxWidth().pressable(round(16)) { p = p.copy(activityLevel = level) }.background(if (on) Ink.ember.copy(alpha = 0.1f) else Ink.raised)
                    .border(1.dp, if (on) Ink.ember.copy(alpha = 0.6f) else Ink.hairline, round(16)).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(level.label, color = Ink.text, style = Type.titleMedium)
                    Text(level.detail, color = Ink.text2, style = Type.labelMedium)
                }
                Icon(if (on) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, if (on) "Selected" else null, tint = if (on) Ink.ember else Ink.text3)
            }
        }
    }
    PremiumCard(padding = 16.dp, radius = 20) {
        SwitchRow("Resting heart rate", "Measure for 1 minute after waking up. Optional.", knowsResting, Ink.ember) { knowsResting = it }
        if (knowsResting) {
            HairlineDivider(Modifier.padding(vertical = 8.dp))
            StepperRow("Resting", "$resting bpm", minus = { resting = maxOf(35, resting - 1) }, plus = { resting = minOf(110, resting + 1) })
        }
    }
    GradientButton("Save profile", icon = Icons.Rounded.Check) {
        store.profile = p.copy(name = p.name.trim(), birthYear = LocalDate.now().year - age, sex = p.sex ?: Sex.OTHER, heightCm = height, restingHR = resting.takeIf { knowsResting })
        store.weightKg = weight
        onDismiss()
    }
    Text("Your profile stays on this phone. Numbers are estimates from standard formulas (Mifflin–St Jeor, Tanaka, Karvonen) and aren't medical advice.", color = Ink.text3, style = Type.labelMedium)
}

// ---- Stamina ----

@Composable
private fun StaminaCard() {
    val r = app.store.stamina
    var info by remember { mutableStateOf(false) }
    PremiumCard(glow = Ink.gold) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Overline("Stamina", Modifier.weight(1f), Ink.gold)
            Row(Modifier.background(Ink.raised, Pill).padding(horizontal = 10.dp, vertical = 5.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).background(r.readinessTone.color, CircleShape))
                Text(r.readiness, color = Ink.text2, style = Type.labelMedium)
            }
        }
        Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(18.dp), Alignment.CenterVertically) {
            Box(contentAlignment = Alignment.Center) {
                GradientRing(r.score / 100f, Brand.gold, Modifier.size(118.dp), 12.dp)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("${r.score}", color = Ink.text, style = Type.displaySmall)
                    Overline(r.level, color = Ink.gold)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val v = r.vo2max
                if (v != null) Column {
                    Row {
                        Text(fixed(v, 0), Modifier.alignByBaseline(), color = Ink.text, style = Type.headlineSmall)
                        Text(" VO₂max", Modifier.alignByBaseline(), color = Ink.text2, style = Type.labelMedium)
                    }
                    val date = r.vo2Date?.toLocalDate()?.format(DateTimeFormatter.ofPattern("d MMM")).orEmpty()
                    Text("${r.vo2Rating} · ${if (r.vo2FromTest) "12-min test" else "best run"}, $date", color = Ink.text3, style = Type.labelMedium)
                } else Text("Take the 12-min test or log a GPS run to estimate your VO₂max.", color = Ink.text2, style = Type.labelMedium)
                Text(r.readinessDetail, color = Ink.text2, style = Type.labelMedium)
            }
        }
        Row(Modifier.padding(top = 18.dp, bottom = 6.dp)) {
            Text("Active this week", Modifier.weight(1f), color = Ink.text, style = Type.labelLarge)
            Text("${r.weeklyMinutes} / 150 min", color = Ink.text2, style = Type.labelMedium)
        }
        Box(Modifier.fillMaxWidth().height(8.dp).clip(Pill).background(Ink.raised)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth((r.weeklyMinutes / 150f).coerceIn(0.03f, 1f)).background(Brush.horizontalGradient(Brand.gold), Pill))
        }
        Row(Modifier.padding(top = 16.dp)) {
            Metric("${r.longestRecent} min", "longest (30 d)", Type.titleMedium)
            Metric("${r.activeDays14}/14", "active days", Type.titleMedium)
            Metric(grouped(r.acuteLoad), "load (7 d)", Type.titleMedium)
        }
        val max = maxOf(r.weeklyLoads.max(), 1)
        Row(Modifier.padding(top = 14.dp).height(40.dp), Arrangement.spacedBy(6.dp), Alignment.Bottom) {
            r.weeklyLoads.forEachIndexed { i, l ->
                Box(Modifier.weight(1f).fillMaxHeight((l.toFloat() / max).coerceAtLeast(0.1f)).background(if (i == r.weeklyLoads.lastIndex) Brush.verticalGradient(Brand.gold) else SolidColor(Ink.gold.copy(alpha = 0.3f)), round(4)))
            }
        }
        Text("Training load per week (effort × minutes)", Modifier.padding(top = 4.dp, bottom = 16.dp), color = Ink.text3, style = Type.labelMedium)
        GradientButton("Take the 12-min stamina test", icon = Icons.Rounded.Timer, colors = listOf(Color(0xFFB98A42), Color(0xFF8F6426)), enabled = app.routes.session == null && app.motion.session == null) { info = true }
    }
    if (info) ConfirmDialog(
        "12-minute stamina test",
        "Warm up first. Then run (or run/walk) as far as you can in 12 minutes on flat ground outdoors. GPS measures your distance, and FitTrack stops automatically at 12:00 and estimates your VO₂max.",
        "Start the test", destructive = false, onDismiss = { info = false },
    ) {
        app.routes.start(ActivityType.RUNNING, testSeconds = 12 * 60)
        app.store.selectedTab = Tab.ROUTES
    }
}

// ---- Automatic tracking ----

@Composable
private fun AutoTrackingCard() = PremiumCard(glow = Ink.aqua) {
    val auto = app.auto
    val motion = app.motion
    val on = motion.access == Access.ALLOWED
    Row(Modifier, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        IconBadge(Icons.AutoMirrored.Rounded.DirectionsWalk, Ink.aqua, 44.dp)
        Column {
            Overline("Automatic tracking", color = Ink.aqua)
            Text("FitTrack notices when you move", color = Ink.text, style = Type.titleMedium)
        }
    }
    if (!on) {
        Text("Needs access to physical activity to recognise walking, running and cycling.", Modifier.padding(vertical = 12.dp), color = Ink.text2, style = Type.bodySmall)
        if (motion.access == Access.DENIED) OutlineButton("Open Settings", icon = Icons.Rounded.Settings) { app.openSettings() }
        else GradientButton("Allow motion access", icon = Icons.Rounded.Sensors, colors = Brand.aqua) { motion.enable() }
    }
    Column(Modifier.padding(top = 10.dp).alpha(if (on) 1f else 0.5f)) {
        SwitchRow("Log sessions automatically", "Walks, runs and rides your phone recognises, even while FitTrack is closed.", auto.importEnabled, Ink.aqua, Modifier.padding(vertical = 10.dp), on) { auto.importEnabled = it }
        HairlineDivider()
        SwitchRow("Start GPS when you start moving", "With FitTrack open, tracking starts after 90 s of walking, running or cycling.", auto.autoStart, Ink.aqua, Modifier.padding(vertical = 10.dp), on) { auto.autoStart = it }
        HairlineDivider()
        SwitchRow("Auto-pause when you stop", "Pauses GPS tracking while you stand still and resumes when you move.", auto.autoPause, Ink.aqua, Modifier.padding(vertical = 10.dp), on) { auto.autoPause = it }
    }
    if (on && auto.importEnabled) PlainButton(
        when (val n = auto.lastImportCount) { null -> "Check for sessions now"; 0 -> "Up to date · check again"; else -> "Added $n · check again" },
        color = Ink.aqua, icon = Icons.Rounded.Refresh,
    ) { auto.importHistory() }
}
