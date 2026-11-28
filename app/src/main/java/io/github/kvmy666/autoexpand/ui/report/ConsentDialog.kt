package io.github.kvmy666.autoexpand.ui.report

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.kvmy666.autoexpand.R
import io.github.kvmy666.autoexpand.report.ConsentGate
import io.github.kvmy666.autoexpand.ui.components.AppButton
import io.github.kvmy666.autoexpand.ui.components.AppButtonVariant
import io.github.kvmy666.autoexpand.ui.components.AppText
import io.github.kvmy666.autoexpand.ui.components.Hairline
import io.github.kvmy666.autoexpand.ui.theme.AppTheme
import kotlinx.coroutines.delay

/**
 * One-time opt-in dialog for automatic diagnostic reports.
 *
 * Per field-logging: Yes is the primary action, No is grey, and both stay locked for
 * [ConsentGate.COUNTDOWN_SECONDS] seconds with the countdown inside No. The dialog cannot be
 * dismissed without an answer; the choice is changeable later on the Report screen and in
 * Settings.
 */
@Composable
fun ConsentDialog(
    onAnswer: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val shape = RoundedCornerShape(14.dp)
    var elapsed by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (elapsed < ConsentGate.COUNTDOWN_SECONDS) {
            delay(1_000L)
            elapsed++
        }
    }
    val remaining = ConsentGate.remaining(elapsed)
    val enabled = ConsentGate.buttonsEnabled(elapsed)

    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
        ),
    ) {
        Column(
            modifier
                .fillMaxWidth()
                .clip(shape)
                .background(colors.elevated)
                .border(1.dp, colors.hairline, shape)
                .padding(20.dp)
                .testTag("consent_dialog"),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            AppText(
                stringResource(R.string.consent_title),
                style = AppTheme.type.headline,
                color = colors.ink,
            )
            AppText(
                stringResource(R.string.consent_body),
                style = AppTheme.type.body,
                color = colors.muted,
            )
            Hairline()
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppButton(
                    label = if (remaining > 0) {
                        stringResource(R.string.consent_no, remaining)
                    } else {
                        stringResource(R.string.consent_no_ready)
                    },
                    onClick = { onAnswer(false) },
                    enabled = enabled,
                    variant = AppButtonVariant.Ghost,
                    modifier = Modifier.testTag("consent_no"),
                )
                AppButton(
                    label = stringResource(R.string.consent_yes),
                    onClick = { onAnswer(true) },
                    enabled = enabled,
                    variant = AppButtonVariant.Primary,
                    modifier = Modifier.testTag("consent_yes"),
                )
            }
        }
    }
}
