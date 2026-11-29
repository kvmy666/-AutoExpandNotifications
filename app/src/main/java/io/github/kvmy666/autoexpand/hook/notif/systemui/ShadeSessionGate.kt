package io.github.kvmy666.autoexpand.hook.notif.systemui

/**
 * Coalesces the per-frame `NotificationStackScrollLayout.setIsExpanded(true)` stream into one
 * session-start scan per shade open.
 *
 * PERF1 measured 110-121 `setIsExpanded(true)` calls per open (one per animation frame), and the
 * engine ran `summaries()` on every one. The first call already opens every eligible summary and
 * marks it opened for the session; later frames repeat the same scan with no new write. The close
 * signal (`setIsExpanded(false)` or `collapseGroups`) re-arms the gate for the next open.
 *
 * Not thread-safe by design: both SystemUI call sites run on the main thread.
 */
internal class ShadeSessionGate {

    private var scanned = false

    /** True exactly once per shade open; the caller then sends `SessionStart`. */
    fun onExpanded(expanded: Boolean): Boolean {
        if (!expanded) {
            scanned = false
            return false
        }
        if (scanned) return false
        scanned = true
        return true
    }

    /** A shade close (`collapseGroups`) re-arms the gate even if `setIsExpanded(false)` is absent. */
    fun onShadeClosed() {
        scanned = false
    }
}
