package io.github.kvmy666.autoexpand.ui.report

/** Per-test state in the report check list. */
enum class ReportTestStatus { Pending, Running, Passed, Failed, Skipped }

data class ReportTest(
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
        ReportTest("Notification hook", ReportTestStatus.Passed, "Bound to the HUD manager"),
        ReportTest("HUD policy", ReportTestStatus.Running, "Checking the freshness window"),
        ReportTest("Zones service", ReportTestStatus.Pending),
        ReportTest("Snapper service", ReportTestStatus.Failed, "Clipboard database locked"),
        ReportTest("SystemUI bridge", ReportTestStatus.Passed),
    ),
    progress = 0.62f,
    resultSummary = "3 tests need attention before sending.",
    sendEnabled = true,
    sending = false,
    ticketId = null,
)

fun sentReportUiState(now: Long = System.currentTimeMillis()): ReportUiState = ReportUiState(
    consent = true,
    lastReportAt = now,
    tests = listOf(
        ReportTest("Notification hook", ReportTestStatus.Passed),
        ReportTest("HUD policy", ReportTestStatus.Passed),
        ReportTest("Zones service", ReportTestStatus.Passed),
        ReportTest("Snapper service", ReportTestStatus.Passed),
        ReportTest("SystemUI bridge", ReportTestStatus.Passed),
    ),
    progress = 1f,
    resultSummary = "Report sent. Ticket AE-2481.",
    sendEnabled = false,
    sending = false,
    ticketId = "AE-2481",
)
