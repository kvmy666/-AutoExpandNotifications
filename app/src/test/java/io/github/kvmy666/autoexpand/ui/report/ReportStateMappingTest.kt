package io.github.kvmy666.autoexpand.ui.report

import io.github.kvmy666.autoexpand.report.ReportProgress
import io.github.kvmy666.autoexpand.report.ReportSendState
import io.github.kvmy666.autoexpand.report.ReportTestUi
import io.github.kvmy666.autoexpand.report.ReportUiState
import io.github.kvmy666.autoexpand.report.SelfTestStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportStateMappingTest {

    private fun backend(
        sendState: ReportSendState = ReportSendState.Idle,
        progress: ReportProgress = ReportProgress(0, 13, false),
        tests: List<ReportTestUi> = listOf(
            ReportTestUi("id", "HUD", SelfTestStatus.PENDING),
        ),
    ): ReportUiState = ReportUiState(
        consent = true,
        lastReportAt = null,
        tests = tests,
        progress = progress,
        summary = "",
        sendState = sendState,
        ticketId = "",
    )

    @Test
    fun relayFailureIsAVisibleErrorAndSendStaysAvailable() {
        val ui = backend(sendState = ReportSendState.Failed("relay-not-configured")).toScreenState()
        assertEquals("relay-not-configured", ui.sendError)
        assertFalse(ui.sending)
        assertTrue(ui.sendEnabled)
        assertEquals("Run the checks to see a live diagnosis.", ui.resultSummary)
    }

    @Test
    fun selfTestRunIsNotReportedAsSending() {
        val ui = backend(
            sendState = ReportSendState.Running,
            progress = ReportProgress(6, 13, running = true),
        ).toScreenState()
        assertTrue(ui.selfTestRunning)
        assertFalse(ui.sending)
        assertFalse(ui.sendEnabled)
        assertEquals(6f / 13f, ui.progress, 0.0001f)
    }

    @Test
    fun sendAfterTestsIsReportedAsSending() {
        val ui = backend(
            sendState = ReportSendState.Running,
            progress = ReportProgress(13, 13, running = false),
        ).toScreenState()
        assertFalse(ui.selfTestRunning)
        assertTrue(ui.sending)
        assertFalse(ui.sendEnabled)
    }

    @Test
    fun skippedAndPassedStatusesMapThrough() {
        val ui = backend(
            sendState = ReportSendState.Sent("AE-7"),
            tests = listOf(
                ReportTestUi("a", "Lock screen", SelfTestStatus.SKIPPED, "locked"),
                ReportTestUi("b", "Shade", SelfTestStatus.PASS),
            ),
        ).toScreenState()
        assertEquals(ReportTestStatus.Skipped, ui.tests[0].status)
        assertEquals("locked", ui.tests[0].detail)
        assertEquals(ReportTestStatus.Passed, ui.tests[1].status)
        assertEquals("AE-7", ui.ticketId)
        assertNull(ui.sendError)
    }
}
