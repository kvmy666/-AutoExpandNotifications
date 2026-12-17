package io.github.kvmy666.autoexpand.hook.notif.core

/**
 * Per-notification and per-scope bookkeeping for [ExpandEngine].
 *
 * It replaces the old engine's process-global slots with data that is explicitly keyed:
 *  - newest-by-`Notification.when` is kept per scope (package + raw `getGroupKey()`), never in
 *    one global slot, so two apps cannot promote each other;
 *  - group collapse memory is keyed by the summary key (`GroupExpansionManagerImpl` holds
 *    summaries, `mExpandedGroups`);
 *  - `childCollapseDone` is per child key;
 *  - `newContentPending` is per summary key, so a summary render alone never reopens a group;
 *  - `lsAllowed` is the lock-screen token (`isExpanded(boolean)` argument rewrite) per key.
 *
 * All maps are bounded (<= [maxEntries]) so a long-lived SystemUI process cannot grow them
 * without limit. No timers, no threads: every mutation is synchronous.
 */
class RowState(private val maxEntries: Int = MAX_ENTRIES) {

    data class Newest(val key: String, val whenMillis: Long)

    private class KeyInfo(
        val key: String,
        var pkg: String?,
        var groupKey: String?,
        var whenMillis: Long,
        var childCollapsed: Boolean = false,
        var lsAllowed: Boolean = false,
    )

    private val rows = object : LinkedHashMap<String, KeyInfo>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, KeyInfo>?): Boolean =
            size > maxEntries
    }

    private val newestByScope = object : LinkedHashMap<String, Newest>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Newest>?): Boolean =
            size > maxEntries
    }

    private val pendingSummaries = object : LinkedHashMap<String, Boolean>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean =
            size > maxEntries
    }

    private val collapsedGroups = object : LinkedHashMap<String, Boolean>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean =
            size > maxEntries
    }

    /**
     * key -> `when` of the newest message that already had its heads-up. A message is its key plus
     * its `when`; it alerts at most once. Deliberately kept across cancel: apps cancel and re-post
     * the same message, and SystemUI may re-route that alert to another row of the group (GRP3).
     */
    private val alertedWhen = object : LinkedHashMap<String, Long>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean =
            size > maxEntries
    }

    /**
     * One surface session spans the time the shade is open. `collapseGroups`/keyguard-on end it
     * and the next summary trigger (or keyguard-off) begins a new one. Within a session the
     * GROUP setter may fire at most once per summary.
     */
    private var sessionOpen = true

    private val openedThisSession = object : LinkedHashMap<String, Boolean>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean =
            size > maxEntries
    }

    /** Last observed keyguard state; null means no real transition has been seen yet. */
    private var keyguardState: Boolean? = null

    /**
     * Records/refreshes a key. Returns true when this key was not seen before, which is the
     * `Attach` "never posted/seen, so treat it as new content once" case.
     */
    fun note(snapshot: RowSnapshot): Boolean {
        val existing = rows[snapshot.key]
        if (existing == null) {
            rows[snapshot.key] = KeyInfo(
                key = snapshot.key,
                pkg = snapshot.pkg,
                groupKey = snapshot.groupKey,
                whenMillis = snapshot.whenMillis,
            )
            return true
        }
        existing.pkg = snapshot.pkg
        existing.groupKey = snapshot.groupKey
        existing.whenMillis = snapshot.whenMillis
        return false
    }

    /**
     * Monotonic newest update for one scope.
     *
     * A different key is only promoted by a strictly newer `Notification.when`; an equal `when`
     * keeps the incumbent (notification order is not content order). The same key is refreshed
     * with `>=` so a repost with the same timestamp still updates the slot.
     */
    fun refreshNewest(pkg: String?, groupKey: String?, key: String, whenMillis: Long) {
        val scope = scopeOf(pkg, groupKey)
        val current = newestByScope[scope]
        val promote = current == null ||
            (current.key == key && whenMillis >= current.whenMillis) ||
            (current.key != key && whenMillis > current.whenMillis)
        if (promote) newestByScope[scope] = Newest(key, whenMillis)
    }

    fun newest(scope: String): Newest? = newestByScope[scope]

    fun newest(pkg: String?, groupKey: String?): Newest? = newest(scopeOf(pkg, groupKey))

    fun isNewest(pkg: String?, groupKey: String?, key: String): Boolean =
        newest(pkg, groupKey)?.key == key

    fun hasNewest(pkg: String?, groupKey: String?): Boolean = newest(pkg, groupKey) != null

    fun setPendingNewContent(summaryKey: String) {
        pendingSummaries[summaryKey] = true
    }

    fun clearPendingNewContent(summaryKey: String) {
        pendingSummaries.remove(summaryKey)
    }

    fun hasPendingNewContent(summaryKey: String): Boolean =
        pendingSummaries.containsKey(summaryKey)

    fun setGroupCollapsedByUser(summaryKey: String, collapsed: Boolean) {
        if (collapsed) collapsedGroups[summaryKey] = true else collapsedGroups.remove(summaryKey)
    }

    fun isGroupCollapsedByUser(summaryKey: String): Boolean =
        collapsedGroups.containsKey(summaryKey)

    fun clearGroupCollapsedByUser(summaryKey: String) {
        collapsedGroups.remove(summaryKey)
    }

    fun startSession() {
        sessionOpen = true
        openedThisSession.clear()
    }

    /**
     * Opens a fresh session only when none is open. Returns true when this call started one, so
     * the proxy session-start event is idempotent with the lazy row triggers.
     */
    fun beginSession(): Boolean {
        if (sessionOpen) return false
        startSession()
        return true
    }

    fun endSession() {
        sessionOpen = false
        openedThisSession.clear()
    }

    fun isSessionOpen(): Boolean = sessionOpen

    fun wasOpenedThisSession(key: String): Boolean = openedThisSession.containsKey(key)

    fun markOpenedThisSession(key: String) {
        openedThisSession[key] = true
    }

    fun allowGroupOpenAgain(key: String) {
        openedThisSession.remove(key)
    }

    /**
     * Applies a keyguard change only when it is a real transition. Returns whether the session
     * changed: keyguard on ends the session, keyguard off starts a fresh one.
     */
    fun noteKeyguard(on: Boolean): Boolean {
        if (keyguardState == on) return false
        keyguardState = on
        if (on) endSession() else startSession()
        return true
    }

    fun markChildCollapsed(key: String) {
        info(key).childCollapsed = true
    }

    fun wasChildCollapsed(key: String): Boolean = rows[key]?.childCollapsed == true

    fun clearChildCollapsed(key: String) {
        rows[key]?.childCollapsed = false
    }

    fun setLsAllowed(key: String, allowed: Boolean) {
        info(key).lsAllowed = allowed
    }

    fun isLsAllowed(key: String): Boolean = rows[key]?.lsAllowed == true

    /** Test/debug hook only; the production engine never clears the whole store. */
    fun clear() {
        rows.clear()
        newestByScope.clear()
        pendingSummaries.clear()
        collapsedGroups.clear()
        alertedWhen.clear()
        sessionOpen = true
        openedThisSession.clear()
        keyguardState = null
    }

    fun markAlerted(key: String, whenMillis: Long) {
        val previous = alertedWhen[key]
        if (previous == null || whenMillis > previous) alertedWhen[key] = whenMillis
    }

    /** True when the message [key]@[whenMillis] (or a newer one of the same key) already alerted. */
    fun wasAlerted(key: String, whenMillis: Long): Boolean =
        alertedWhen[key]?.let { whenMillis <= it } == true

    private fun info(key: String): KeyInfo = rows.getOrPut(key) {
        KeyInfo(key = key, pkg = null, groupKey = null, whenMillis = 0L)
    }

    companion object {
        const val MAX_ENTRIES = 256

        /**
         * Scope identity: package + raw `getGroupKey()`. A null group key is scoped by package
         * alone, so standalone notifications never share a newest slot across apps.
         */
        fun scopeOf(pkg: String?, groupKey: String?): String =
            "${pkg ?: ""}\u0000${groupKey ?: ""}"
    }
}
