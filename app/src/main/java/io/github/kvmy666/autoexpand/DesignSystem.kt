package io.github.kvmy666.autoexpand

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.kvmy666.autoexpand.ui.components.AppButton
import io.github.kvmy666.autoexpand.ui.components.AppButtonVariant
import io.github.kvmy666.autoexpand.ui.components.AppSegmented
import io.github.kvmy666.autoexpand.ui.components.AppSlider
import io.github.kvmy666.autoexpand.ui.components.AppSwitch
import io.github.kvmy666.autoexpand.ui.components.AppText
import io.github.kvmy666.autoexpand.ui.components.Hairline
import io.github.kvmy666.autoexpand.ui.components.AnimatedIcon
import io.github.kvmy666.autoexpand.ui.theme.AppTheme
import io.github.kvmy666.autoexpand.ui.theme.areaAccent
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

// =============================================================================
// Compatibility layer.
//
// Wave 1 replaces the visual language but leaves every out-of-scope screen
// (SettingsScreens, SnapperSettingsCard, TestingScreen, ZonesScreen, …)
// compiling unchanged. These symbols keep their exact old signatures and route
// their bodies through the new monochrome components. Later waves rewrite the
// screens and can delete this file's callers.
// =============================================================================

object AppColors {
    val Background = Color(0xFF0C0D0B)
    val Surface = Color(0xFF141512)
    val Elevated = Color(0xFF1B1C18)
    val Accent = Color(0xFFE9E6DC)
    val AccentTint = Color(0x1FE9E6DC)
    val Positive = Color(0xFFE9E6DC)
    val Warning = Color(0xFFE9E6DC)
    val TextPrimary = Color(0xFFE9E6DC)
    val TextDim = Color(0xFF9C9B92)
    val Divider = Color(0xFF2A2C26)
}

object AppShapes {
    val Card = RoundedCornerShape(14.dp)
    val Chip = RoundedCornerShape(10.dp)
}

/**
 * Legacy card surface, flattened: no clip, no rounded border, no filled surface.
 * It renders as a plain block delimited by a single bottom hairline (thin rule),
 * preserving the old [onClick] behaviour for callers that used the card as a button.
 */
@Composable
fun VaultCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    borderColor: Color = AppTheme.colors.hairline,
    content: @Composable ColumnScope.() -> Unit,
) {
    val base = if (onClick != null) modifier.clickable(onClick = onClick) else modifier
    Column(base.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), content = content)
        Hairline(color = borderColor)
    }
}

@Composable
fun SettingsCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) = VaultCard(modifier = modifier, content = content)

@Composable
fun SectionLabel(
    text: String,
    color: Color = AppTheme.colors.muted,
    accent: Boolean = false,
    icon: String? = null,
) {
    val area = areaAccent()
    Row(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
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
            color = if (accent) AppTheme.colors.ink else color,
        )
    }
}

/**
 * Logarithmic −/value/+ stepper. The displayed step is −10..+10 (0 = default); the
 * stored value is the scale 2^(step/10), so +10 = 2×, −10 = ½×.
 */
@Composable
fun StepperRow(
    title: String,
    description: String,
    multiplier: Float,
    onMultiplierChange: (Float) -> Unit,
) {
    val safe = if (multiplier > 0f && multiplier.isFinite()) multiplier else 1.0f
    val step = (10.0 * (ln(safe.toDouble()) / ln(2.0))).roundToInt().coerceIn(-10, 10)
    fun applyStep(newStep: Int) {
        val s = newStep.coerceIn(-10, 10)
        onMultiplierChange(2.0.pow(s / 10.0).toFloat())
    }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        AppText(
            stringResource(R.string.stepper_value, title, "%.2f".format(multiplier)),
            style = AppTheme.type.body,
        )
        if (description.isNotBlank()) {
            AppText(description, style = AppTheme.type.bodySmall, color = AppTheme.colors.muted)
        }
        Row(
            Modifier.padding(top = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppButton(
                label = "−",
                onClick = { applyStep(step - 1) },
                enabled = step > -10,
                variant = AppButtonVariant.Outline,
            )
            AppText(
                text = if (step > 0) "+$step" else "$step",
                modifier = Modifier.width(48.dp),
                style = AppTheme.type.numeric,
                textAlign = TextAlign.Center,
            )
            AppButton(
                label = "+",
                onClick = { applyStep(step + 1) },
                enabled = step < 10,
                variant = AppButtonVariant.Outline,
            )
        }
    }
}

@Composable
fun LabeledSlider(
    label: String,
    description: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        AppText(label, style = AppTheme.type.body)
        AppText(description, style = AppTheme.type.bodySmall, color = AppTheme.colors.muted)
        Spacer(Modifier.width(4.dp))
        AppSlider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            onValueChangeFinished = onValueChangeFinished,
        )
    }
}

@Composable
internal fun ToggleRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            AppText(title, style = AppTheme.type.body)
            if (description.isNotBlank()) {
                AppText(description, style = AppTheme.type.bodySmall, color = AppTheme.colors.muted)
            }
        }
        Spacer(Modifier.width(16.dp))
        AppSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/**
 * Segmented choice row — a small fixed set of values (budget caps, limits).
 * The UI only offers values the policy supports, so nobody can type "999999".
 */
@Composable
internal fun ChoiceRow(
    title: String,
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    suffix: String = "",
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        AppText(title, style = AppTheme.type.body)
        Spacer(Modifier.width(8.dp))
        AppSegmented(
            options = options.map { it + suffix },
            selectedIndex = options.indexOf(selected).coerceAtLeast(0),
            onSelect = { index -> options.getOrNull(index)?.let(onSelect) },
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

/** A monochrome state pill; the old ON/OFF colour cue is replaced by ink vs muted text. */
@Composable
fun StatePill(active: Boolean) {
    val colors = AppTheme.colors
    AppText(
        text = stringResource(if (active) R.string.common_on else R.string.common_off),
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .border(1.dp, colors.hairline, RoundedCornerShape(999.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        style = AppTheme.type.label,
        color = if (active) colors.ink else colors.muted,
    )
}
