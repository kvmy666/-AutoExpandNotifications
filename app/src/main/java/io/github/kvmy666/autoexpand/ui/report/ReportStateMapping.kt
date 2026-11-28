package io.github.kvmy666.autoexpand.ui.report

import io.github.kvmy666.autoexpand.report.ReportSendState as BackendSendState
import io.github.kvmy666.autoexpand.report.ReportTestUi
import io.github.kvmy666.autoexpand.report.ReportUiState as BackendReportUiState
import io.github.kvmy666.autoexpand.report.SelfTestStatus

/**
 * Maps the R5 report backend state to the R6 screen model.
 *
 * The production path uses this mapper; the `previewReportUiState` / `sentReportUiState`
 * fixtures in [ReportUiState.kt] are only for @Preview and screenshot tests.
 */
fun BackendReportUiState.toScreenState(): ReportUiState {
    val backendRunning = sendState is BackendSendState.Running
    val activelySending = sendState is BackendSendState.Sending ||
        (backendRunning && !progress.running)
    return ReportUiState(
        consent = consent,
        lastReportAt = lastReportAt,
        tests = tests.map { it.toScreenTest() },
        progress = progress.fraction,
        resultSummary = summary.ifBlank { "Run the checks to see a live diagnosis." },
        sendEnabled = canSend && !progress.running,
        sending = activelySending,
        ticketId = ticketId.ifBlank {
            (sendState as? BackendSendState.Sent)?.ticket.orEmpty()
        }.takeIf { it.isNotBlank() },
        selfTestRunning = progress.running,
        sendError = (sendState as? BackendSendState.Failed)?.reason?.takeIf { it.isNotBlank() },
    )
}

private fun ReportTestUi.toScreenTest(): ReportTest = ReportTest(
    id = id,
    name = title,
    status = when (status) {
        SelfTestStatus.PENDING -> ReportTestStatus.Pending
        SelfTestStatus.RUNNING -> ReportTestStatus.Running
        SelfTestStatus.PASS -> ReportTestStatus.Passed
        SelfTestStatus.FAIL -> ReportTestStatus.Failed
        SelfTestStatus.SKIPPED -> ReportTestStatus.Skipped
    },
    detail = reason.takeIf { it.isNotBlank() },
)
