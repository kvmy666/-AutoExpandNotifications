package io.github.kvmy666.autoexpand.report

enum class PulseAction {
    SKIPPED_CONSENT,

    /** No live diag answer / not the signaled SystemUI process: retry, never stamp the first pulse. */
    WAITING_LIVE,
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
 * The first gate is liveness: a parsed dump from the SystemUI process that emitted the hook-ready
 * signal. No answer, no process identity, or a stale process returns [PulseAction.WAITING_LIVE]
 * without sending and without stamping the first pulse. Readiness is diagnosed, not hidden.
 * After that, the first pulse for an (app version, model, SystemUI version) identity
 * always sends — a short OK report when there is no HIGH/MEDIUM finding, the normal error report
 * otherwise. Later pulses send only a new error fingerprint; the existing ledger/dedup/daily cap
 * applies to them. A manual report never goes through this object.
 */
class AutoReportPulse(
    private val store: ReportStateStore,
    private val clock: () -> Long,
    private val identity: ReportIdentity,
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

        val live = LivenessGate.evaluate(
            snapshot = collected.report.dump,
            dumpError = collected.report.dumpError,
            signal = state.hookSignal,
        )
        if (!live.live) {
            store.save(state)
            return PulseResult(PulseAction.WAITING_LIVE, detail = "${live.state}:${live.detail}")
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
        val firstForIdentity = !state.firstPulseIdentities.contains(identity.key)
        if (!firstForIdentity && triggers.isEmpty()) {
            store.save(state)
            return PulseResult(PulseAction.NOTHING, detail = "no-trigger")
        }

        val fingerprint = if (triggers.isEmpty()) {
            null
        } else {
            // Include app version + model: the same fault on a new build/device is a new report,
            // not a duplicate. Diagnoser.fingerprint covers the fault set; the ledger hashes both.
            ReportLedger.fingerprint(
                "diag-" + Diagnoser.fingerprint(triggers),
                identity.appVersion,
                identity.model,
            )
        }

        if (!firstForIdentity && fingerprint != null) {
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
        } else if (firstForIdentity && fingerprint != null) {
            // Keep the fault visible in `pending` while the first send is in flight.
            state = state.copy(ledger = ReportLedger.sight(state.ledger, fingerprint))
        }

        val verdict = collected.report.dump?.let { ReportVerdict.from(it, live = true) }
        val input = ReportInput(
            device = collected.report.device,
            family = collected.report.family,
            diagnosis = diagnoses,
            tests = emptyList(),
            dump = collected.report.dumpText,
            dumpError = collected.report.dumpError,
            moduleLog = collected.report.logcat.lines.filter { it.tag == "AENotif" },
            ring = collected.report.ring,
            logcat = collected.report.logcat.lines,
            generatedAt = now,
            selftestError = "automatic pulse does not run the self-test",
            logcatError = collected.report.logcat.reason,
            verdict = verdict,
        )
        val data = try {
            zip(input)
        } catch (t: Throwable) {
            store.save(state)
            return PulseResult(PulseAction.FAILED, problems = diagnoses.size,
                triggers = triggers.size, detail = "zip:${t.javaClass.simpleName}")
        }
        val kind = if (triggers.isEmpty()) "ok" else "issue"
        val caption = "Ticket #PENDING · [auto $kind] · ${input.device.manufacturer} " +
            "${input.device.model} · ${input.device.appVersion} · triggers=${triggers.size}"
        val sent = send(data, caption)
        return when (sent.outcome) {
            RelayOutcome.SENT -> {
                val delivered = listOfNotNull(fingerprint)
                state = state.copy(
                    ledger = ReportLedger.noteSent(state.ledger, delivered),
                    firstPulseIdentities = (state.firstPulseIdentities + identity.key)
                        .distinct()
                        .takeLast(ReportLedger.MAX_FIRST_IDENTITIES),
                    lastReportAt = now,
                    lastTicket = sent.ticket,
                )
                store.save(state)
                PulseResult(PulseAction.ZIP_SENT, problems = diagnoses.size,
                    triggers = triggers.size,
                    detail = "kind=$kind bytes=${data.size} first=$firstForIdentity")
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
