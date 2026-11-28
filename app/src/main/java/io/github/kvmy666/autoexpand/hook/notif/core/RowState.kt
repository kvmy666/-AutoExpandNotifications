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
    }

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
