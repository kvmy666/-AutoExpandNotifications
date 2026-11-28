package io.github.kvmy666.autoexpand.report

enum class PulseAction {
    SKIPPED_CONSENT,
    NOTHING,
    ZIP_SENT,
    CAPPED,
    NOT_CONFIGURED,
    FAILED,
}

data class PulseResult(
    val action: PulseAction,
    val problems: Int = 0,
    val triggers: Int = 0,
    val detail: String = "",
) {
    fun logLine(): String = "auto report pulse: action=$action problems=$problems triggers=$triggers detail=$detail"
}

data class PulseCollected(val report: CollectedReport, val features: FeatureFacts)

/**
 * One automatic-report decision, as pure logic.
 *
 * Only a real diagnosis (HIGH/MEDIUM, so a disabled feature never becomes a trigger) can send.
 * A delivered fingerprint is never re-sent; repeats only bump the counter. A failed or
 * unconfigured send keeps the pending fingerprint so the next pulse retries it. The manual report
 * never goes through this object and is never capped.
 */
class AutoReportPulse(
    private val store: ReportStateStore,
    private val clock: () -> Long,
    private val identityVersion: String,
    private val identityModel: String,
    private val collect: () -> PulseCollected,
    private val zip: (ReportInput) -> ByteArray,
    private val send: (ByteArray, String) -> RelaySend,
    private val maxPerDay: Int = ReportLedger.MAX_SENDS_PER_DAY,
) {

    fun run(): PulseResult {
        val initial = store.load()
        if (!ConsentGate.enabled(initial.consent)) {
            return PulseResult(PulseAction.SKIPPED_CONSENT, detail = "consent=${initial.consent}")
        }
        var state = initial
        val now = clock()
        state = state.copy(ledger = ReportLedger.rollDay(state.ledger, ReportLedger.dayOf(now)))

        val collected = try {
            collect()
        } catch (t: Throwable) {
            store.save(state)
            return PulseResult(PulseAction.FAILED, detail = "collect:${t.javaClass.simpleName}")
        }
        val diagnoses = Diagnoser.diagnose(
            DiagnoseInput(
                snapshot = collected.report.dump,
                dumpError = collected.report.dumpError,
                tests = emptyList(),
                features = collected.features,
            )
        )
        val triggers = diagnoses.filter { it.severity != Severity.INFO }
        if (triggers.isEmpty()) {
            store.save(state)
            return PulseResult(PulseAction.NOTHING, detail = "no-trigger")
        }

        // Include version + model: the same fault on a new build/device is a new report, not a
        // duplicate. Diagnoser.fingerprint covers the fault set; the ledger hashes all three.
        val fingerprint = ReportLedger.fingerprint(
            "diag-" + Diagnoser.fingerprint(triggers),
            identityVersion,
            identityModel,
        )
        if (state.ledger.sent.contains(fingerprint)) {
            state = state.copy(ledger = ReportLedger.sight(state.ledger, fingerprint))
            store.save(state)
            return PulseResult(PulseAction.NOTHING, problems = diagnoses.size,
                triggers = triggers.size, detail = "dedup")
        }
        state = state.copy(ledger = ReportLedger.sight(state.ledger, fingerprint))
        if (!ReportLedger.canSendAuto(state.ledger, maxPerDay)) {
            store.save(state)
            return PulseResult(PulseAction.CAPPED, problems = diagnoses.size,
                triggers = triggers.size, detail = "cap=$maxPerDay")
        }

        val input = ReportInput(
            device = collected.report.device,
            family = collected.report.family,
            diagnosis = diagnoses,
            tests = emptyList(),
            dump = collected.report.dumpText,
            dumpError = collected.report.dumpError,
            moduleLog = collected.report.logcat.lines.filter { it.tag == "AENotif" },
            logcat = collected.report.logcat.lines,
            generatedAt = now,
            selftestError = "automatic pulse does not run the self-test",
            logcatError = collected.report.logcat.reason,
        )
        val data = try {
            zip(input)
        } catch (t: Throwable) {
            store.save(state)
            return PulseResult(PulseAction.FAILED, problems = diagnoses.size,
                triggers = triggers.size, detail = "zip:${t.javaClass.simpleName}")
        }
        val caption = "Ticket #PENDING · [auto] · ${input.device.manufacturer} " +
            "${input.device.model} · ${input.device.appVersion} · triggers=${triggers.size}"
        val sent = send(data, caption)
        return when (sent.outcome) {
            RelayOutcome.SENT -> {
                state = state.copy(
                    ledger = ReportLedger.noteSent(state.ledger, listOf(fingerprint)),
                    lastReportAt = now,
                    lastTicket = sent.ticket,
                )
                store.save(state)
                PulseResult(PulseAction.ZIP_SENT, problems = diagnoses.size,
                    triggers = triggers.size, detail = "bytes=${data.size}")
            }
            RelayOutcome.NOT_CONFIGURED -> {
                store.save(state)
                PulseResult(PulseAction.NOT_CONFIGURED, problems = diagnoses.size,
                    triggers = triggers.size, detail = "relay-not-configured")
            }
            RelayOutcome.FAILED -> {
                store.save(state)
                PulseResult(PulseAction.FAILED, problems = diagnoses.size,
                    triggers = triggers.size, detail = sent.reason)
            }
        }
    }
}
