package io.github.kvmy666.autoexpand.hook.notif.fake

/**
 * Minimal stand-in for `GroupExpansionManagerImpl` plus the shape of a `NotificationEntry`.
 *
 * Live source for every line cited below:
 * `/tmp/kilo/sysui-live-jadx/sources/com/android/systemui/statusbar/notification/collection/render/GroupExpansionManagerImpl.java`
 * (referred to as `GEM`):
 *  - GEM:102 `public final void setGroupExpanded(NotificationEntry notificationEntry, boolean z) {`
 *  - GEM:105 `if (groupSummary == null && z) {`
 *  - GEM:107 `this.mExpandedGroups.remove(notificationEntry);`
 *  - GEM:121 `if (z ? this.mExpandedGroups.add(groupSummary) : this.mExpandedGroups.remove(groupSummary)) {`
 *  - GEM:71  `public final void collapseGroups() {`
 *  - GEM:98  `public final boolean isGroupExpanded(NotificationEntry notificationEntry) {`
 *  - GEM:99  `return this.mExpandedGroups.contains( ...getGroupSummary(notificationEntry));`
 *
 * `mExpandedGroups` holds **summaries**, not children: `setGroupExpanded(child, true)` adds the
 * group's summary, and `isGroupExpanded(anything)` resolves through that summary.
 *
 * A [FakeEntry] whose group has no registered summary is the live "groupSummary is null" case:
 * expanding it is refused and its own entry is removed (GEM:105-108), never added.
 *
 * Not modelled: the one-attached-child collapse guard at GEM:110-113. The tests here never rely
 * on it, and adding it would need a children container the fake does not have.
 */
data class FakeEntry(
    val key: String,
    /**
     * Key of the group summary this entry belongs to. A summary names itself; a child names its
     * parent summary; `null` means "no group / summary not attached".
     */
    val summaryKey: String? = null,
    /** Mirrors `GroupMembershipManagerImpl.isGroupSummary(entry)`. */
    val isSummary: Boolean = false,
    /**
     * `StatusBarNotification.getPackageName()`.
     *
     * Added for the R2 engine model: the engine reads package/group/`when` off the SBN, not off
     * the row, so a test-only replay needs them on the entry that identifies the notification.
     * Defaults keep every B1 fixture source-compatible.
     */
    val pkg: String? = null,
    /** `StatusBarNotification.getGroupKey()`; `null` for a standalone notification. */
    val groupKey: String? = null,
    /** `Notification.when`; 0 is the live "not set" value the engine falls back from. */
    val whenMillis: Long = 0L,
    /** `StatusBarNotification.getPostTime()` — the fallback when `when` is 0. */
    val postTime: Long = 0L,
)

class FakeGroupManager {

    /** Summaries currently attached to the pipeline, keyed by notification key. */
    private val summaries = LinkedHashMap<String, FakeEntry>()

    /** The live `mExpandedGroups`, holding summary entries. */
    val expandedGroups = LinkedHashSet<FakeEntry>()

    /** Models a summary that exists in the list. Without it, group expansion is refused. */
    fun registerSummary(entry: FakeEntry) {
        summaries[entry.key] = entry
    }

    /** Mirrors `GroupMembershipManagerImpl.getGroupSummary(entry)`. */
    fun summaryOf(entry: FakeEntry): FakeEntry? = entry.summaryKey?.let { summaries[it] }

    /** GEM:102-127. */
    fun setGroupExpanded(entry: FakeEntry, z: Boolean) {
        val summary = summaryOf(entry)
        if (summary == null) {
            // GEM:105-108: there is nothing to expand; do not keep a phantom group open.
            if (z) {
                expandedGroups.remove(entry)
                return
            }
            // Collapse with no summary: only a parentless entry is its own removable target
            // (GEM:114-121); a child with an unattached summary removes nothing.
            if (entry.summaryKey == null) expandedGroups.remove(entry)
            return
        }
        // GEM:121: `mExpandedGroups` always holds the summary.
        if (z) expandedGroups.add(summary) else expandedGroups.remove(summary)
    }

    /** GEM:98-100. */
    fun isGroupExpanded(entry: FakeEntry): Boolean =
        expandedGroups.contains(summaryOf(entry))

    /** GEM:71-80: bulk reset on shade close. */
    fun collapseGroups() {
        for (entry in expandedGroups.toList()) setGroupExpanded(entry, false)
    }
}
