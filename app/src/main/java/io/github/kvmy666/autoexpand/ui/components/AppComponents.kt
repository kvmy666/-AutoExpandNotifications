@file:OptIn(ExperimentalTextApi::class)

package io.github.kvmy666.autoexpand.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.alexzhirkevich.cupertino.CupertinoCheckBox
import io.github.alexzhirkevich.cupertino.CupertinoCheckboxDefaults
import io.github.alexzhirkevich.cupertino.CupertinoSegmentedControl
import io.github.alexzhirkevich.cupertino.CupertinoSegmentedControlDefaults
import io.github.alexzhirkevich.cupertino.CupertinoSegmentedControlTab
import io.github.alexzhirkevich.cupertino.CupertinoSwitch
import io.github.alexzhirkevich.cupertino.CupertinoSwitchDefaults
import io.github.alexzhirkevich.cupertino.ExperimentalCupertinoApi
import io.github.kvmy666.autoexpand.R
import io.github.kvmy666.autoexpand.ui.theme.AppTheme
import io.github.kvmy666.autoexpand.ui.theme.areaAccent
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

// =============================================================================
// Text & icons
// =============================================================================

@Composable
fun AppText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = AppTheme.type.body,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null,
    textAlign: TextAlign? = null,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
) {
    val resolved = if (color == Color.Unspecified) AppTheme.colors.ink else color
    val layoutDirection = LocalLayoutDirection.current
    val resolvedAlign = textAlign ?: when (layoutDirection) {
        LayoutDirection.Rtl -> TextAlign.Right
        else -> TextAlign.Left
    }
    BasicText(
        text = text,
        modifier = modifier,
        style = style.copy(
            color = resolved,
            fontWeight = fontWeight ?: style.fontWeight,
            textAlign = resolvedAlign,
            textDirection = TextDirection.Content,
        ),
        overflow = overflow,
        maxLines = maxLines,
    )
}

@Composable
fun AppIcon(
    imageVector: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = AppTheme.colors.ink,
) {
    Image(
        painter = rememberVectorPainter(imageVector),
        contentDescription = contentDescription,
        modifier = modifier,
        colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(tint),
    )
}

// =============================================================================
// Layout primitives
// =============================================================================

@Composable
fun Hairline(
    color: Color = AppTheme.colors.hairline,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(color),
    )
}

@Composable
fun SectionLabel(
    text: String,
    modifier: Modifier = Modifier,
    icon: String? = null,
) {
    val area = areaAccent()
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(
                Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(area.copy(alpha = if (AppTheme.colors.isDark) 0.18f else 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                AnimatedIcon(
                    asset = icon,
                    modifier = Modifier.size(16.dp),
                    tint = area,
                )
            }
        } else {
            // The area colour is the one signal a scanning user can follow.
            Box(
                Modifier
                    .size(width = 14.dp, height = 2.dp)
                    .background(area),
            )
        }
        Spacer(Modifier.width(8.dp))
        AppText(
            text = text.uppercase(),
            style = AppTheme.type.label,
            color = AppTheme.colors.muted,
        )
    }
}

/** A flat block delimited by a single hairline below; no card, no background fill. */
@Composable
fun AppPanel(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth(), content = content)
        Hairline()
    }
}

@Composable
fun AppRow(
    title: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val clickable = if (onClick != null) {
        Modifier.clickable(onClick = onClick)
    } else {
        Modifier
    }
    Row(
        modifier
            .fillMaxWidth()
            .then(clickable)
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f)) {
            AppText(title, style = AppTheme.type.body, color = AppTheme.colors.ink)
            if (!description.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                AppText(
                    description,
                    style = AppTheme.type.bodySmall,
                    color = AppTheme.colors.muted,
                )
            }
        }
        trailing?.invoke()
    }
}

/**
 * A two-line rule chevron drawn with [Canvas]; it points to the end of the line and
 * therefore flips automatically under an RTL layout direction.
 */
@Composable
fun Chevron(
    modifier: Modifier = Modifier,
    color: Color = AppTheme.colors.faint,
    size: Dp = 12.dp,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = 1.25.dp.toPx()
        val left = w * 0.25f
        val right = w * 0.75f
        val tipX = if (rtl) left else right
        val backX = if (rtl) right else left
        drawLine(
            color = color,
            start = Offset(backX, h * 0.15f),
            end = Offset(tipX, h * 0.5f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = color,
            start = Offset(tipX, h * 0.5f),
            end = Offset(backX, h * 0.85f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
fun AppTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (onBack != null) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    Chevron(
                        modifier = Modifier.graphicsLayer { rotationZ = 180f },
                        color = AppTheme.colors.ink,
                        size = 16.dp,
                    )
                }
            }
            AppText(title, style = AppTheme.type.headline, color = AppTheme.colors.ink)
        }
        Hairline()
    }
}

@Composable
fun AppScreen(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Column(
        modifier
            .fillMaxSize()
            .background(AppTheme.colors.bg)
            .statusBarsPadding(),
    ) {
        AppTopBar(title = title, onBack = onBack)
        Box(Modifier.fillMaxWidth().weight(1f)) {
            content()
        }
    }
}

// =============================================================================
// Actions
// =============================================================================

enum class AppButtonVariant { Primary, Outline, Ghost }

@Composable
fun AppButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    variant: AppButtonVariant = AppButtonVariant.Primary,
) {
    val colors = AppTheme.colors
    val shape = RoundedCornerShape(12.dp)
    val background = when (variant) {
        AppButtonVariant.Primary -> if (enabled) colors.ink else colors.hairline
        AppButtonVariant.Outline, AppButtonVariant.Ghost -> Color.Transparent
    }
    val content = when (variant) {
        AppButtonVariant.Primary -> if (enabled) colors.bg else colors.faint
        AppButtonVariant.Outline -> if (enabled) colors.ink else colors.faint
        AppButtonVariant.Ghost -> if (enabled) colors.muted else colors.faint
    }
    Box(
        modifier
            .clip(shape)
            .background(background)
            .then(
                if (variant == AppButtonVariant.Outline) {
                    Modifier.border(1.dp, colors.hairlineStrong, shape)
                } else {
                    Modifier
                },
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        AppText(
            label,
            style = AppTheme.type.body,
            fontWeight = FontWeight.Medium,
            color = content,
            textAlign = TextAlign.Center,
        )
    }
}

// =============================================================================
// Inputs
// =============================================================================

@Composable
fun AppTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    supporting: String? = null,
    singleLine: Boolean = true,
    maxLines: Int = if (singleLine) 1 else 6,
    keyboardType: androidx.compose.ui.text.input.KeyboardType =
        androidx.compose.ui.text.input.KeyboardType.Text,
) {
    val colors = AppTheme.colors
    Column(modifier.fillMaxWidth()) {
        if (!label.isNullOrBlank()) {
            AppText(label, style = AppTheme.type.label, color = colors.muted)
            Spacer(Modifier.height(4.dp))
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            textStyle = AppTheme.type.body.copy(color = colors.ink),
            cursorBrush = SolidColor(colors.ink),
            singleLine = singleLine,
            maxLines = maxLines,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            decorationBox = { inner ->
                Column(Modifier.fillMaxWidth()) {
                    Box(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                        inner()
                    }
                    Hairline(color = colors.hairlineStrong)
                }
            },
        )
        if (!supporting.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            AppText(supporting, style = AppTheme.type.bodySmall, color = colors.faint)
        }
    }
}

@Composable
fun AppSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: () -> Unit = {},
) {
    val colors = AppTheme.colors
    val start = valueRange.start
    val end = valueRange.endInclusive
    val span = (end - start).takeIf { it > 0f } ?: 1f
    val fraction = ((value - start) / span).coerceIn(0f, 1f)
    var widthPx by remember { mutableIntStateOf(1) }

    fun snap(raw: Float): Float {
        val clamped = raw.coerceIn(start, end)
        if (steps <= 0) return clamped
        val interval = (end - start) / (steps + 1)
        if (interval <= 0f) return clamped
        val index = ((clamped - start) / interval).roundToInt()
        return (start + index * interval).coerceIn(start, end)
    }

    Box(
        modifier
            .fillMaxWidth()
            .height(40.dp)
            .onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
            .pointerInput(start, end, steps) {
                detectTapGestures { offset ->
                    onValueChange(snap(start + (offset.x / widthPx) * (end - start)))
                    onValueChangeFinished()
                }
            }
            .pointerInput(start, end, steps) {
                detectDragGestures(
                    onDragEnd = onValueChangeFinished,
                    onDragCancel = onValueChangeFinished,
                ) { change, _ ->
                    onValueChange(snap(start + (change.position.x / widthPx) * (end - start)))
                    change.consume()
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val cy = size.height / 2f
            val thumbRadius = 7.dp.toPx()
            drawLine(
                color = colors.hairline,
                start = Offset(0f, cy),
                end = Offset(size.width, cy),
                strokeWidth = 1.dp.toPx(),
            )
            drawLine(
                color = colors.ink,
                start = Offset(0f, cy),
                end = Offset(size.width * fraction, cy),
                strokeWidth = 1.dp.toPx(),
            )
            val thumbX = if (size.width <= thumbRadius * 2f) {
                size.width / 2f
            } else {
                (size.width * fraction).coerceIn(thumbRadius, size.width - thumbRadius)
            }
            drawCircle(color = colors.ink, radius = thumbRadius, center = Offset(thumbX, cy))
        }
    }
}

@OptIn(ExperimentalCupertinoApi::class)
@Composable
fun AppSegmented(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (options.isEmpty()) return
    val colors = AppTheme.colors
    val controlColors = CupertinoSegmentedControlDefaults.colors(
        containerColor = colors.hairline.copy(alpha = 0.28f),
        contentColor = colors.ink,
        indicatorColor = colors.ink,
        separatorColor = colors.hairline,
    )
    CupertinoSegmentedControl(
        selectedTabIndex = selectedIndex.coerceIn(0, options.lastIndex),
        modifier = modifier.fillMaxWidth().height(34.dp),
        colors = controlColors,
        shape = RoundedCornerShape(10.dp),
        paddingValues = androidx.compose.foundation.layout.PaddingValues(0.dp),
        tabs = {
            options.forEachIndexed { index, label ->
                val selected = index == selectedIndex
                CupertinoSegmentedControlTab(
                    onClick = { onSelect(index) },
                    isSelected = selected,
                ) {
                    AppText(
                        label,
                        style = AppTheme.type.bodySmall,
                        fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                        color = if (selected) colors.bg else colors.muted,
                    )
                }
            }
        },
    )
}

@Composable
fun AppSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    CupertinoSwitch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        colors = CupertinoSwitchDefaults.colors(
            thumbColor = colors.bg,
            disabledThumbColor = colors.muted,
            checkedTrackColor = areaAccent(),
            checkedIconColor = colors.bg,
            uncheckedTrackColor = colors.controlTrackOff,
            uncheckedIconColor = colors.bg,
            disabledCheckedTrackColor = colors.faint,
            disabledUncheckedTrackColor = colors.hairline,
        ),
    )
}

@Composable
fun AppCheck(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    CupertinoCheckBox(

        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        colors = CupertinoCheckboxDefaults.colors(
            checkedCheckmarkColor = colors.bg,
            uncheckedCheckmarkColor = Color.Transparent,
            checkedBoxColor = colors.ink,
            uncheckedBoxColor = Color.Transparent,
            uncheckedBorderColor = colors.hairlineStrong,
        ),
    )
}

// =============================================================================
// Dialogs & transient feedback
// =============================================================================

@Composable
fun AppDialog(
    title: String,
    onDismiss: () -> Unit,
    confirmLabel: String? = null,
    onConfirm: (() -> Unit)? = null,
    dismissLabel: String? = null,
    modifier: Modifier = Modifier,
    body: String? = null,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val colors = AppTheme.colors
    val shape = RoundedCornerShape(14.dp)
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier
                .fillMaxWidth()
                .clip(shape)
                .background(colors.elevated)
                .border(1.dp, colors.hairline, shape)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            AppText(title, style = AppTheme.type.headline, color = colors.ink)
            if (!body.isNullOrBlank()) {
                AppText(body, style = AppTheme.type.body, color = colors.muted)
            }
            content?.invoke(this)
            Spacer(Modifier.height(2.dp))
            Hairline()
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppButton(
                    dismissLabel ?: stringResource(R.string.common_close),
                    onClick = onDismiss,
                    variant = AppButtonVariant.Ghost,
                )
                if (onConfirm != null) {
                    AppButton(
                        confirmLabel ?: stringResource(R.string.common_ok),
                        onClick = onConfirm,
                        variant = AppButtonVariant.Primary,
                    )
                }
            }
        }
    }
}

@Composable
fun AppChoiceSheet(
    title: String,
    options: List<String>,
    selected: String?,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = AppTheme.colors
    val sheetShape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
            )
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .clip(sheetShape)
                    .background(colors.elevated)
                    .border(1.dp, colors.hairline, sheetShape)
                    .padding(bottom = 10.dp),
            ) {
                AppText(
                    title.uppercase(),
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
                    style = AppTheme.type.label,
                    color = colors.muted,
                )
                options.forEachIndexed { index, option ->
                    if (index > 0) Hairline(color = colors.hairline)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(option) }
                            .padding(horizontal = 20.dp, vertical = 15.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppText(
                            option,
                            modifier = Modifier.weight(1f),
                            style = AppTheme.type.body,
                            color = if (option == selected) colors.ink else colors.muted,
                        )
                        if (option == selected) Checkmark(color = colors.ink)
                    }
                }
            }
        }
    }
}

@Composable
private fun Checkmark(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(14.dp)) {
        val w = size.width
        val h = size.height
        val stroke = 1.5.dp.toPx()
        drawLine(color, Offset(w * 0.12f, h * 0.55f), Offset(w * 0.42f, h * 0.82f), stroke, StrokeCap.Round)
        drawLine(color, Offset(w * 0.42f, h * 0.82f), Offset(w * 0.9f, h * 0.2f), stroke, StrokeCap.Round)
    }
}

@Stable
class AppSnackbarState {
    var message by mutableStateOf<String?>(null)
        private set
    internal var generation by mutableIntStateOf(0)
        private set

    fun show(msg: String) {
        message = msg
        generation++
    }

    fun dismiss() {
        message = null
    }
}

@Composable
fun AppSnackbarHost(
    state: AppSnackbarState,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(state.generation) {
        if (state.message != null) {
            delay(2_500L)
            state.dismiss()
        }
    }
    val message = state.message ?: return
    val colors = AppTheme.colors
    Box(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(colors.elevated)
            .border(1.dp, colors.hairline, RoundedCornerShape(10.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        AppText(message, style = AppTheme.type.bodySmall, color = colors.ink)
    }
}

@Composable
fun AppProgress(fraction: Float, modifier: Modifier = Modifier) {
    val colors = AppTheme.colors
    val clamped = fraction.coerceIn(0f, 1f)
    Box(
        modifier
            .fillMaxWidth()
            .height(2.dp)
            .background(colors.hairline),
    ) {
        if (clamped > 0f) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(clamped)
                    .background(colors.ink),
            )
        }
    }
}

// Convenience spacer used by row layouts that do not want the default width.
@Composable
internal fun HSpacer(width: Dp) = Spacer(Modifier.width(width))
