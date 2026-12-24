package com.sabrothers.fittrack.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sabrothers.fittrack.*
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun TodayScreen() {
    val store = app.store
    var settings by remember { mutableStateOf(false) }
    ScreenColumn {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ScreenHeader(
                store.today.format(DateTimeFormatter.ofPattern("EEEE, d MMM")),
                when (LocalTime.now().hour) { in 0..4 -> "Late night"; in 5..11 -> "Good morning"; in 12..16 -> "Good afternoon"; else -> "Good evening" },
                Modifier.weight(1f),
            )
            RoundIconButton(Icons.Rounded.Tune, "Settings") { settings = true }
        }

        store.active?.let { w -> SessionBanner(Icons.Rounded.FitnessCenter, Ink.aqua, "In progress", w.name, Tab.WORKOUTS) { (it - w.start) / 1000.0 } }
        app.motion.session?.let { s ->
            SessionBanner(s.type.icon, Ink.aqua, "Live tracking", "${s.type.label} · ${grouped(s.steps)} steps", Tab.WORKOUTS) { (it - s.start) / 1000.0 }
        }
        app.routes.session?.let { s ->
            SessionBanner(s.type.icon, Ink.ember, "GPS tracking", "${s.type.label} · ${distanceString(s.distance, store.useKg)}", Tab.ROUTES) { s.movingSec(it) }
        }
        ProfilePrompt()
        GoalCard(store.todayMinutes, store.dailyGoalMinutes)

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val sessions = store.todayWorkouts.size
            StatTile(Icons.Rounded.LocalFireDepartment, Ink.ember, store.todayCalories, "kcal", Modifier.weight(1f))
            StatTile(Icons.Rounded.FitnessCenter, Ink.aqua, sessions, if (sessions == 1) "session" else "sessions", Modifier.weight(1f))
            StatTile(Icons.Rounded.EmojiEvents, Ink.gold, store.dayStreak, "day streak", Modifier.weight(1f))
        }
        StepsCard()
        HydrationCard()
        WeekCard(store.dailyStats, store.dailyGoalMinutes)
    }
    if (settings) SettingsSheet { settings = false }
}

@Composable
private fun SessionBanner(icon: ImageVector, tint: Color, overline: String, title: String, tab: Int, seconds: (Long) -> Double) {
    val now = rememberNow()
    PremiumCard(glow = tint, padding = 16.dp, onClick = { app.store.selectedTab = tab }) {
        Row(Modifier, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            IconBadge(icon, tint, 44.dp)
            Column(Modifier.weight(1f)) {
                Overline(overline, color = tint)
                FitText(title, Type.titleMedium)
            }
            Text(durationString(seconds(now)), color = Ink.text, style = Type.titleLarge)
            Icon(Icons.Rounded.ChevronRight, null, tint = Ink.text3)
        }
    }
}

private fun encouragement(minutes: Int, goal: Int) = when {
    minutes == 0 -> "A short session is all it takes to begin."
    minutes < goal / 2 -> "Strong start. Keep the momentum."
    minutes < goal -> "Only ${goal - minutes} min left to close your ring."
    else -> "Ring closed. Outstanding work today."
}

/** Animates from zero the first time it is shown. */
@Composable
private fun growing(target: Float, ms: Int = 900): Float {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    return animateFloatAsState(if (shown) target else 0f, tween(ms), label = "grow").value
}

@Composable
private fun GoalCard(minutes: Int, goal: Int) = PremiumCard(glow = Ink.ember) {
    val reached = minutes >= goal
    Row {
        Overline("Daily goal", Modifier.weight(1f), Ink.ember)
        Text("${minutes * 100 / maxOf(goal, 1)}%", color = Ink.text2, style = Type.labelLarge)
    }
    Box(Modifier.fillMaxWidth().padding(vertical = 18.dp), Alignment.Center) {
        GradientRing(growing(minutes.toFloat() / maxOf(goal, 1)), Brand.ember, Modifier.size(212.dp), 16.dp)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (reached) Icon(Icons.Rounded.EmojiEvents, null, tint = Ink.gold)
            FitText("$minutes", Type.displayLarge, Modifier.widthIn(max = 160.dp))
            Overline("of $goal min")
        }
    }
    Text(encouragement(minutes, goal), Modifier.fillMaxWidth(), color = Ink.text2, style = Type.bodyLarge, textAlign = TextAlign.Center)
    if (!reached) GradientButton("Log workout", Modifier.fillMaxWidth().padding(top = 18.dp), Icons.Rounded.Add) { app.store.selectedTab = Tab.WORKOUTS }
}

/** One bar per day, narrow weekday letters below, today highlighted. */
@Composable
private fun DayBars(stats: List<DayStat>, goal: Int, colors: List<Color>, accent: Color, height: Dp, barWidth: Dp, showGoal: Boolean) {
    val max = maxOf(goal, stats.maxOfOrNull { it.value } ?: 0, 1).toFloat()
    val grow = growing(1f, 800)
    Canvas(Modifier.fillMaxWidth().height(height).semantics { contentDescription = stats.joinToString { "${it.day.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())} ${it.value}" } }) {
        if (showGoal) {
            val y = size.height * (1 - goal / max)
            drawLine(Color.White.copy(alpha = 0.16f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 14f)))
        }
        val slot = size.width / stats.size
        val w = barWidth.toPx()
        stats.forEachIndexed { i, s ->
            val h = size.height * (s.value / max * grow).coerceIn(0.05f, 1f)
            val top = size.height - h
            val brush = when {
                goal > 0 && s.value >= goal -> Brush.verticalGradient(colors, top, size.height)
                s.value > 0 -> SolidColor(accent.copy(alpha = 0.38f))
                else -> SolidColor(Ink.raised)
            }
            drawRoundRect(brush, Offset(slot * i + (slot - w) / 2, top), Size(w, h), CornerRadius(minOf(w * 0.3f, h / 2)))
        }
    }
    Row(Modifier.padding(top = 8.dp)) {
        stats.forEachIndexed { i, s ->
            val today = i == stats.lastIndex
            Text(s.day.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()), Modifier.weight(1f), color = if (today) accent else Ink.text3,
                style = Type.labelMedium, fontWeight = if (today) FontWeight.Bold else null, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun StepsCard() {
    val motion = app.motion
    val store = app.store
    when (motion.access) {
        Access.UNAVAILABLE -> return
        Access.NOT_ASKED, Access.DENIED -> {
            val denied = motion.access == Access.DENIED
            return PremiumCard(glow = if (denied) null else Ink.aqua) {
                Row(Modifier, Arrangement.spacedBy(14.dp)) {
                    IconBadge(Icons.AutoMirrored.Rounded.DirectionsWalk, if (denied) Ink.text2 else Ink.aqua, 44.dp)
                    Column {
                        Text(if (denied) "Sensor tracking is off" else "Sensor tracking", color = Ink.text, style = Type.titleMedium)
                        Text(if (denied) "Allow Physical activity for FitTrack in Settings to count your steps."
                             else "Count steps and distance with your phone's sensors, and track walks and runs live.", color = Ink.text2, style = Type.bodySmall)
                    }
                }
                Spacer(Modifier.height(16.dp))
                if (denied) OutlineButton("Open Settings", icon = Icons.Rounded.Settings) { app.openSettings() }
                else GradientButton("Allow sensor tracking", icon = Icons.Rounded.Sensors, colors = Brand.aqua) { motion.enable() }
            }
        }
        Access.ALLOWED -> {}
    }
    val goal = maxOf(store.stepGoal, 1)
    val steps = motion.stepsToday
    val progress = steps.toFloat() / goal
    PremiumCard(glow = Ink.aqua) {
        Row(Modifier.heightIn(min = 26.dp), verticalAlignment = Alignment.CenterVertically) {
            Overline("Steps", Modifier.weight(1f), Ink.aqua)
            motion.movement?.let { m ->
                Row(Modifier.background(Ink.raised, Pill).border(1.dp, Ink.hairline, Pill).padding(horizontal = 10.dp, vertical = 5.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
                    Icon(m.icon, null, Modifier.size(14.dp), Ink.text2)
                    Text(m.label, color = Ink.text2, style = Type.labelMedium)
                }
            }
        }
        Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(20.dp), Alignment.CenterVertically) {
            Box(contentAlignment = Alignment.Center) {
                GradientRing(growing(progress), Brand.aqua, Modifier.size(118.dp), 12.dp)
                Icon(if (progress >= 1) Icons.Rounded.EmojiEvents else Icons.AutoMirrored.Rounded.DirectionsWalk, null, Modifier.size(32.dp), if (progress >= 1) Ink.gold else Ink.aqua)
            }
            Column {
                FitText(grouped(steps), Type.headlineLarge)
                Overline("of ${grouped(goal)} steps")
                Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(16.dp)) {
                    SmallMetric(distanceString(motion.distanceToday, store.useKg), "distance")
                    if (motion.hasBarometer) SmallMetric("${motion.floorsToday}", "floors")
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        DayBars(motion.week, goal, Brand.aqua, Ink.aqua, 56.dp, 22.dp, showGoal = false)
    }
}

@Composable
private fun SmallMetric(value: String, label: String) = Column {
    Text(value, color = Ink.text, style = Type.titleMedium)
    Text(label, color = Ink.text3, style = Type.labelMedium)
}

@Composable
private fun WeekCard(stats: List<DayStat>, goal: Int) = PremiumCard {
    Row(verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            Overline("This week")
            Row {
                Text("${stats.sumOf { it.value }}", Modifier.alignByBaseline(), color = Ink.text, style = Type.headlineLarge)
                Text(" min", Modifier.alignByBaseline(), color = Ink.text2, style = Type.titleMedium)
            }
        }
        Text("${stats.count { it.value > 0 }} / 7 active days", color = Ink.text2, style = Type.labelMedium)
    }
    Spacer(Modifier.height(22.dp))
    DayBars(stats, goal, Brand.ember, Ink.ember, 120.dp, 26.dp, showGoal = true)
}

fun hourText(h: Int): String = LocalTime.of(h, 0).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
fun intervalText(m: Int) = if (m % 60 == 0) "${m / 60} h" else "${fixed(m / 60.0, 1)} h"

@Composable
private fun HydrationCard() {
    val store = app.store
    val reminders = app.reminders
    val glasses = store.waterGlasses
    val goal = store.body.waterGoal
    var sheet by remember { mutableStateOf(false) }
    PremiumCard {
        Row(Modifier, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            IconBadge(Icons.Rounded.WaterDrop, Ink.aqua)
            Column(Modifier.weight(1f)) {
                Text("Hydration", color = Ink.text, style = Type.titleMedium)
                FitText(if (glasses >= goal) "Target reached · $glasses glasses" else "$glasses of $goal glasses", Type.bodySmall, color = Ink.text2)
            }
            RoundIconButton(Icons.Rounded.Remove, "Remove a glass", size = 40.dp, enabled = glasses > 0) { store.changeWater(-1) }
            RoundIconButton(Icons.Rounded.Add, "Add a glass", size = 40.dp) { store.changeWater(1) }
        }
        Row(Modifier.padding(top = 18.dp), Arrangement.spacedBy(if (goal > 10) 4.dp else 6.dp)) {
            repeat(goal) { i ->
                val full = i < glasses
                // Tap to fill up to this glass; tap the last full one to empty it.
                Box(Modifier.weight(1f).height(34.dp).semantics { contentDescription = "Glass ${i + 1}, ${if (full) "full" else "empty"}" }
                    .pressable(round(8)) { store.changeWater((if (glasses == i + 1) i else i + 1) - glasses) }
                    .background(if (full) Brush.verticalGradient(Brand.aqua) else SolidColor(Ink.raised)))
            }
        }
        val tint = if (reminders.enabled) Ink.aqua else Ink.text3
        Row(
            Modifier.padding(top = 14.dp).fillMaxWidth().height(44.dp).pressable(Pill) { sheet = true }.background(Ink.raised).border(1.dp, Ink.hairline, Pill).padding(horizontal = 14.dp),
            Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
        ) {
            Icon(if (reminders.enabled) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsOff, null, Modifier.size(16.dp), tint)
            FitText(if (reminders.enabled) "Reminders every ${intervalText(reminders.intervalMinutes)} · ${hourText(reminders.startHour)}–${hourText(reminders.endHour)}"
                    else "Turn on reminders to drink water", Type.labelMedium, Modifier.weight(1f), if (reminders.enabled) Ink.text2 else Ink.text)
            Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp), Ink.text3)
        }
    }
    if (sheet) WaterSheet { sheet = false }
}

@Composable
private fun WaterSheet(onDismiss: () -> Unit) = InkSheet(onDismiss) {
    val r = app.reminders
    var refused by remember { mutableStateOf(false) }
    ScreenHeader("Hydration", "Water reminders")
    PremiumCard(glow = Ink.aqua, padding = 16.dp, radius = 20) {
        SwitchRow("Remind me to drink", if (r.enabled) "On · every ${intervalText(r.intervalMinutes)}" else "Off", r.enabled, Ink.aqua) { on ->
            if (on) r.turnOn { refused = true } else r.enabled = false
        }
    }
    if ((refused || r.enabled) && !r.allowed) {
        Text("Notifications are off for FitTrack. Turn them on in Settings to get reminders.", color = Ink.text2, style = Type.bodySmall)
        OutlineButton("Open Settings", icon = Icons.Rounded.Settings) { app.openSettings() }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Overline("Every")
        PillPicker(listOf(60, 90, 120, 180), r.intervalMinutes, label = ::intervalText) { r.intervalMinutes = it }
    }
    PremiumCard(padding = 16.dp, radius = 20) {
        StepperRow("From", hourText(r.startHour), canMinus = r.startHour > 5, canPlus = r.startHour < 12, minus = { r.startHour-- }, plus = { r.startHour++ })
        HairlineDivider()
        StepperRow("Until", hourText(r.endHour), canMinus = r.endHour > 17, canPlus = r.endHour < 23, minus = { r.endHour-- }, plus = { r.endHour++ })
    }
    Text("Reminders stop for the day once you reach your glasses goal. Tap \"Drank a glass\" on a reminder to log it without opening the app. Android may deliver a reminder a few minutes late to save battery.",
        color = Ink.text3, style = Type.labelMedium)
}

@Composable
private fun SettingsSheet(onDismiss: () -> Unit) = InkSheet(onDismiss) {
    val store = app.store
    fun shown(kg: Double, useKg: Boolean) = fixed(if (useKg) kg else kg * WorkoutStore.LB_PER_KG, 1)
    fun number(s: String) = s.replace(',', '.').toDoubleOrNull()

    var useKg by remember { mutableStateOf(store.useKg) }
    var weight by remember { mutableStateOf(shown(store.weightKg, store.useKg)) }
    var goal by remember { mutableStateOf("${store.dailyGoalMinutes}") }
    var weekly by remember { mutableIntStateOf(store.weeklyGoal) }
    var rest by remember { mutableIntStateOf(store.restSeconds) }
    var stepGoal by remember { mutableIntStateOf(store.stepGoal) }
    val kg = number(weight)?.let { if (useKg) it else it / WorkoutStore.LB_PER_KG }?.takeIf { it in 20.0..400.0 }
    val minutes = goal.toIntOrNull()?.takeIf { it in 1..600 }

    ScreenHeader("Preferences", "Settings")
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Overline("Units")
        PillPicker(listOf(true, false), useKg, label = { if (it) "Kilograms · km" else "Pounds · miles" }) { new ->
            if (new != useKg) number(weight)?.let { weight = fixed(if (new) it / WorkoutStore.LB_PER_KG else it * WorkoutStore.LB_PER_KG, 1) }
            useKg = new
        }
    }
    LabeledField("Body weight (${if (useKg) "kg" else "lb"})", weight, { weight = it }, if (kg == null) "Enter a valid weight" else "Used to estimate calories burned", kg == null, KeyboardType.Decimal)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Overline("Daily goal · minutes")
        ChipRow(listOf(15, 30, 45, 60), minutes) { goal = "$it" }
        LabeledField("Custom goal", goal, { goal = it }, if (minutes == null) "Enter 1–600 minutes" else null, minutes == null, KeyboardType.Number)
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Overline("Daily steps goal · thousands")
        ChipRow(listOf(6, 8, 10, 12, 15), stepGoal / 1000) { stepGoal = it * 1000 }
    }
    PremiumCard(padding = 16.dp, radius = 20) {
        StepperRow("Weekly goal", "$weekly workouts", minus = { weekly = maxOf(1, weekly - 1) }, plus = { weekly = minOf(14, weekly + 1) })
        HairlineDivider()
        StepperRow("Rest timer", "${rest}s", minus = { rest = maxOf(15, rest - 15) }, plus = { rest = minOf(300, rest + 15) })
    }
    GradientButton("Save changes", enabled = kg != null && minutes != null) {
        store.weightKg = kg!!
        store.dailyGoalMinutes = minutes!!
        store.weeklyGoal = weekly
        store.restSeconds = rest
        store.useKg = useKg
        store.stepGoal = stepGoal
        onDismiss()
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("FitTrack", color = Ink.text2, style = Type.labelLarge)
        Text("Developed by SA Brothers", color = Ink.text3, style = Type.labelMedium)
    }
}

@Composable
private fun LabeledField(title: String, value: String, onChange: (String) -> Unit, hint: String?, error: Boolean, keyboard: KeyboardType) =
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, color = if (error) Ink.red else Ink.text2, style = Type.labelMedium)
        InkField(value, onChange, Modifier.fillMaxWidth().height(52.dp).semantics { contentDescription = title }, error = error, options = KeyboardOptions(keyboardType = keyboard))
        if (hint != null) Text(hint, color = if (error) Ink.red else Ink.text3, style = Type.labelMedium)
    }
