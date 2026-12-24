package com.sabrothers.fittrack.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.sabrothers.fittrack.Tone

/** The same dark palette as the iPhone app (Theme.swift). */
object Ink {
    val bg = Color(0xFF0A0A0E)
    val card = Color(0xFF131318)
    val raised = Color(0xFF1C1C23)
    val high = Color(0xFF282831)
    val hairline = Color(0x14FFFFFF)
    val hairlineBright = Color(0x26FFFFFF)
    val text = Color(0xFFF4F4F6)
    val text2 = Color(0xFF9D9DA8)
    val text3 = Color(0xFF7C7C88)
    val ember = Color(0xFFFF6A45)
    val aqua = Color(0xFF5CD6E8)
    val gold = Color(0xFFE6C07E)
    val green = Color(0xFF30D158)
    val violet = Color(0xFF9B8CFF)
    val red = Color(0xFFFF453A)
}

object Brand {
    val ember = listOf(Color(0xFFFF8A4C), Color(0xFFFF3D71))
    val aqua = listOf(Color(0xFF7BE8F2), Color(0xFF3B8BFF))
    val gold = listOf(Color(0xFFF5DCA8), Color(0xFFD49B45))
}

val Tone.color get() = when (this) {
    Tone.NEUTRAL -> Ink.text2
    Tone.COOL -> Ink.aqua
    Tone.GOOD -> Ink.green
    Tone.WARN -> Ink.gold
    Tone.HIGH -> Ink.ember
}

private fun style(size: Int, weight: FontWeight, tracking: TextUnit = 0.sp, line: Int = (size * 1.3).toInt()) =
    // Tabular figures, so numbers don't jiggle as they change.
    TextStyle(fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = tracking, fontFeatureSettings = "tnum")

object Type {
    val displayLarge = style(76, FontWeight.Light, (-2).sp, 82)
    val displayMedium = style(60, FontWeight.Light, (-1.5).sp, 66)
    val displaySmall = style(42, FontWeight.Normal, (-1).sp, 48)
    val headlineLarge = style(34, FontWeight.SemiBold, (-0.6).sp, 40)
    val headlineMedium = style(30, FontWeight.SemiBold, (-0.5).sp, 36)
    val headlineSmall = style(24, FontWeight.SemiBold, (-0.3).sp, 30)
    val titleLarge = style(20, FontWeight.SemiBold)
    val titleMedium = style(16, FontWeight.SemiBold)
    val labelLarge = style(14, FontWeight.SemiBold)
    val labelMedium = style(12, FontWeight.Medium)
    val bodyLarge = style(16, FontWeight.Normal)
    val bodyMedium = style(14, FontWeight.Normal)
    val bodySmall = style(13, FontWeight.Normal)
    val overline = style(11, FontWeight.SemiBold, 1.6.sp)
}

@Composable
fun FitTrackTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(
        primary = Ink.ember, onPrimary = Color.White, secondary = Ink.aqua, tertiary = Ink.gold,
        background = Ink.bg, onBackground = Ink.text, surface = Ink.bg, onSurface = Ink.text,
        surfaceVariant = Ink.raised, onSurfaceVariant = Ink.text2,
        surfaceContainerLow = Ink.card, surfaceContainer = Ink.card, surfaceContainerHigh = Ink.raised, surfaceContainerHighest = Ink.high,
        secondaryContainer = Ink.high, outline = Ink.high, outlineVariant = Ink.raised, error = Ink.red,
    ),
    typography = Typography(bodyLarge = Type.bodyLarge, bodyMedium = Type.bodyMedium, labelLarge = Type.labelLarge),
    content = content,
)
