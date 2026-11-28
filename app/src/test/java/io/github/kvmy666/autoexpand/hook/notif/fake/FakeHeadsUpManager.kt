package io.github.kvmy666.autoexpand.hook.notif.fake

/**
 * Minimal `HeadsUpManagerImpl` model: the entry lifecycle and the one write the expand path
 * depends on — cancelling auto-removal when the banner is marked expanded.
 *
 * Live source:
 * `/tmp/kilo/sysui-live-jadx/sources/com/android/systemui/statusbar/notification/headsup/HeadsUpManagerImpl.java`
 * (referred to as `HUD`):
 *  - HUD:1179 `public final void showNotification(NotificationEntry notificationEntry, boolean z) {`
 *  - HUD:1299 `public final void setExpanded(NotificationEntry notificationEntry, boolean z) {`
 *  - HUD:1301 `if (headsUpEntry == null || !notificationEntry.isRowPinned()) { return; }`
 *  - HUD:1304 `headsUpEntry.setExpanded(z);`
 *  - HUD:281 `cancelAutoRemovalCallbacks("setExpanded(true)");`
 *  - HUD:863-866 `onEntryAdded(HeadsUpEntry …) { … notificationEntry.setHeadsUp(true); … }`
 *
 * The pinned guard at HUD:1301 is modelled as "an entry must have been shown"; the fake has no
 * row object to ask about pinning. That is enough for the FK-HUD-SETEXPANDED transition.
 */
class FakeHeadsUpManager {

    class HeadsUpEntry(val key: String) {
        var expanded: Boolean = false
        var autoRemovalCancelled: Boolean = false
    }

    private val entries = LinkedHashMap<String, HeadsUpEntry>()

    val showCalls = mutableListOf<String>()
    val expandCalls = mutableListOf<Pair<String, Boolean>>()
    val autoRemovals = mutableListOf<String>()

    /** HUD:1179-1185. */
    fun showNotification(entry: FakeEntry): HeadsUpEntry {
        showCalls += entry.key
        return entries.getOrPut(entry.key) { HeadsUpEntry(entry.key) }
    }

    /** HUD:863-874 — the Android 15/16 entry point used when `showNotification` is absent. */
    fun onEntryAdded(entry: FakeEntry): HeadsUpEntry = showNotification(entry)

    /** HUD:1299-1305. Returns false when the entry is unknown (the live null guard). */
    fun setExpanded(entry: FakeEntry, z: Boolean): Boolean {
        expandCalls += entry.key to z
        val headsUpEntry = entries[entry.key] ?: return false
        if (headsUpEntry.expanded == z) return true
        headsUpEntry.expanded = z
        if (z) {
            // HUD:281 — setExpanded(true) is what cancels the default removal timer.
            headsUpEntry.autoRemovalCancelled = true
        } else {
            // HUD:283 — collapsing re-arms the normal removal path.
            headsUpEntry.autoRemovalCancelled = false
        }
        return true
    }

    /** Simulates the default timer firing: removes the first entry whose removal is not cancelled. */
    fun autoRemove(): String? {
        val target = entries.values.firstOrNull { !it.autoRemovalCancelled } ?: return null
        entries.remove(target.key)
        autoRemovals += target.key
        return target.key
    }

    fun isExpanded(key: String): Boolean = entries[key]?.expanded == true

    fun isAutoRemovalCancelled(key: String): Boolean =
        entries[key]?.autoRemovalCancelled == true

    fun contains(key: String): Boolean = entries.containsKey(key)
}
