package io.github.kvmy666.autoexpand.report

import android.content.Context

/** One persisted state so a pulse can be reasoned about without touching SharedPreferences. */
data class ReportPersisted(
    val consent: ConsentState = ConsentState.UNANSWERED,
    val ledger: ReportLedgerState = ReportLedgerState(),
    val lastReportAt: Long? = null,
    val lastTicket: String = "",
    /** Last SystemUI hook-ready event; the liveness gate pins the dump to this process. */
    val hookSignal: HookSignal? = null,
    /** Identities whose first "works or errors" pulse has been delivered. */
    val firstPulseIdentities: List<String> = emptyList(),
)

interface ReportStateStore {
    fun load(): ReportPersisted
    fun save(state: ReportPersisted)
}

/**
 * Consent and pulse state live in their own file, never in the user's settings store.
 * A malformed line is ignored rather than making the reporter fail.
 */
class PrefsReportStore(context: Context) : ReportStateStore {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun load(): ReportPersisted = ReportPersisted(
        consent = when (prefs.getString(KEY_CONSENT, null)) {
            "yes" -> ConsentState.YES
            "no" -> ConsentState.NO
            else -> ConsentState.UNANSWERED
        },
        ledger = ReportLedgerState(
            sent = decodeList(prefs.getString(KEY_SENT, ""), ReportLedger.MAX_SENT),
            counts = decodeCounts(prefs.getString(KEY_COUNTS, "").orEmpty()),
            pending = decodePending(prefs.getString(KEY_PENDING, "").orEmpty()),
            day = prefs.getLong(KEY_DAY, 0L),
            sendsToday = prefs.getInt(KEY_SENDS, 0).coerceAtLeast(0),
            overflow = prefs.getInt(KEY_OVERFLOW, 0).coerceAtLeast(0),
        ),
        lastReportAt = prefs.getLong(KEY_LAST, 0L).takeIf { it > 0L },
        lastTicket = prefs.getString(KEY_TICKET, "").orEmpty(),
        hookSignal = hookSignal(),
        firstPulseIdentities = decodeList(
            prefs.getString(KEY_FIRST_IDENTITIES, ""),
            ReportLedger.MAX_FIRST_IDENTITIES,
        ),
    )

    private fun hookSignal(): HookSignal? {
        val pid = prefs.getInt(KEY_HOOK_PID, 0)
        val startedAt = prefs.getLong(KEY_HOOK_STARTED, 0L)
        return if (pid > 0 && startedAt > 0L) HookSignal(pid, startedAt) else null
    }

    override fun save(state: ReportPersisted) {
        val editor = prefs.edit()
            .putString(KEY_SENT, state.ledger.sent.joinToString("\n"))
            .putString(KEY_COUNTS, encodeCounts(state.ledger.counts))
            .putString(KEY_PENDING, encodePending(state.ledger.pending))
            .putLong(KEY_DAY, state.ledger.day)
            .putInt(KEY_SENDS, state.ledger.sendsToday)
            .putInt(KEY_OVERFLOW, state.ledger.overflow)
            .putString(KEY_TICKET, state.lastTicket)
            .putString(
                KEY_FIRST_IDENTITIES,
                state.firstPulseIdentities.takeLast(ReportLedger.MAX_FIRST_IDENTITIES)
                    .joinToString("\n"),
            )
        val signal = state.hookSignal
        if (signal != null) {
            editor.putInt(KEY_HOOK_PID, signal.pid)
                .putLong(KEY_HOOK_STARTED, signal.startedAtMs)
        } else {
            editor.remove(KEY_HOOK_PID).remove(KEY_HOOK_STARTED)
        }
        // The 4.1.0 boolean flag cannot name an identity; the identity list replaces it.
        editor.remove(KEY_LEGACY_FIRST_DONE)
        state.lastReportAt?.let { editor.putLong(KEY_LAST, it) } ?: editor.remove(KEY_LAST)
        when (state.consent) {
            ConsentState.YES -> editor.putString(KEY_CONSENT, "yes")
            ConsentState.NO -> editor.putString(KEY_CONSENT, "no")
            ConsentState.UNANSWERED -> editor.remove(KEY_CONSENT)
        }
        editor.apply()
    }

    private fun decodeList(raw: String?, cap: Int): List<String> =
        raw.orEmpty().lineSequence().map { it.trim() }.filter { it.isNotEmpty() }
            .toList().takeLast(cap)

    private fun decodeCounts(raw: String): Map<String, Int> {
        val out = LinkedHashMap<String, Int>()
        raw.lineSequence().forEach { line ->
            val at = line.lastIndexOf('\t')
            if (at <= 0) return@forEach
            val count = line.substring(at + 1).toIntOrNull()?.takeIf { it > 0 } ?: return@forEach
            out[line.substring(0, at)] = count
            while (out.size > ReportLedger.MAX_QUEUE) out.remove(out.keys.first())
        }
        return out
    }

    private fun decodePending(raw: String): List<PendingReport> {
        val out = ArrayList<PendingReport>()
        raw.lineSequence().forEach { line ->
            val at = line.lastIndexOf('\t')
            if (at <= 0) return@forEach
            val count = line.substring(at + 1).toIntOrNull()?.takeIf { it > 0 } ?: 1
            out += PendingReport(line.substring(0, at), count)
            if (out.size > ReportLedger.MAX_QUEUE) out.removeAt(0)
        }
        return out
    }

    private fun encodeCounts(counts: Map<String, Int>): String =
        counts.entries.joinToString("\n") { "${it.key}\t${it.value}" }

    private fun encodePending(pending: List<PendingReport>): String =
        pending.joinToString("\n") { "${it.fingerprint}\t${it.count}" }

    private companion object {
        const val PREFS = "ae_report"
        const val KEY_CONSENT = "consent"
        const val KEY_SENT = "sent"
        const val KEY_COUNTS = "counts"
        const val KEY_PENDING = "pending"
        const val KEY_DAY = "day"
        const val KEY_SENDS = "sends_today"
        const val KEY_OVERFLOW = "overflow"
        const val KEY_LAST = "last_report_at"
        const val KEY_TICKET = "last_ticket"
        const val KEY_HOOK_PID = "hook_pid"
        const val KEY_HOOK_STARTED = "hook_started_at"
        const val KEY_FIRST_IDENTITIES = "first_pulse_identities"
        const val KEY_LEGACY_FIRST_DONE = "first_pulse_done"
    }
}
