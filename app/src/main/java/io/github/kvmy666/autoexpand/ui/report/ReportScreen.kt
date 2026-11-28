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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.kvmy666.autoexpand.R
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
        title = stringResource(R.string.report_title),
        onBack = onBack,
        modifier = modifier.testTag("report_screen"),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            AppText(
                stringResource(R.string.report_intro),
                style = AppTheme.type.body,
                color = colors.muted,
            )

            Spacer(Modifier.height(26.dp))
            SectionLabel(
                stringResource(R.string.report_section_permission),
                icon = "report-problem.json",
            )
            AppPanel {
                AppRow(
                    title = stringResource(R.string.report_consent_title),
                    description = stringResource(R.string.report_consent_desc),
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
            SectionLabel(stringResource(R.string.report_section_checks))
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
                stringResource(
                    R.string.report_progress,
                    (state.progress.coerceIn(0f, 1f) * 100f).roundToInt(),
                ),
                style = AppTheme.type.label,
                color = colors.muted,
            )

            Spacer(Modifier.height(16.dp))
            AppText(
                friendlySummary(state),
                style = AppTheme.type.body,
                color = colors.ink,
            )

            Spacer(Modifier.height(26.dp))
            AppButton(
                label = stringResource(
                    if (state.selfTestRunning) R.string.report_running else R.string.report_run,
                ),
                onClick = onRunSelfTest,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("report_run"),
                enabled = !state.selfTestRunning && !state.sending,
                variant = AppButtonVariant.Outline,
            )
            Spacer(Modifier.height(10.dp))
            AppButton(
                label = stringResource(
                    if (state.sending) R.string.report_sending else R.string.report_send,
                ),
                onClick = onSend,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("report_send"),
                enabled = state.sendEnabled && !state.sending && !state.selfTestRunning,
            )

            if (state.sendError != null) {
                Spacer(Modifier.height(14.dp))
                AppText(
                    stringResource(R.string.report_send_failed),
                    style = AppTheme.type.label,
                    color = colors.statusError,
                    modifier = Modifier.testTag("report_send_error"),
                )
            }

            val ticket = state.ticketId
            if (ticket != null) {
                Spacer(Modifier.height(26.dp))
                AppPanel {
                    Column(Modifier.padding(vertical = 14.dp)) {
                        AppText(
                            stringResource(R.string.report_ticket_label),
                            style = AppTheme.type.label,
                            color = colors.muted,
                        )
                        Spacer(Modifier.height(6.dp))
                        AppText(ticket, style = AppTheme.type.numeric, color = colors.ink)
                    }
                }
                Spacer(Modifier.height(12.dp))
                AppButton(
                    label = stringResource(R.string.report_copy_ticket),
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
        ReportTestStatus.Passed -> colors.statusWorking
        ReportTestStatus.Failed -> colors.statusError
        ReportTestStatus.Running -> colors.statusAttention
        ReportTestStatus.Pending, ReportTestStatus.Skipped -> colors.faint
    }
    AppRow(
        title = reportTestTitle(test),
        trailing = {
            AppText(test.status.label(), style = AppTheme.type.label, color = statusColor)
        },
    )
}

@Composable
private fun reportTestTitle(test: ReportTest): String {
    val res = when (test.id) {
        "hud-single" -> R.string.report_test_hud_single
        "hud-update" -> R.string.report_test_hud_update
        "hud-group-summary-first" -> R.string.report_test_hud_group_summary_first
        "hud-group-child-first" -> R.string.report_test_hud_group_child_first
        "hud-stale-fresh" -> R.string.report_test_hud_stale_fresh
        "hud-when-zero" -> R.string.report_test_hud_when_zero
        "hud-cancel" -> R.string.report_test_hud_cancel
        "hud-messaging" -> R.string.report_test_hud_messaging
        "hud-ongoing" -> R.string.report_test_hud_ongoing
        "hud-custom-view" -> R.string.report_test_hud_custom
        "shade-single" -> R.string.report_test_shade_single
        "shade-group" -> R.string.report_test_shade_group
        "lockscreen-row" -> R.string.report_test_lockscreen
        else -> null
    }
    return if (res != null) stringResource(res) else test.name
}

@Composable
private fun ReportTestStatus.label(): String = stringResource(
    when (this) {
        ReportTestStatus.Pending -> R.string.report_status_pending
        ReportTestStatus.Running -> R.string.report_status_running
        ReportTestStatus.Passed -> R.string.report_status_passed
        ReportTestStatus.Failed -> R.string.report_status_failed
        ReportTestStatus.Skipped -> R.string.report_status_skipped
    },
)

@Composable
private fun lastReportLine(at: Long?): String {
    if (at == null) return stringResource(R.string.report_last_none)
    val days = ((System.currentTimeMillis() - at) / (24L * 60L * 60L * 1000L)).coerceAtLeast(0L)
    return when (days) {
        0L -> stringResource(R.string.report_last_today)
        1L -> stringResource(R.string.report_last_yesterday)
        else -> stringResource(R.string.report_last_days, days)
    }
}

/**
 * The backend summary is a wire string (`tests PASS=…`). Users get a plain count of the
 * same statuses instead; no pipeline state changes.
 */
@Composable
private fun friendlySummary(state: ReportUiState): String {
    if (state.selfTestRunning) return stringResource(R.string.report_summary_running)
    val passed = state.tests.count { it.status == ReportTestStatus.Passed }
    val attention = state.tests.count { it.status == ReportTestStatus.Failed }
    return when {
        state.tests.isEmpty() -> stringResource(R.string.report_summary_pending)
        attention > 0 -> stringResource(R.string.report_summary_mixed, passed, attention)
        passed > 0 -> stringResource(R.string.report_summary_passed, passed)
        else -> stringResource(R.string.report_summary_pending)
    }
}
