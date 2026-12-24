package com.sabrothers.fittrack.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sabrothers.fittrack.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
fun WorkoutsScreen() {
    val strength = app.store.active
    val live = app.motion.session
    when {
        strength != null -> ActiveWorkout(strength)
        live != null -> LiveSessionScreen(live)
        else -> LogWorkoutScreen()
    }
}

fun timeText(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))

// ---- Log workout ----

@Composable
private fun LogWorkoutScreen() {
    val store = app.store
    val type = store.lastActivity
    var minutes by rememberSaveable { mutableIntStateOf(30) }
    val groups = remember(store.workouts) { store.workouts.groupBy { it.day() }.toList() }

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(), rememberLazyListState(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { ScreenHeader("New session", "Log workout") }
        item { GymPlanCard() }
        item {
            PremiumCard {
                Overline("Activity")
                Spacer(Modifier.height(14.dp))
                ActivityGrid(type) { store.lastActivity = it }
            }
        }
        item {
            PremiumCard {
                Overline("Duration")
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("$minutes", Modifier.alignByBaseline(), color = Ink.text, style = Type.displayMedium)
                    Text(" min", Modifier.alignByBaseline().weight(1f), color = Ink.text2, style = Type.titleLarge)
                    Column(horizontalAlignment = Alignment.End) {
                        Overline("Est. burn")
                        Text("${store.estimateCalories(type, minutes)} kcal", color = Ink.gold, style = Type.titleLarge)
                    }
                }
                Slider(minutes.toFloat(), { minutes = it.toInt() }, Modifier.semantics { contentDescription = "Minutes" }, valueRange = 5f..120f, steps = 22, colors = SliderDefaults.colors(
                    thumbColor = Ink.ember, activeTrackColor = Ink.ember, inactiveTrackColor = Ink.high, activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent))
                ChipRow(listOf(10, 20, 30, 45, 60), minutes) { minutes = it }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                GradientButton("Log $minutes min · ${type.label}", icon = Icons.Rounded.Check) { store.logWorkout(type, minutes) }
                if (type.usesGPS) GradientButton("Track ${type.label.lowercase()} on the map (GPS)", icon = Icons.Rounded.Map, colors = Brand.aqua) {
                    app.routes.start(type)
                    store.selectedTab = Tab.ROUTES
                }
                if (type.usesStepSensors && app.motion.isAvailable && app.motion.access != Access.DENIED) {
                    OutlineButton(if (type.usesGPS) "Track indoors with motion sensors" else "Track ${type.label.lowercase()} live with sensors", icon = Icons.Rounded.Sensors) { app.motion.startSession(type) }
                }
                OutlineButton("Track a strength session (sets & reps)", icon = Icons.Rounded.FitnessCenter) { store.startWorkout() }
            }
        }
        item { SoundtrackCard(Playlists.forActivity(type), if (type == ActivityType.WALKING || type == ActivityType.OTHER || type == ActivityType.YOGA) Brand.aqua else Brand.ember) }
        item {
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("History", Modifier.weight(1f), color = Ink.text, style = Type.titleLarge)
                if (store.workouts.isNotEmpty()) Text("${store.workouts.size} total", color = Ink.text2, style = Type.labelMedium)
            }
        }
        if (groups.isEmpty()) item {
            PremiumCard {
                Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    IconBadge(Icons.Rounded.History, Ink.text2, 52.dp)
                    Text("No sessions yet", Modifier.padding(top = 14.dp), color = Ink.text, style = Type.titleMedium)
                    Text("Your logged workouts will appear here.", color = Ink.text2, style = Type.bodyMedium)
                }
            }
        }
        groups.forEach { (day, items) ->
            item(key = "$day") {
                Row(Modifier.padding(top = 6.dp)) {
                    Overline(friendlyDay(day), Modifier.weight(1f))
                    Overline("${items.sumOf { it.activeMinutes }} min", color = Ink.text3)
                }
            }
            items(items, key = { it.id }) { HistoryRow(it, Modifier.animateItem()) }
        }
    }
}

private fun friendlyDay(day: LocalDate) = when (day) {
    app.store.today -> "Today"
    app.store.today.minusDays(1) -> "Yesterday"
    else -> day.format(DateTimeFormatter.ofPattern(if (day.year == app.store.today.year) "EEEE, d MMM" else "d MMM yyyy"))
}

@Composable
private fun ActivityGrid(selection: ActivityType, onSelect: (ActivityType) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    ActivityType.entries.chunked(3).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { t ->
                val on = t == selection
                Column(
                    Modifier.weight(1f).height(82.dp).semantics { selected = on }.pressable(round(20)) { onSelect(t) }
                        .background(if (on) Ink.ember.copy(alpha = 0.12f) else Ink.raised)
                        .border(if (on) 1.5.dp else 1.dp, if (on) Brush.linearGradient(Brand.ember) else SolidColor(Ink.hairline), round(20)),
                    Arrangement.spacedBy(8.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
                ) {
                    Icon(t.icon, null, Modifier.size(28.dp), if (on) Ink.ember else Ink.text2)
                    FitText(t.label, Type.labelMedium, color = if (on) Ink.text else Ink.text2)
                }
            }
        }
    }
}

@Composable
private fun HistoryRow(w: Workout, modifier: Modifier) {
    val store = app.store
    val detail = buildList {
        add("${w.activeMinutes} min")
        add("${store.calories(w)} kcal")
        if (w.isStrengthSession) add("${w.completedSets} ${if (w.completedSets == 1) "set" else "sets"}")
        w.distanceMeters?.let { add(distanceString(it, store.useKg)) }
        w.steps?.let { add("${grouped(it)} steps") }
        add(timeText(w.start))
    }.joinToString("  ·  ")
    PremiumCard(modifier, padding = 0.dp, radius = 24, onClick = { app.pages[Tab.WORKOUTS].add(Page.Detail(w)) }) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBadge(w.kind.icon, Ink.ember, 44.dp)
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Row(Modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    Text(w.name, Modifier.weight(1f, fill = false), color = Ink.text, style = Type.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (w.autoDetected) Overline("Auto", Modifier.background(Ink.aqua.copy(alpha = 0.14f), Pill).padding(horizontal = 6.dp), Ink.aqua)
                }
                FitText(detail, Type.bodySmall, color = Ink.text2)
            }
            RoundIconButton(Icons.Rounded.DeleteOutline, "Delete ${w.name}", container = Color.Transparent, tint = Ink.text3) { store.deleteWorkout(w) }
        }
    }
}

// ---- Gym plans ----

@Composable
private fun GymPlanCard() {
    val store = app.store
    var open by rememberSaveable { mutableStateOf(false) }
    val next = store.gymProgramme.next(store.workouts)
    PremiumCard(glow = Ink.ember, padding = 16.dp, onClick = { open = true }) {
        Row(Modifier, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            GradientTile(Icons.Rounded.FitnessCenter, Brand.ember, 52.dp)
            Column(Modifier.weight(1f)) {
                Overline("Gym plan · next up", color = Ink.ember)
                Text(next.name, color = Ink.text, style = Type.titleLarge)
                Text("${next.items.size} exercises · about ${next.minutes} min", color = Ink.text2, style = Type.bodySmall)
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = Ink.text3)
        }
    }
    if (open) GymPlanSheet { open = false }
}

@Composable
private fun GymPlanSheet(onDismiss: () -> Unit) = InkSheet(onDismiss) {
    val store = app.store
    val programme = store.gymProgramme
    var plan by remember(programme) { mutableStateOf(programme.next(store.workouts)) }
    ScreenHeader("Gym plan", plan.name)
    PillPicker(GymProgramme.entries, programme, label = { it.label }) { store.gymProgramme = it }
    Text(programme.schedule, color = Ink.text2, style = Type.bodyMedium)
    PillPicker(programme.plans, plan, label = { it.short }) { plan = it }
    Text("${plan.focus} · ${plan.sets} sets · about ${plan.minutes} min", color = Ink.gold, style = Type.labelLarge)
    GradientButton("Start ${plan.name}", icon = Icons.Rounded.PlayArrow) { onDismiss(); store.startPlan(plan) }
    plan.items.forEach { item ->
        val t = exerciseNamed(item.exercise)
        Row(Modifier, Arrangement.spacedBy(14.dp)) {
            IconBadge((t?.muscle ?: MuscleGroup.OTHER).icon, Ink.ember, 40.dp)
            Column(Modifier.weight(1f)) {
                Text(item.exercise, color = Ink.text, style = Type.titleMedium)
                Text(listOfNotNull(item.target, t?.equipment?.label).joinToString("  ·  "), color = Ink.gold, style = Type.labelMedium)
                t?.tip?.let { Text(it, Modifier.padding(top = 2.dp), color = Ink.text2, style = Type.bodySmall) }
            }
        }
    }
    HairlineDivider()
    Column(Modifier, Arrangement.spacedBy(8.dp)) {
        Overline("How to do it")
        listOf(
            "Warm up for 5 minutes, then do a light set or two of the first exercise.",
            "Pick a weight that leaves you 1 to 3 good reps short of your limit. With two dumbbells, enter the weight of one.",
            "When every set reaches the top of its rep range, add the smallest weight step next time.",
            "Stop if something hurts. If you're new to lifting or have an injury, get a trainer or doctor to check first.",
        ).forEach { Text(it, color = Ink.text2, style = Type.bodyMedium) }
    }
}

// ---- Strength session ----

@Composable
private fun ActiveWorkout(w: Workout) {
    val store = app.store
    var picker by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) }
    val now = rememberNow()
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(20.dp, 16.dp, 20.dp, 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                PremiumCard(glow = Ink.ember) {
                    Overline("Strength session", color = Ink.ember)
                    Text(durationString((now - w.start) / 1000.0), color = Ink.text, style = Type.displaySmall)
                    Text("${w.completedSets} ${if (w.completedSets == 1) "set" else "sets"} · ${compact(w.volume)} ${store.unit} lifted", color = Ink.text2, style = Type.labelMedium)
                    InkField(w.name, { store.active = store.active?.copy(name = it) }, Modifier.padding(top = 14.dp).fillMaxWidth().height(46.dp).semantics { contentDescription = "Workout name" },
                        placeholder = "Workout name", style = Type.titleMedium)
                }
            }
            item {
                val (list, reason) = Playlists.recommended(w)
                PremiumCard(padding = 14.dp, radius = 24, onClick = { app.pages[Tab.WORKOUTS].add(Page.Mix(list)) }) {
                    Row(Modifier, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        IconBadge(Icons.Rounded.MusicNote, Ink.ember, 36.dp)
                        Column(Modifier.weight(1f)) {
                            Text(list.name, color = Ink.text, style = Type.titleMedium)
                            Text(reason, color = Ink.text2, style = Type.bodySmall)
                        }
                        Icon(Icons.Rounded.ChevronRight, null, tint = Ink.text3)
                    }
                }
            }
            items(w.exercises, key = { it.id }) { ExerciseCard(it, Modifier.animateItem()) }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    OutlineButton("Add exercise", icon = Icons.Rounded.Add) { picker = true }
                    GradientButton("Finish workout", icon = Icons.Rounded.Check) { if (w.completedSets > 0) store.finishWorkout() else discard = true }
                    PlainButton("Discard workout") { discard = true }
                    Text("Only sets you tick off are saved.", color = Ink.text3, style = Type.labelMedium)
                }
            }
        }
        RestBanner(now)
    }
    if (picker) ExercisePicker { picker = false }
    if (discard) ConfirmDialog("Discard this workout?", if (w.completedSets == 0) "No sets are ticked off, so there is nothing to save yet." else null, "Discard", dismiss = "Keep going", onDismiss = { discard = false }) { store.discardWorkout() }
}

@Composable
private fun ExerciseCard(e: WorkoutExercise, modifier: Modifier) = PremiumCard(modifier, padding = 16.dp, radius = 24) {
    val store = app.store
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(e.muscle.icon, null, Modifier.size(20.dp), Ink.ember)
        Text(e.name, Modifier.weight(1f).padding(start = 10.dp), color = Ink.text, style = Type.titleMedium)
        RoundIconButton(Icons.Rounded.DeleteOutline, "Remove ${e.name}", size = 40.dp, container = Color.Transparent, tint = Ink.text3) { store.removeExercise(e.id) }
    }
    val tip = exerciseNamed(e.name)?.tip
    if (e.target != null || tip != null) Column(Modifier.padding(start = 30.dp, bottom = 6.dp)) {
        e.target?.let { Text("Aim for $it", color = Ink.gold, style = Type.labelLarge) }
        tip?.let { Text(it, color = Ink.text2, style = Type.bodySmall) }
    }
    e.sets.forEachIndexed { i, set ->
        key(set.id) {
            SetRow(i + 1, set, { change -> store.updateSets(e.id) { list -> list.map { if (it.id == set.id) change(it) else it } } }) {
                store.updateSets(e.id) { list -> list.filter { it.id != set.id } }
            }
        }
    }
    PlainButton("Add set", color = Ink.ember, icon = Icons.Rounded.Add) {
        store.updateSets(e.id) { it + SetEntry(it.lastOrNull()?.reps ?: 10, it.lastOrNull()?.weight ?: 0.0) }
    }
}

@Composable
private fun SetRow(number: Int, set: SetEntry, change: ((SetEntry) -> SetEntry) -> Unit, remove: () -> Unit) {
    // Text is kept separately so half-typed numbers ("62.") aren't rewritten.
    var weight by remember { mutableStateOf(if (set.weight == 0.0) "" else compact(set.weight).replace(",", "")) }
    var reps by remember { mutableStateOf("${set.reps}") }
    Row(Modifier.padding(vertical = 5.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Text("$number", Modifier.width(18.dp), color = Ink.text3, style = Type.titleMedium)
        NumberField(weight, "Weight, set $number", KeyboardType.Decimal, Modifier.weight(1.2f)) { t ->
            weight = t.filter { it.isDigit() || it == '.' || it == ',' }.take(6)
            change { it.copy(weight = weight.replace(',', '.').toDoubleOrNull() ?: 0.0) }
        }
        Text(app.store.unit, color = Ink.text2, style = Type.labelMedium)
        NumberField(reps, "Reps, set $number", KeyboardType.Number, Modifier.weight(1f)) { t ->
            reps = t.filter(Char::isDigit).take(4)
            change { it.copy(reps = reps.toIntOrNull() ?: 0) }
        }
        Text("reps", color = Ink.text2, style = Type.labelMedium)
        RoundIconButton(Icons.Rounded.Close, "Remove set $number", size = 36.dp, container = Color.Transparent, tint = Ink.text3, onClick = remove)
        RoundIconButton(if (set.done) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, if (set.done) "Set $number done" else "Tick off set $number",
            size = 48.dp, container = Color.Transparent, tint = if (set.done) Ink.ember else Ink.text3) {
            change { it.copy(done = !it.done) }
            if (!set.done) app.store.startRest()
        }
    }
}

@Composable
private fun NumberField(value: String, label: String, keyboard: KeyboardType, modifier: Modifier, onChange: (String) -> Unit) =
    InkField(value, onChange, modifier.height(42.dp).semantics { contentDescription = label }, placeholder = "0", options = KeyboardOptions(keyboardType = keyboard),
        style = Type.titleMedium.copy(textAlign = TextAlign.Center), radius = 10, horizontal = 6.dp)

@Composable
private fun RestBanner(now: Long) {
    val store = app.store
    val end = store.restEndsAt ?: return
    val left = maxOf(0, ((end - now + 999) / 1000).toInt())
    LaunchedEffect(end) {
        val wait = end - System.currentTimeMillis()
        if (wait > 0) { kotlinx.coroutines.delay(wait); app.buzz() }
    }
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().background(Brush.horizontalGradient(if (left > 0) listOf(Color(0xFF2F8FA8), Color(0xFF2A62C4)) else listOf(Color(0xFFA9813C), Color(0xFF8A6124))), round(22)).padding(horizontal = 18.dp, vertical = 12.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Icon(if (left > 0) Icons.Rounded.Timer else Icons.Rounded.NotificationsActive, null, tint = Color.White)
        Column(Modifier.weight(1f)) {
            Overline(if (left > 0) "Rest" else "Rest over", color = Color.White)
            Text(if (left > 0) durationString(left.toDouble()) else "Next set!", color = Color.White, style = Type.titleLarge)
        }
        if (left > 0) BannerPill("+15s") { store.restEndsAt = end + 15_000 }
        BannerPill(if (left > 0) "Skip" else "OK") { store.restEndsAt = null }
    }
}

@Composable
private fun BannerPill(title: String, onClick: () -> Unit) = Box(Modifier.heightIn(min = 40.dp).pressable(Pill, onClick = onClick).background(Color.White.copy(alpha = 0.22f)).padding(horizontal = 16.dp, vertical = 10.dp), Alignment.Center) {
    Text(title, color = Color.White, style = Type.labelLarge)
}

@Composable
private fun ExercisePicker(onDismiss: () -> Unit) = InkSheet(onDismiss) {
    var search by remember { mutableStateOf("") }
    val q = search.trim()
    val pick = { t: ExerciseTemplate -> app.store.addExercise(t); onDismiss() }
    ScreenHeader("Strength session", "Add exercise")
    InkField(search, { search = it }, Modifier.fillMaxWidth().height(50.dp), placeholder = "Search by name or equipment", leading = Icons.Rounded.Search)
    if (q.isNotEmpty() && exerciseLibrary.none { it.name.equals(q, ignoreCase = true) }) {
        PlainButton("Add \"$q\"", color = Ink.ember, icon = Icons.Rounded.AddCircle) { pick(ExerciseTemplate(q, MuscleGroup.OTHER)) }
    }
    exerciseLibrary.filter { it.name.contains(q, ignoreCase = true) || it.equipment.label.contains(q, ignoreCase = true) }.groupBy { it.muscle }.forEach { (muscle, items) ->
        Column {
            Overline(muscle.label, Modifier.padding(bottom = 4.dp))
            items.forEach { t ->
                Row(Modifier.fillMaxWidth().clickable { pick(t) }.heightIn(min = 48.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                    Icon(muscle.icon, null, Modifier.size(20.dp), Ink.ember)
                    Text(t.name, Modifier.weight(1f), color = Ink.text, style = Type.bodyLarge)
                    if (t.equipment != Equipment.OTHER) Text(t.equipment.label, color = Ink.text3, style = Type.labelMedium)
                }
            }
        }
    }
}

// ---- Sensor session ----

@Composable
private fun LiveSessionScreen(s: MotionTracker.LiveSession) {
    var discard by remember { mutableStateOf(false) }
    val now = rememberNow()
    val km = app.store.useKg
    ScreenColumn {
        ScreenHeader("Live · sensors", s.type.label)
        PremiumCard(glow = Ink.aqua) {
            Row {
                Overline("Tracking", Modifier.weight(1f), Ink.aqua)
                app.motion.movement?.let { Text(it.label, color = Ink.text2, style = Type.labelMedium) }
            }
            FitText(durationString((now - s.start) / 1000.0), Type.displayLarge, Modifier.fillMaxWidth().padding(vertical = 10.dp), align = TextAlign.Center)
            Row {
                Metric(grouped(s.steps), "steps")
                Metric(distanceString(s.distance, km), "distance")
            }
            HairlineDivider(Modifier.padding(vertical = 14.dp))
            Row {
                Metric(paceString(s.pace, km), if (km) "pace /km" else "pace /mi")
                Metric(s.cadence?.let { "${(it * 60).toInt()}" } ?: "–", "steps /min")
            }
        }
        GradientButton("Finish & save", icon = Icons.Rounded.Check, colors = Brand.aqua) { app.motion.finishSession()?.let { app.store.logTracked(it) } }
        PlainButton("Discard session", Modifier.align(Alignment.CenterHorizontally)) { discard = true }
        Text("Steps come from your phone's step counter, and distance is worked out from your height, so keep the phone in your pocket or hand. It keeps counting with the screen off.",
            Modifier.fillMaxWidth(), color = Ink.text3, style = Type.labelMedium, textAlign = TextAlign.Center)
        SoundtrackCard(Playlists.forActivity(s.type), Brand.aqua)
    }
    if (discard) ConfirmDialog("Discard this session?", confirm = "Discard", onDismiss = { discard = false }) { app.motion.finishSession() }
}
