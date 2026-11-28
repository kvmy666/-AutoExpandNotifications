package io.github.kvmy666.autoexpand.hook.notif.core

/**
 * One heads-up lifecycle per notification key.
 *
 * The old engine kept a single process-global `hudKey`, which is why a second banner could end
 * the first one's bookkeeping. Here each key owns its own record; the adapter only ever asks
 * about the key it is executing for.
 *
 * States follow the live `HeadsUpManagerImpl.showNotification(NotificationEntry, boolean)` /
 * `setHeadsUp(boolean)` sequence:
 *  - [HudPhase.OFFERED] — the HUD manager was offered this entry (or a substitute);
 *  - [HudPhase.SHOWN] — `setHeadsUp(true)` reached the row;
 *  - [HudPhase.ENDED] — `setHeadsUp(false)` or `HudEnd`.
 *
 * [expandedByUs] records that the core invoked the row's own arrow listener while pinned (the
 * 0 ms expansion). [clearedPinned] records that the core already cleared `mExpandedWhenPinned`
 * before the unpin, so the value is never cleared twice.
 */
enum class HudPhase { OFFERED, SHOWN, ENDED }

class HudLifecycle(
    val key: String,
    var pkg: String?,
    var groupKey: String?,
    var whenMillis: Long,
    var phase: HudPhase = HudPhase.OFFERED,
    var expandedByUs: Boolean = false,
    var clearedPinned: Boolean = false,
) {
    val isActive: Boolean get() = phase == HudPhase.OFFERED || phase == HudPhase.SHOWN

    fun markShown() {
        if (phase == HudPhase.OFFERED) phase = HudPhase.SHOWN
    }

    fun end() {
        phase = HudPhase.ENDED
    }
}

/**
 * Bounded registry of [HudLifecycle] objects. No global slot: [anyActive] is only used by the
 * group/child defer gates, everything else goes through the exact key.
 */
class HudLifecycles(private val maxEntries: Int = RowState.MAX_ENTRIES) {

    private val byKey = object : LinkedHashMap<String, HudLifecycle>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, HudLifecycle>?): Boolean =
            size > maxEntries
    }

    fun get(key: String): HudLifecycle? = byKey[key]

    fun isActive(key: String): Boolean = byKey[key]?.isActive == true

    fun anyActive(): Boolean = byKey.values.any { it.isActive }

    /**
     * Starts (or refreshes) the lifecycle for [key]. An ended record is reused as a fresh
     * offer, which keeps repeated HUDs of the same notification from creating unbounded entries.
     */
    fun offer(
        key: String,
        pkg: String?,
        groupKey: String?,
        whenMillis: Long,
        phase: HudPhase = HudPhase.OFFERED,
    ): HudLifecycle {
        val existing = byKey[key]
        if (existing == null) {
            return HudLifecycle(
                key = key,
                pkg = pkg,
                groupKey = groupKey,
                whenMillis = whenMillis,
                phase = phase,
            ).also { byKey[key] = it }
        }
        existing.pkg = pkg
        existing.groupKey = groupKey
        existing.whenMillis = whenMillis
        if (!existing.isActive) {
            existing.phase = phase
            existing.expandedByUs = false
            existing.clearedPinned = false
        } else if (phase == HudPhase.SHOWN) {
            existing.markShown()
        }
        return existing
    }

    fun end(key: String) {
        byKey[key]?.end()
    }

    fun remove(key: String) {
        byKey.remove(key)
    }

    fun clear() {
        byKey.clear()
    }
}
