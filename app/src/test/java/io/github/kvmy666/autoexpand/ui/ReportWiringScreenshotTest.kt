package io.github.kvmy666.autoexpand.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.kvmy666.autoexpand.report.ReportProgress as BackendProgress
import io.github.kvmy666.autoexpand.report.ReportSendState as BackendSendState
import io.github.kvmy666.autoexpand.report.ReportTestUi as BackendTestUi
import io.github.kvmy666.autoexpand.report.ReportUiState as BackendReportUiState
import io.github.kvmy666.autoexpand.report.SelfTestStatus as BackendTestStatus
import io.github.kvmy666.autoexpand.selftest.SelfTestId
import io.github.kvmy666.autoexpand.ui.report.ReportScreen
import io.github.kvmy666.autoexpand.ui.report.toScreenState
import io.github.kvmy666.autoexpand.ui.theme.AutoExpandTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Report screen through the real R5 -> R6 mapper in the four wiring states the merge brief
 * requires: idle, running, done and relay-missing. The backend objects below are the same
 * `report.ReportUiState` shape the controller publishes; only the transport is stubbed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReportWiringScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val out = File("/home/abdulkarim/AutoExpandNotifications/.pm/out-MERGE1").apply { mkdirs() }
    private var dark by mutableStateOf(true)
    private var screen by mutableStateOf(idleState().toScreenState())

    @Test
    fun reportWiringStates() {
        composeRule.setContent {
            AutoExpandTheme(darkTheme = dark) {
                ReportScreen(
                    state = screen,
                    onConsentChange = {},
                    onRunSelfTest = {},
                    onSend = {},
                    onCopyTicket = {},
                    onBack = {},
                )
            }
        }
        val states = listOf(
            "idle" to idleState(),
            "running" to runningState(),
            "done" to doneState(),
            "relay-missing" to relayMissingState(),
        )
        for ((name, backend) in states) {
            for (isDark in listOf(true, false)) {
                dark = isDark
                screen = backend.toScreenState()
                composeRule.waitForIdle()
                // The 13-check list pushes the result off-screen; scroll to the wiring outcome
                // so each state screenshot shows the summary, actions, ticket or FAILED reason.
                when (name) {
                    "done" -> composeRule.onNodeWithText("Copy report number").performScrollTo()
                    "relay-missing" -> composeRule.onNodeWithTag("report_send_error").performScrollTo()
                    else -> composeRule.onNodeWithTag("report_send").performScrollTo()
                }
                composeRule.waitForIdle()
                File(out, "report-$name-${if (isDark) "dark" else "light"}.png")
                    .let { file -> composeRule.onRoot().captureRoboImage(file) }
            }
        }
    }

    private fun idleState(): BackendReportUiState = BackendReportUiState(
        consent = true,
        tests = tests { BackendTestStatus.PENDING },
        progress = BackendProgress(done = 0, total = TITLES.size, running = false),
        sendState = BackendSendState.Idle,
    )

    private fun runningState(): BackendReportUiState = BackendReportUiState(
        consent = true,
        tests = tests { index ->
            when {
                index < 5 -> BackendTestStatus.PASS
                index == 5 -> BackendTestStatus.FAIL
                index == 6 -> BackendTestStatus.RUNNING
                else -> BackendTestStatus.PENDING
            }
        },
        progress = BackendProgress(done = 7, total = TITLES.size, running = true),
        summary = "tests PASS=5 FAIL=1 SKIPPED=0",
        sendState = BackendSendState.Running,
    )

    private fun doneState(): BackendReportUiState = BackendReportUiState(
        consent = true,
        lastReportAt = System.currentTimeMillis() - 2L * 24L * 60L * 60L * 1000L,
        tests = tests { BackendTestStatus.PASS },
        progress = BackendProgress(done = TITLES.size, total = TITLES.size, running = false),
        summary = "No blocking issues found. · tests PASS=13 FAIL=0 SKIPPED=0",
        sendState = BackendSendState.Sent("AE-1042"),
        ticketId = "AE-1042",
    )

    private fun relayMissingState(): BackendReportUiState = BackendReportUiState(
        consent = true,
        lastReportAt = System.currentTimeMillis(),
        tests = tests { index ->
            if (index < 11) BackendTestStatus.PASS else BackendTestStatus.SKIPPED
        },
        progress = BackendProgress(done = TITLES.size, total = TITLES.size, running = false),
        summary = "No blocking issues found. · tests PASS=11 FAIL=0 SKIPPED=2",
        sendState = BackendSendState.Failed("relay-not-configured"),
    )

    private fun tests(status: (Int) -> BackendTestStatus): List<BackendTestUi> =
        SelfTestId.entries.mapIndexed { index, id ->
            BackendTestUi(id.wire, id.title, status(index))
        }

    private companion object {
        val TITLES = SelfTestId.entries.map { it.title }
    }
}
