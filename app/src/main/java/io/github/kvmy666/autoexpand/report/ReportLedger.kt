package io.github.kvmy666.autoexpand.report

/**
 * Dedup + daily cap for automatic reports.
 *
 * A fingerprint is `hash(kind|version|model)`; a repeat increments a counter instead of sending a
 * second ZIP. The cap is checked only for automatic sends; a manual report bypasses both the ledger
 * and the cap because the user asked for it. Every bound is explicit and tested.
 */
data class PendingReport(val fingerprint: String, val count: Int = 1)

data class ReportLedgerState(
    val sent: List<String> = emptyList(),
    val counts: Map<String, Int> = emptyMap(),
    val pending: List<PendingReport> = emptyList(),
    val day: Long = 0L,
    val sendsToday: Int = 0,
    val overflow: Int = 0,
)

object ReportLedger {

    const val DAY_MS = 24L * 60L * 60L * 1000L
    const val MAX_SENDS_PER_DAY = 3
    const val MAX_QUEUE = 50
    const val MAX_SENT = 200

    /** First-pulse identities kept across version/model/SystemUI changes; oldest is dropped. */
    const val MAX_FIRST_IDENTITIES = 8

    fun dayOf(nowMs: Long): Long = Math.floorDiv(nowMs, DAY_MS)

    fun fingerprint(kind: String, version: String, model: String): String =
        io.github.kvmy666.autoexpand.hook.notif.diag.DiagKey.hashOf("$kind|$version|$model") +
            "-" + kind.take(24)

    fun rollDay(state: ReportLedgerState, day: Long): ReportLedgerState =
        if (state.day == day) state else state.copy(day = day, sendsToday = 0)

    fun sight(state: ReportLedgerState, fingerprint: String): ReportLedgerState {
        if (state.sent.contains(fingerprint)) {
            val counts = LinkedHashMap(state.counts)
            counts[fingerprint] = (counts[fingerprint] ?: 0) + 1
            var overflow = state.overflow
            while (counts.size > MAX_QUEUE) {
                val oldest = counts.keys.first()
                counts.remove(oldest)
                overflow += 1
            }
            return state.copy(counts = counts, overflow = overflow)
        }
        val existing = state.pending.indexOfFirst { it.fingerprint == fingerprint }
        val pending = if (existing >= 0) {
            state.pending.toMutableList().also {
                it[existing] = it[existing].copy(count = it[existing].count + 1)
            }
        } else {
            state.pending + PendingReport(fingerprint)
        }
        if (pending.size <= MAX_QUEUE) return state.copy(pending = pending)
        val drop = pending.size - MAX_QUEUE
        return state.copy(pending = pending.drop(drop), overflow = state.overflow + drop)
    }

    fun canSendAuto(state: ReportLedgerState, maxPerDay: Int = MAX_SENDS_PER_DAY): Boolean =
        state.sendsToday < maxPerDay

    fun noteSent(
        state: ReportLedgerState,
        fingerprints: List<String>,
        countsDelivered: Map<String, Int> = emptyMap(),
    ): ReportLedgerState {
        val sent = (state.sent + fingerprints).distinct().takeLast(MAX_SENT)
        return state.copy(
            sent = sent,
            pending = state.pending.filterNot { it.fingerprint in fingerprints },
            counts = state.counts - countsDelivered.keys,
            sendsToday = state.sendsToday + 1,
        )
    }

    fun queueOverflow(state: ReportLedgerState): ReportLedgerState = state.copy(overflow = 0)
}
