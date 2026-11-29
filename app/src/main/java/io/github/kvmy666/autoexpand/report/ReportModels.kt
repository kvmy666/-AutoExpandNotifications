package io.github.kvmy666.autoexpand.report

/**
 * The UI contract for the Report screen.
 *
 * R6 owns the visual shell and a `ui/report/ReportUiState`; these names mirror its field list
 * (consent, last report time, test list with status, progress, summary, send state, ticket id) so
 * the merge job only has to map one object to the other.
 */
data class ReportUiState(
    val consent: Boolean = false,
    val lastReportAt: Long? = null,
    val tests: List<ReportTestUi> = emptyList(),
    val progress: ReportProgress = ReportProgress(),
    val summary: String = "",
    val sendState: ReportSendState = ReportSendState.Idle,
    val ticketId: String = "",
) {
    val canSend: Boolean get() = sendState !is ReportSendState.Sending &&
        sendState !is ReportSendState.Running
}

data class ReportTestUi(
    val id: String,
    val title: String,
    val status: SelfTestStatus,
    val reason: String = "",
)

data class ReportProgress(
    val done: Int = 0,
    val total: Int = 0,
    val running: Boolean = false,
) {
    val fraction: Float get() = if (total <= 0) 0f else (done.toFloat() / total).coerceIn(0f, 1f)
}

enum class SelfTestStatus { PENDING, RUNNING, PASS, FAIL, SKIPPED }

sealed interface ReportSendState {
    data object Idle : ReportSendState
    data object Running : ReportSendState
    data object Sending : ReportSendState
    data class Sent(val ticket: String) : ReportSendState
    data class Failed(val reason: String) : ReportSendState
}

/** Feature toggles that decide whether a diagnosis is a real trigger (field-logging guards). */
data class FeatureFacts(
    val shadeEnabled: Boolean = true,
    val lockscreenEnabled: Boolean = true,
    val headsupEnabled: Boolean = true,
    val groupParentsEnabled: Boolean = true,
    val groupChildrenEnabled: Boolean = false,
)

/**
 * First-pulse identity: one automatic "works or errors" report per app/model/SystemUI version.
 * A change in any component is a new identity, so an update is never silently masked by an old
 * "OK" flag.
 */
data class ReportIdentity(
    val appVersion: String,
    val model: String,
    val systemUiVersion: String,
) {
    val key: String get() = "$appVersion|$model|$systemUiVersion"

    companion object {
        fun of(device: DeviceFacts): ReportIdentity =
            ReportIdentity(device.appVersion, device.model, device.systemUiVersion)
    }
}

/** Everything the app knows about the phone, without any identifier a user could be tracked by. */
data class DeviceFacts(
    val manufacturer: String,
    val model: String,
    val androidRelease: String,
    val sdk: Int,
    val display: String,
    val appVersion: String,
    val appCode: Int,
    val systemUiVersion: String,
)
