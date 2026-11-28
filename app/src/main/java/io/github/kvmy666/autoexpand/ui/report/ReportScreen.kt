package io.github.kvmy666.autoexpand.ui.report

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.kvmy666.autoexpand.ui.components.AppButton
import io.github.kvmy666.autoexpand.ui.components.AppButtonVariant
import io.github.kvmy666.autoexpand.ui.components.AppPanel
import io.github.kvmy666.autoexpand.ui.components.AppProgress
import io.github.kvmy666.autoexpand.ui.components.AppRow
import io.github.kvmy666.autoexpand.ui.components.AppScreen
import io.github.kvmy666.autoexpand.ui.components.AppSwitch
import io.github.kvmy666.autoexpand.ui.components.AppText
import io.github.kvmy666.autoexpand.ui.components.Hairline
import io.github.kvmy666.autoexpand.ui.components.SectionLabel
import io.github.kvmy666.autoexpand.ui.theme.AppTheme
import kotlin.math.roundToInt

/**
 * Report shell: mirrors the Duo layout (title, intro, consent, last report, test list,
 * progress, summary, send, ticket) in the monochrome visual language.
 *
 * All state and actions come from the R5 `ReportController` through [toScreenState].
 */
@Composable
fun ReportScreen(
    state: ReportUiState,
    onConsentChange: (Boolean) -> Unit,
    onRunSelfTest: () -> Unit,
    onSend: () -> Unit,
    onCopyTicket: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    AppScreen(
        title = "Report",
        onBack = onBack,
        modifier = modifier.testTag("report_screen"),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            AppText("Report a problem", style = AppTheme.type.title, color = colors.ink)
            Spacer(Modifier.height(10.dp))
            AppText(
                "Run the checks on this device, review what will be shared, then send. " +
                    "Nothing is uploaded automatically.",
                style = AppTheme.type.body,
                color = colors.muted,
            )

            Spacer(Modifier.height(26.dp))
            SectionLabel("CONSENT")
            AppPanel {
                AppRow(
                    title = "Share diagnostics",
                    description = "Attach module state and recent logs to the report.",
                    trailing = {
                        AppSwitch(
                            checked = state.consent,
                            onCheckedChange = onConsentChange,
                        )
                    },
                )
            }

            Spacer(Modifier.height(16.dp))
            AppText(
                lastReportLine(state.lastReportAt),
                style = AppTheme.type.bodySmall,
                color = colors.muted,
            )

            Spacer(Modifier.height(26.dp))
            SectionLabel("CHECKS")
            AppPanel {
                state.tests.forEachIndexed { index, test ->
                    if (index > 0) Hairline()
                    CheckRow(test)
                }
            }

            Spacer(Modifier.height(22.dp))
            AppProgress(state.progress)
            Spacer(Modifier.height(8.dp))
            AppText(
                "${(state.progress.coerceIn(0f, 1f) * 100f).roundToInt()}% complete",
                style = AppTheme.type.label,
                color = colors.muted,
            )

            Spacer(Modifier.height(16.dp))
            AppText(
                state.resultSummary,
                style = AppTheme.type.body,
                color = colors.ink,
            )

            Spacer(Modifier.height(26.dp))
            AppButton(
                label = if (state.selfTestRunning) "Running checks…" else "Run self-test",
                onClick = onRunSelfTest,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("report_run"),
                enabled = !state.selfTestRunning && !state.sending,
                variant = AppButtonVariant.Outline,
            )
            Spacer(Modifier.height(10.dp))
            AppButton(
                label = if (state.sending) "Sending…" else "Send report",
                onClick = onSend,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("report_send"),
                enabled = state.sendEnabled && !state.sending && !state.selfTestRunning,
            )

            state.sendError?.let { reason ->
                Spacer(Modifier.height(14.dp))
                AppText(
                    "FAILED — $reason",
                    style = AppTheme.type.label,
                    color = colors.ink,
                    modifier = Modifier.testTag("report_send_error"),
                )
            }

            val ticket = state.ticketId
            if (ticket != null) {
                Spacer(Modifier.height(26.dp))
                AppPanel {
                    Column(Modifier.padding(vertical = 14.dp)) {
                        AppText("TICKET", style = AppTheme.type.label, color = colors.muted)
                        Spacer(Modifier.height(6.dp))
                        AppText(ticket, style = AppTheme.type.numeric, color = colors.ink)
                    }
                }
                Spacer(Modifier.height(12.dp))
                AppButton(
                    label = "Copy ticket",
                    onClick = onCopyTicket,
                    modifier = Modifier.fillMaxWidth(),
                    variant = AppButtonVariant.Outline,
                )
            }

            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun CheckRow(test: ReportTest) {
    val colors = AppTheme.colors
    val statusColor = when (test.status) {
    ReportTestStatus.Failed, ReportTestStatus.Running, ReportTestStatus.Passed -> colors.ink
    ReportTestStatus.Pending, ReportTestStatus.Skipped -> colors.faint
    }
    AppRow(
        title = test.name,
        description = test.detail,
        trailing = {
            AppText(test.status.label(), style = AppTheme.type.label, color = statusColor)
        },
    )
}

private fun ReportTestStatus.label(): String = when (this) {
    ReportTestStatus.Pending -> "Pending"
    ReportTestStatus.Running -> "Running"
    ReportTestStatus.Passed -> "Passed"
    ReportTestStatus.Failed -> "Failed"
    ReportTestStatus.Skipped -> "Skipped"
}

private fun lastReportLine(at: Long?): String {
    if (at == null) return "No report has been sent yet."
    val days = ((System.currentTimeMillis() - at) / (24L * 60L * 60L * 1000L)).coerceAtLeast(0L)
    return when (days) {
        0L -> "Last report: today"
        1L -> "Last report: yesterday"
        else -> "Last report: $days days ago"
    }
}
