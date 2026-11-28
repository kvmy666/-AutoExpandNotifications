package io.github.kvmy666.autoexpand.hook.notif

/**
 * Bounded per-(label, key) log throttle for the hottest hook paths.
 *
 * The first line of a state is kept; repeats of the same state only bump a counter that is
 * reported on the next state line as `suppressed`. States are keyed by label + key, so one noisy
 * row cannot silence another. At [maxEntries] the oldest inserted entry is evicted, keeping the
 * module's memory flat under a flood of distinct keys.
 */
class HotPathLog(maxEntries: Int = 512) {

    data class Decision(val log: Boolean, val suppressed: Int)

    private val max = if (maxEntries > 0) maxEntries else 1
    private val lock = Any()
    private val states = LinkedHashMap<String, Entry>()

    private class Entry(var state: String, var suppressed: Int)

    fun shouldLog(label: String, key: String, state: String): Decision = synchronized(lock) {
        val id = "$label\u0000$key"
        val existing = states[id]
        if (existing != null) {
            if (existing.state == state) {
                existing.suppressed++
                return Decision(false, 0)
            }
            val suppressed = existing.suppressed
            existing.state = state
            existing.suppressed = 0
            return Decision(true, suppressed)
        }
        if (states.size >= max) {
            val oldest = states.keys.iterator()
            if (oldest.hasNext()) {
                oldest.next()
                oldest.remove()
            }
        }
        states[id] = Entry(state, 0)
        Decision(true, 0)
    }
}
