package io.github.kvmy666.autoexpand.hook.notif.diag

/**
 * Bounded, thread-safe counters for what the engine did.
 *
 * These are the numbers a report needs to answer "did the write happen?" without replaying a log:
 * every write is applied, skipped with a stable reason, or failed with an exception class. The
 * decision ring keeps the last [DecisionRing.CAPACITY] engine answers so a self-test can compare a
 * before/after dump instead of parsing free text.
 *
 * Nothing here allocates on a hot path beyond one map entry, and every structure is bounded.
 */
data class CounterRow(
    val surface: String,
    val property: String,
    val applied: Int,
    val skipped: Int,
    val failed: Int,
    val reasons: Map<String, Int>,
)

data class DecisionRow(
    val seq: Long,
    val atMs: Long,
    val label: String,
    val decision: String,
    val reason: String,
    val pkg: String,
    val hash: String,
)

private class CounterCell {
    var applied = 0
    var skipped = 0
    var failed = 0
    val reasons = LinkedHashMap<String, Int>()
}

class DiagCounterStore(private val maxReasons: Int = 12) {

    private val lock = Any()
    private val cells = LinkedHashMap<String, CounterCell>()

    fun applied(surface: String, property: String) = mutate(surface, property) { it.applied++ }

    fun skipped(surface: String, property: String, reason: String) =
        mutate(surface, property) {
            it.skipped++
            bumpReason(it, reason.ifBlank { "unspecified" })
        }

    fun failed(surface: String, property: String, reason: String) =
        mutate(surface, property) {
            it.failed++
            bumpReason(it, reason.ifBlank { "unknown" })
        }

    fun snapshot(): List<CounterRow> = synchronized(lock) {
        cells.map { (key, cell) ->
            val at = key.indexOf('\u0000')
            val surface = if (at >= 0) key.substring(0, at) else key
            val property = if (at >= 0) key.substring(at + 1) else ""
            CounterRow(surface, property, cell.applied, cell.skipped, cell.failed,
                LinkedHashMap(cell.reasons))
        }
    }

    fun reset() = synchronized(lock) { cells.clear() }

    private fun mutate(surface: String, property: String, block: (CounterCell) -> Unit) {
        synchronized(lock) {
            val cell = cells.getOrPut("$surface\u0000$property") { CounterCell() }
            block(cell)
        }
    }

    private fun bumpReason(cell: CounterCell, reason: String) {
        val next = (cell.reasons[reason] ?: 0) + 1
        cell.reasons[reason] = next
        // Keep the map bounded; the least frequent reason is the safest to collapse.
        if (cell.reasons.size > maxReasons) {
            val drop = cell.reasons.entries.minByOrNull { it.value }?.key
            if (drop != null && drop != reason) cell.reasons.remove(drop)
        }
    }
}

class DecisionRing(val capacity: Int = 60) {

    private val lock = Any()
    private val rows = ArrayDeque<DecisionRow>()
    private var nextSeq = 1L

    fun add(label: String, decision: String, reason: String, key: String, atMs: Long): DecisionRow =
        synchronized(lock) {
            val row = DecisionRow(
                seq = nextSeq++,
                atMs = atMs,
                label = label,
                decision = decision,
                reason = reason,
                pkg = DiagKey.pkgOf(key),
                hash = DiagKey.hashOf(key),
            )
            rows.addLast(row)
            while (rows.size > capacity) rows.removeFirst()
            row
        }

    fun snapshot(): List<DecisionRow> = synchronized(lock) { rows.toList() }

    fun lastSeq(): Long = synchronized(lock) { rows.lastOrNull()?.seq ?: 0L }

    fun reset() = synchronized(lock) {
        rows.clear()
        nextSeq = 1L
    }
}

/**
 * The process-wide recorder. The adapter counts each executed write; the hook layer records each
 * engine answer once. Both are reset only by tests.
 */
object DiagRecorder {
    val counters = DiagCounterStore()
    val decisions = DecisionRing()

    fun applied(surface: String, property: String) = counters.applied(surface, property)

    fun skipped(surface: String, property: String, reason: String) =
        counters.skipped(surface, property, reason)

    fun failed(surface: String, property: String, reason: String) =
        counters.failed(surface, property, reason)

    fun decision(label: String, decision: String, reason: String, key: String, atMs: Long) {
        decisions.add(label, decision, reason, key, atMs)
    }

    fun countersSnapshot(): List<CounterRow> = counters.snapshot()

    fun decisionSnapshot(): List<DecisionRow> = decisions.snapshot()

    fun resetForTest() {
        counters.reset()
        decisions.reset()
    }
}
