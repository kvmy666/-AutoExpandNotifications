package io.github.kvmy666.autoexpand.report

import android.content.Context
import io.github.kvmy666.autoexpand.selftest.SelfTestId
import io.github.kvmy666.autoexpand.selftest.SelfTestReport
import io.github.kvmy666.autoexpand.selftest.SelfTestRunner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/**
 * Backend for the Report screen (R6 owns the Compose shell).
 *
 * Exposes exactly the R6 `ReportUiState` fields and three actions: set consent, run the self-test,
 * send a manual report. A manual report is always allowed; it runs the tests first, collects a live
 * dump, diagnoses, builds the manifest-first ZIP and sends it through the relay only.
 */
class ReportController(context: Context) {

    private val app = context.applicationContext
    private val store = PrefsReportStore(app)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val busy = java.util.concurrent.atomic.AtomicBoolean(false)

    private val _state = MutableStateFlow(initialState())
    val state: StateFlow<ReportUiState> = _state.asStateFlow()

    @Volatile
    var lastZipPath: String? = null
        private set

    fun refresh() {
        val persisted = store.load()
        _state.value = _state.value.copy(
            consent = ConsentGate.enabled(persisted.consent),
            lastReportAt = persisted.lastReportAt,
            ticketId = persisted.lastTicket,
            tests = pendingTests(),
            progress = ReportProgress(),
        )
    }

    fun setConsent(allow: Boolean) {
        AutoReportScheduler.answerConsent(app, allow)
        _state.value = _state.value.copy(consent = allow)
    }

    /** Runs the full self-test on this phone; progress is published per test. */
    fun runSelfTest() = launchExclusive {
        _state.value = _state.value.copy(sendState = ReportSendState.Running)
        try {
            runSelfTestNow()
        } finally {
            _state.value = _state.value.copy(sendState = ReportSendState.Idle)
        }
    }

    /**
     * Manual report: tests + live dump + diagnosis + ZIP + relay send. Pressing Send is consent for
     * this one report; it bypasses the daily cap and the dedup ledger. A missing relay is a FAILED
     * state with reason `relay-not-configured`, never a silent success.
     */
    fun sendReport(note: String = "") = launchExclusive {
        _state.value = _state.value.copy(sendState = ReportSendState.Running)
        val report = runSelfTestNow()
        val features = ReportCollector.features(app)
        val diagnoses = Diagnoser.diagnose(
            DiagnoseInput(
                snapshot = report.dump,
                dumpError = report.dumpError,
                tests = report.results,
                features = features,
            )
        )
        val device = ReportCollector.deviceFacts(app)
        val input = ReportInput(
            device = device,
            family = report.dump?.runtime?.family ?: "unknown",
            diagnosis = diagnoses,
            tests = report.results,
            dump = report.dumpText,
            dumpError = report.dumpError,
            moduleLog = report.logcat.lines.filter { it.tag == "AENotif" },
            logcat = report.logcat.lines,
            generatedAt = System.currentTimeMillis(),
            note = note,
            selftestError = if (report.results.isEmpty()) "no test results" else null,
            logcatError = report.logcat.reason,
            ring = report.dump?.logs.orEmpty(),
            verdict = report.dump?.let { ReportVerdict.from(it, live = true) },
        )
        val zip = ReportZip.write(app, input)
        lastZipPath = zip.file.absolutePath
        prune(app)
        val persisted = store.load()
        store.save(persisted.copy(lastReportAt = input.generatedAt))
        _state.value = _state.value.copy(
            lastReportAt = input.generatedAt,
            summary = Diagnoser.summary(diagnoses) + " · " + testCounts(report),
        )
        if (!RelaySender.configured()) {
            _state.value = _state.value.copy(
                sendState = ReportSendState.Failed("relay-not-configured"),
                ticketId = "",
            )
            return@launchExclusive
        }
        _state.value = _state.value.copy(sendState = ReportSendState.Sending)
        val sent = RelaySender.send(zip.file, caption(input))
        when (sent.outcome) {
            RelayOutcome.SENT -> {
                store.save(store.load().copy(lastTicket = sent.ticket))
                _state.value = _state.value.copy(
                    sendState = ReportSendState.Sent(sent.ticket),
                    ticketId = sent.ticket,
                )
            }
            RelayOutcome.NOT_CONFIGURED -> _state.value = _state.value.copy(
                sendState = ReportSendState.Failed("relay-not-configured"),
            )
            RelayOutcome.FAILED -> _state.value = _state.value.copy(
                sendState = ReportSendState.Failed(sent.reason.ifBlank { "relay-failed" }),
            )
        }
    }

    private suspend fun runSelfTestNow(): SelfTestReport {
        val features = ReportCollector.features(app)
        _state.value = _state.value.copy(
            tests = SelfTestId.entries.map { ReportTestUi(it.wire, it.title, SelfTestStatus.PENDING) },
            progress = ReportProgress(done = 0, total = SelfTestId.entries.size, running = true),
        )
        val runner = SelfTestRunner(
            context = app,
            features = features,
            onUpdate = { result, done, total ->
                _state.value = _state.value.copy(
                    tests = _state.value.tests.map { ui ->
                        if (ui.id == result.id.wire) {
                            ReportTestUi(result.id.wire, result.title, result.status, result.reason)
                        } else {
                            ui
                        }
                    },
                    progress = ReportProgress(done, total, running = done < total),
                )
            },
        )
        val report = runner.run()
        _state.value = _state.value.copy(
            tests = report.results.map {
                ReportTestUi(it.id.wire, it.title, it.status, it.reason)
            },
            progress = ReportProgress(report.results.size, report.results.size, running = false),
            summary = testCounts(report),
        )
        return report
    }

    private fun initialState(): ReportUiState {
        val persisted = store.load()
        return ReportUiState(
            consent = ConsentGate.enabled(persisted.consent),
            lastReportAt = persisted.lastReportAt,
            tests = pendingTests(),
            progress = ReportProgress(done = 0, total = SelfTestId.entries.size),
            sendState = ReportSendState.Idle,
            ticketId = persisted.lastTicket,
        )
    }

    private fun pendingTests(): List<ReportTestUi> =
        SelfTestId.entries.map { ReportTestUi(it.wire, it.title, SelfTestStatus.PENDING) }

    private fun testCounts(report: SelfTestReport): String {
        val pass = report.results.count { it.status == SelfTestStatus.PASS }
        val fail = report.results.count { it.status == SelfTestStatus.FAIL }
        val skip = report.results.count { it.status == SelfTestStatus.SKIPPED }
        return "tests PASS=$pass FAIL=$fail SKIPPED=$skip"
    }

    private fun caption(input: ReportInput): String = buildString {
        append("Ticket #PENDING · [manual] · ")
        append(input.device.manufacturer).append(' ').append(input.device.model)
        append(" · ").append(input.device.appVersion)
        append(" · family=").append(input.family)
        append(" · triggers=").append(input.diagnosis.count { it.severity != Severity.INFO })
    }

    private fun prune(context: Context) {
        val dir = File(context.cacheDir, "reports")
        val files = dir.listFiles()?.sortedByDescending { it.lastModified() }.orEmpty()
        files.forEachIndexed { index, file ->
            if (index >= 5 && !file.delete()) {
                ReportCollector.noteRecoverable("controller.prune", IllegalStateException(file.name))
            }
        }
    }

    private fun launchExclusive(block: suspend () -> Unit) {
        if (!busy.compareAndSet(false, true)) return
        scope.launch {
            try {
                block()
            } catch (t: Throwable) {
                ReportCollector.noteRecoverable("controller", t)
                _state.value = _state.value.copy(
                    sendState = ReportSendState.Failed("internal:${t.javaClass.simpleName}"),
                    progress = _state.value.progress.copy(running = false),
                )
            } finally {
                busy.set(false)
                val current = _state.value
                if (current.sendState is ReportSendState.Running) {
                    _state.value = current.copy(sendState = ReportSendState.Idle)
                }
            }
        }
    }
}
