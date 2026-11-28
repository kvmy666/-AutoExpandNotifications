package io.github.kvmy666.autoexpand.ui.report

/** Per-test state in the report check list. */
enum class ReportTestStatus { Pending, Running, Passed, Failed, Skipped }

data class ReportTest(
    /** Backend wire id (`hud-single`); the screen uses it to pick plain wording. */
    val id: String? = null,
    val name: String,
    val status: ReportTestStatus,
    val detail: String? = null,
)

/**
 * Pure UI state for the report shell. There is no backend, network or prefs here:
 * Wave 2 wires this to the real collectors and sender.
 */
data class ReportUiState(
    val consent: Boolean,
    val lastReportAt: Long?,
    val tests: List<ReportTest>,
    val progress: Float,
    val resultSummary: String,
    val sendEnabled: Boolean,
    val sending: Boolean,
    val ticketId: String?,
    val selfTestRunning: Boolean = false,
    val sendError: String? = null,
)

private const val DAY_MS = 24L * 60L * 60L * 1000L

fun previewReportUiState(now: Long = System.currentTimeMillis()): ReportUiState = ReportUiState(
    consent = true,
    lastReportAt = now - 2L * DAY_MS,
    tests = listOf(
        ReportTest(name = "Pop-up opens by itself", status = ReportTestStatus.Passed),
        ReportTest(name = "Shade opens a message", status = ReportTestStatus.Running),
        ReportTest(name = "Status bar taps work", status = ReportTestStatus.Pending),
        ReportTest(name = "Screenshots work", status = ReportTestStatus.Failed),
        ReportTest(name = "Lock screen opens a message", status = ReportTestStatus.Passed),
    ),
    progress = 0.62f,
    resultSummary = "Run the checks to see how your phone is doing.",
    sendEnabled = true,
    sending = false,
    ticketId = null,
)

fun sentReportUiState(now: Long = System.currentTimeMillis()): ReportUiState = ReportUiState(
    consent = true,
    lastReportAt = now,
    tests = listOf(
        ReportTest(name = "Pop-up opens by itself", status = ReportTestStatus.Passed),
        ReportTest(name = "Shade opens a message", status = ReportTestStatus.Passed),
        ReportTest(name = "Status bar taps work", status = ReportTestStatus.Passed),
        ReportTest(name = "Screenshots work", status = ReportTestStatus.Passed),
        ReportTest(name = "Lock screen opens a message", status = ReportTestStatus.Passed),
    ),
    progress = 1f,
    resultSummary = "Report sent. Ticket AE-2481.",
    sendEnabled = false,
    sending = false,
    ticketId = "AE-2481",
)
