package com.sabrothers.fittrack.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DirectionsBike
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sabrothers.fittrack.ActivityType
import com.sabrothers.fittrack.Movement
import com.sabrothers.fittrack.MuscleGroup
import com.sabrothers.fittrack.PlaceKind
import kotlinx.coroutines.delay

val ActivityType.icon: ImageVector get() = when (this) {
    ActivityType.RUNNING -> Icons.AutoMirrored.Rounded.DirectionsRun
    ActivityType.WALKING -> Icons.AutoMirrored.Rounded.DirectionsWalk
    ActivityType.HIKING -> Icons.Rounded.Hiking
    ActivityType.CYCLING -> Icons.AutoMirrored.Rounded.DirectionsBike
    ActivityType.SWIMMING -> Icons.Rounded.Pool
    ActivityType.STRENGTH -> Icons.Rounded.FitnessCenter
    ActivityType.HIIT -> Icons.Rounded.Bolt
    ActivityType.YOGA -> Icons.Rounded.SelfImprovement
    ActivityType.OTHER -> Icons.Rounded.SportsGymnastics
}

val MuscleGroup.icon: ImageVector get() = when (this) {
    MuscleGroup.CHEST, MuscleGroup.ARMS -> Icons.Rounded.FitnessCenter
    MuscleGroup.BACK -> Icons.Rounded.Rowing
    MuscleGroup.LEGS -> Icons.AutoMirrored.Rounded.DirectionsWalk
    MuscleGroup.SHOULDERS -> Icons.Rounded.AccessibilityNew
    MuscleGroup.CORE -> Icons.Rounded.SelfImprovement
    MuscleGroup.CARDIO -> Icons.AutoMirrored.Rounded.DirectionsRun
    MuscleGroup.OTHER -> Icons.Rounded.Star
}

val Movement.icon: ImageVector get() = activity?.icon ?: if (this == Movement.VEHICLE) Icons.Rounded.DirectionsCar else Icons.Rounded.Accessibility

val PlaceKind.icon: ImageVector get() = when (this) {
    PlaceKind.PARK -> Icons.Rounded.Park
    PlaceKind.PEAK, PlaceKind.NATIONAL_PARK -> Icons.Rounded.Landscape
    PlaceKind.TRAIL -> Icons.Rounded.Hiking
    PlaceKind.BEACH -> Icons.Rounded.BeachAccess
    PlaceKind.STADIUM -> Icons.Rounded.Stadium
    PlaceKind.TRACK -> Icons.AutoMirrored.Rounded.DirectionsRun
    PlaceKind.CYCLEWAY -> Icons.AutoMirrored.Rounded.DirectionsBike
    PlaceKind.PROMENADE -> Icons.AutoMirrored.Rounded.DirectionsWalk
}

val Pill = CircleShape
fun round(dp: Int) = RoundedCornerShape(dp.dp)

/** The current time, updated every second while shown. */
@Composable
fun rememberNow(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) { now = System.currentTimeMillis(); delay(1000 - now % 1000) }
    }
    return now
}

/** Tappable with a soft press-in scale and a light haptic tick. Put it before the background. */
@Composable
fun Modifier.pressable(
    shape: Shape = round(20), enabled: Boolean = true, role: Role = Role.Button,
    haptic: HapticFeedbackType = HapticFeedbackType.ContextClick, dimWhenDisabled: Boolean = true, onClick: () -> Unit,
): Modifier {
    val haptics = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.96f else 1f, label = "press")
    return this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            alpha = if (enabled || !dimWhenDisabled) 1f else 0.38f
        }
        .clip(shape)
        .clickable(interaction, ripple(), enabled, role = role) {
            haptics.performHapticFeedback(haptic)
            onClick()
        }
}

/** Dark card with a top-lit hairline edge and an optional soft colour glow from the top. */
@Composable
fun PremiumCard(
    modifier: Modifier = Modifier, glow: Color? = null, padding: Dp = 20.dp, radius: Int = 28,
    onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit,
) {
    val shape = round(radius)
    Column(
        modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.pressable(shape, onClick = onClick) else Modifier.clip(shape))
            .background(Ink.card)
            .drawBehind {
                if (glow != null) drawRect(Brush.radialGradient(listOf(glow.copy(alpha = 0.20f), Color.Transparent), Offset(size.width / 2, 0f), size.width * 0.85f))
            }
            .border(1.dp, Brush.verticalGradient(listOf(Ink.hairlineBright, Ink.hairline)), shape)
            .padding(padding),
        content = content,
    )
}

/** Text that shrinks to stay on one line. */
@Composable
fun FitText(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = Ink.text, align: TextAlign? = null) = Text(
    text, modifier, color = color, style = style, maxLines = 1, softWrap = false, textAlign = align, overflow = TextOverflow.Ellipsis,
    autoSize = TextAutoSize.StepBased(minFontSize = style.fontSize * 0.6f, maxFontSize = style.fontSize, stepSize = 1.sp),
)

@Composable
fun Overline(text: String, modifier: Modifier = Modifier, color: Color = Ink.text2) =
    Text(text.uppercase(), modifier, color = color, style = Type.overline, maxLines = 1, overflow = TextOverflow.Ellipsis)

@Composable
fun ScreenHeader(overline: String, title: String, modifier: Modifier = Modifier) = Column(modifier) {
    Overline(overline)
    Text(title, Modifier.padding(top = 4.dp), color = Ink.text, style = Type.headlineMedium)
}

@Composable
fun IconBadge(icon: ImageVector, tint: Color, size: Dp = 40.dp, modifier: Modifier = Modifier) =
    Box(modifier.size(size).background(tint.copy(alpha = 0.14f), CircleShape), Alignment.Center) {
        Icon(icon, null, Modifier.size(size * 0.5f), tint)
    }

/** Icon on a rounded gradient square. */
@Composable
fun GradientTile(icon: ImageVector, colors: List<Color>, size: Dp, modifier: Modifier = Modifier) =
    Box(modifier.size(size).background(Brush.linearGradient(colors), RoundedCornerShape(size * 0.26f)), Alignment.Center) {
        Icon(icon, null, Modifier.size(size * 0.45f), Color.White)
    }

@Composable
fun RoundIconButton(
    icon: ImageVector, label: String, modifier: Modifier = Modifier, size: Dp = 44.dp,
    container: Color = Ink.raised, tint: Color = Ink.text, enabled: Boolean = true, onClick: () -> Unit,
) = Box(
    modifier.size(size).pressable(CircleShape, enabled, onClick = onClick).background(container)
        .then(if (container == Color.Transparent) Modifier else Modifier.border(1.dp, Ink.hairline, CircleShape)),
    Alignment.Center,
) { Icon(icon, label, Modifier.size(size * 0.45f), tint) }

/** Primary call-to-action: full pill with the signature gradient. */
@Composable
fun GradientButton(
    title: String, modifier: Modifier = Modifier.fillMaxWidth(), icon: ImageVector? = null,
    colors: List<Color> = Brand.ember, enabled: Boolean = true, onClick: () -> Unit,
) = PillButton(title, modifier.height(56.dp), icon, enabled, Brush.horizontalGradient(colors), Color.White, null, onClick)

/** Secondary pill: dark fill with a hairline edge. */
@Composable
fun OutlineButton(title: String, modifier: Modifier = Modifier.fillMaxWidth(), icon: ImageVector? = null, enabled: Boolean = true, onClick: () -> Unit) =
    PillButton(title, modifier.height(52.dp), icon, enabled, SolidColor(Ink.raised), Ink.text, Ink.hairline, onClick)

@Composable
private fun PillButton(title: String, modifier: Modifier, icon: ImageVector?, enabled: Boolean, fill: Brush, tint: Color, edge: Color?, onClick: () -> Unit) = Row(
    modifier.pressable(Pill, enabled, haptic = HapticFeedbackType.Confirm, onClick = onClick).background(fill)
        .then(if (edge != null) Modifier.border(1.dp, edge, Pill) else Modifier).padding(horizontal = 16.dp),
    Arrangement.Center, Alignment.CenterVertically,
) {
    if (icon != null) {
        Icon(icon, null, Modifier.size(20.dp), tint)
        Spacer(Modifier.width(10.dp))
    }
    FitText(title, Type.labelLarge, color = tint)
}

/** Text-only button for destructive or minor actions. */
@Composable
fun PlainButton(title: String, modifier: Modifier = Modifier, color: Color = Ink.red, icon: ImageVector? = null, onClick: () -> Unit) = Row(
    modifier.heightIn(min = 44.dp).pressable(Pill, onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
    Arrangement.Center, Alignment.CenterVertically,
) {
    if (icon != null) { Icon(icon, null, Modifier.size(18.dp), color); Spacer(Modifier.width(8.dp)) }
    Text(title, color = color, style = Type.labelLarge)
}

/** Progress ring with a gradient stroke and a soft halo behind it. */
@Composable
fun GradientRing(progress: Float, colors: List<Color>, modifier: Modifier = Modifier, width: Dp = 14.dp) = Canvas(modifier) {
    val stroke = width.toPx()
    val box = Size(size.width - stroke, size.height - stroke)
    val at = Offset(stroke / 2, stroke / 2)
    drawArc(Color.White.copy(alpha = 0.06f), 0f, 360f, false, at, box, style = Stroke(stroke))
    val p = progress.coerceIn(0f, 1f)
    if (p > 0) rotate(-90f) {
        // The stretch after the arc blends back to the first colour so the round start cap matches.
        val brush = Brush.sweepGradient(0f to colors.first(), p * 0.94f to colors.last(), (p * 0.94f + 1) / 2 to colors.last(), 0.995f to colors.first(), 1f to colors.first(), center = center)
        drawArc(brush, 0f, 360 * p, false, at, box, alpha = 0.12f, style = Stroke(stroke * 1.9f, cap = StrokeCap.Round))
        drawArc(brush, 0f, 360 * p, false, at, box, style = Stroke(stroke, cap = StrokeCap.Round))
    }
}

@Composable
fun HairlineDivider(modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(1.dp).background(Ink.hairline))

/** Segmented pill control (dark track, lifted selection). */
@Composable
fun <T> PillPicker(options: List<T>, selection: T?, modifier: Modifier = Modifier, height: Dp = 38.dp, enabled: Boolean = true, label: (T) -> String, onSelect: (T) -> Unit) = Row(
    modifier.fillMaxWidth().clip(Pill).background(Ink.bg).border(1.dp, Ink.hairline, Pill).padding(4.dp),
) {
    options.forEach { o ->
        val on = o == selection
        val bg by animateColorAsState(if (on) Ink.high else Color.Transparent, label = "pill")
        Box(
            Modifier.weight(1f).height(height).semantics { selected = on }
                .pressable(Pill, enabled, Role.Tab, HapticFeedbackType.SegmentTick, dimWhenDisabled = false) { onSelect(o) }.background(bg).padding(horizontal = 4.dp),
            Alignment.Center,
        ) { FitText(label(o), Type.labelMedium, color = if (on) Ink.text else Ink.text2) }
    }
}

/** Row of quick-pick numbers (the selected one turns white). */
@Composable
fun ChipRow(values: List<Int>, selection: Int?, modifier: Modifier = Modifier, onPick: (Int) -> Unit) =
    Row(modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        values.forEach { v ->
            val on = v == selection
            Box(
                Modifier.weight(1f).height(42.dp).semantics { selected = on }.pressable(Pill, haptic = HapticFeedbackType.SegmentTick) { onPick(v) }
                    .background(if (on) Ink.text else Ink.raised).border(1.dp, Ink.hairline, Pill),
                Alignment.Center,
            ) { Text("$v", color = if (on) Ink.bg else Ink.text2, style = Type.labelLarge) }
        }
    }

/** Label, minus, value, plus. */
@Composable
fun StepperRow(label: String, value: String, enabled: Boolean = true, valueWidth: Dp = 92.dp, canMinus: Boolean = true, canPlus: Boolean = true, minus: () -> Unit, plus: () -> Unit) =
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = Ink.text, style = Type.titleMedium)
        RoundIconButton(Icons.Rounded.Remove, "Less: $label", size = 40.dp, enabled = enabled && canMinus, onClick = minus)
        FitText(value, Type.labelLarge, Modifier.width(valueWidth).padding(horizontal = 4.dp), align = TextAlign.Center)
        RoundIconButton(Icons.Rounded.Add, "More: $label", size = 40.dp, enabled = enabled && canPlus, onClick = plus)
    }

@Composable
fun SwitchRow(title: String, detail: String, checked: Boolean, accent: Color, modifier: Modifier = Modifier, enabled: Boolean = true, onChange: (Boolean) -> Unit) =
    Row(Modifier.clip(round(12)).toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange).then(modifier).fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Ink.text, style = Type.titleMedium)
            Text(detail, color = Ink.text2, style = Type.labelMedium)
        }
        Switch(checked, null, enabled = enabled,
            colors = SwitchDefaults.colors(checkedTrackColor = accent, checkedThumbColor = Color.White, uncheckedTrackColor = Ink.high, uncheckedBorderColor = Ink.high, uncheckedThumbColor = Ink.text2))
    }

/** Dark single-line text box. */
@Composable
fun InkField(
    value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, placeholder: String = "", error: Boolean = false,
    options: KeyboardOptions = KeyboardOptions.Default, actions: KeyboardActions = KeyboardActions.Default, style: TextStyle = Type.bodyLarge,
    radius: Int = 14, horizontal: Dp = 16.dp, leading: ImageVector? = null, trailing: (@Composable () -> Unit)? = null,
) = BasicTextField(
    value, onChange, modifier, singleLine = true, keyboardOptions = options, keyboardActions = actions,
    textStyle = style.copy(color = Ink.text), cursorBrush = SolidColor(Ink.ember),
    decorationBox = { inner ->
        Row(
            Modifier.fillMaxSize().clip(round(radius)).background(Ink.bg).border(1.dp, if (error) Ink.red.copy(alpha = 0.7f) else Ink.high, round(radius)).padding(horizontal = horizontal),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) { Icon(leading, null, Modifier.size(20.dp), Ink.text3); Spacer(Modifier.width(10.dp)) }
            Box(Modifier.weight(1f)) {
                if (value.isEmpty()) Text(placeholder, Modifier.fillMaxWidth(), color = Ink.text3, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
                inner()
            }
            trailing?.invoke()
        }
    },
)

/** Value over a small label, sharing the row equally. */
@Composable
fun RowScope.Metric(value: String, label: String, style: TextStyle = Type.headlineSmall) =
    Column(Modifier.weight(1f).padding(horizontal = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        FitText(value, style)
        FitText(label.uppercase(), Type.overline, color = Ink.text2)
    }

@Composable
fun StatTile(icon: ImageVector, tint: Color, value: Int, label: String, modifier: Modifier = Modifier) =
    PremiumCard(modifier, padding = 16.dp, radius = 24) {
        IconBadge(icon, tint, 34.dp)
        FitText(com.sabrothers.fittrack.grouped(value), Type.headlineSmall, Modifier.padding(top = 12.dp))
        FitText(label, Type.labelMedium, color = Ink.text2)
    }

/** Standard scrolling screen body. */
@Composable
fun ScreenColumn(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 28.dp),
    Arrangement.spacedBy(14.dp), content = content,
)

/** Page on top of a tab, with a back button. */
@Composable
fun PageScaffold(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) = PageFrame(title, onBack) {
    Column(
        Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 28.dp),
        Arrangement.spacedBy(12.dp), content = content,
    )
}

/** Like [PageScaffold], for pages with long lists: only the rows on screen are built. */
@Composable
fun LazyPageScaffold(title: String, onBack: () -> Unit, content: LazyListScope.() -> Unit) = PageFrame(title, onBack) {
    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 28.dp), content = content)
}

@Composable
private fun PageFrame(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(Ink.bg).statusBarsPadding()) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", container = Color.Transparent, onClick = onBack)
            Text(title, Modifier.padding(start = 8.dp), color = Ink.text, style = Type.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        content()
    }
}

/** Bottom sheet with a scrolling body. [content] gets a function that closes the sheet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InkSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) = ModalBottomSheet(
    onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    containerColor = Ink.card, contentColor = Ink.text,
) {
    Column(
        Modifier.verticalScroll(rememberScrollState()).imePadding().padding(start = 24.dp, end = 24.dp, bottom = 32.dp),
        Arrangement.spacedBy(18.dp), content = content,
    )
}

@Composable
fun ConfirmDialog(title: String, text: String? = null, confirm: String, destructive: Boolean = true, dismiss: String = "Cancel", onDismiss: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onDismiss, containerColor = Ink.raised, titleContentColor = Ink.text, textContentColor = Ink.text2,
    title = { Text(title, style = Type.titleLarge) },
    text = text?.let { { Text(it, style = Type.bodyMedium) } },
    confirmButton = { TextButton({ onDismiss(); onConfirm() }) { Text(confirm, color = if (destructive) Ink.red else Ink.ember) } },
    dismissButton = { TextButton(onDismiss) { Text(dismiss, color = Ink.text2) } },
)
