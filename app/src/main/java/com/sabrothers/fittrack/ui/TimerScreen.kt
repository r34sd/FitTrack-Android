package com.sabrothers.fittrack.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sabrothers.fittrack.*

private class Preset(val name: String, val work: Int, val rest: Int, val rounds: Int)

private val presets = listOf(Preset("Tabata", 20, 10, 8), Preset("Classic", 40, 20, 8), Preset("Endurance", 60, 30, 6))

@Composable
fun TimerScreen() = ScreenColumn {
    val t = app.timer
    val target = if (t.finished || !t.started) 1f else t.remaining.toFloat() / maxOf(1, t.phaseTotal)
    val progress by animateFloatAsState(target, tween(950, easing = LinearEasing), label = "timer")
    val (label, colors, tint) = when {
        t.finished -> Triple("Complete", Brand.gold, Ink.gold)
        !t.started -> Triple("Ready", Brand.ember, Ink.ember)
        t.isWork -> Triple("Work", Brand.ember, Ink.ember)
        else -> Triple("Rest", Brand.aqua, Ink.aqua)
    }

    ScreenHeader("Intervals", "Timer")
    PremiumCard(glow = tint) {
        Box(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 20.dp), Alignment.Center) {
            GradientRing(progress, colors, Modifier.size(248.dp))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Overline(label, color = tint)
                FitText(durationString(t.remaining.toDouble()), Type.displayLarge, Modifier.widthIn(max = 200.dp))
                Text(if (t.finished) "${t.rounds} rounds done" else "Round ${t.round} of ${t.rounds}", color = Ink.text2, style = Type.labelLarge)
            }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
            RoundIconButton(Icons.Rounded.Refresh, "Reset", size = 56.dp, enabled = t.started) { t.reset() }
            Box(Modifier.size(84.dp).pressable(CircleShape) { t.toggle() }.background(Brush.linearGradient(colors)), Alignment.Center) {
                Icon(if (t.running) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (t.running) "Pause" else if (t.started && !t.finished) "Resume" else "Start", Modifier.size(42.dp), Color.White)
            }
            RoundIconButton(Icons.Rounded.SkipNext, "Skip", size = 56.dp, enabled = t.started && !t.finished) { t.skip() }
        }
        Text("Total session  ${durationString(t.totalSec.toDouble())}", Modifier.fillMaxWidth().padding(top = 16.dp), color = Ink.text3, style = Type.labelMedium, textAlign = TextAlign.Center)
        if (t.finished && !t.logged) GradientButton("Save as HIIT · ${t.totalMinutes} min", Modifier.fillMaxWidth().padding(top = 16.dp), Icons.Rounded.Check) {
            app.store.logWorkout(ActivityType.HIIT, t.totalMinutes)
            t.logged = true
        }
    }

    SoundtrackCard(Playlists.cardio)

    PremiumCard {
        Overline("Presets")
        Row(Modifier.padding(top = 12.dp).alpha(if (t.started) 0.5f else 1f).fillMaxWidth().clip(Pill).background(Ink.bg).border(1.dp, Ink.hairline, Pill).padding(4.dp)) {
            presets.forEach { p ->
                val on = t.workSec == p.work && t.restSec == p.rest && t.rounds == p.rounds
                Column(
                    Modifier.weight(1f).semantics { selected = on }.pressable(Pill, enabled = !t.started, dimWhenDisabled = false) { t.configure(p.work, p.rest, p.rounds) }
                        .background(if (on) Ink.high else Color.Transparent).padding(vertical = 10.dp, horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    FitText(p.name, Type.labelLarge, color = if (on) Ink.text else Ink.text2)
                    FitText("${p.work}/${p.rest} × ${p.rounds}", Type.labelMedium, color = Ink.text3)
                }
            }
        }
        Overline(if (t.started) "Locked while running" else "Custom", Modifier.padding(top = 18.dp, bottom = 6.dp))
        StepperRow("Work", "${t.workSec}s", !t.started, minus = { t.configure(work = t.workSec - 5) }, plus = { t.configure(work = t.workSec + 5) })
        HairlineDivider()
        StepperRow("Rest", "${t.restSec}s", !t.started, minus = { t.configure(rest = t.restSec - 5) }, plus = { t.configure(rest = t.restSec + 5) })
        HairlineDivider()
        StepperRow("Rounds", "${t.rounds}", !t.started, minus = { t.configure(rounds = t.rounds - 1) }, plus = { t.configure(rounds = t.rounds + 1) })
    }
}
