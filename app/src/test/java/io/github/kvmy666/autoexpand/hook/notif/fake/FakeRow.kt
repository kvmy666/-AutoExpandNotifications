package io.github.kvmy666.autoexpand.hook.notif.fake

/**
 * Single-row model of `ExpandableNotificationRow`, limited to the state transitions Engine 2
 * and its tests read.
 *
 * Live source for every line cited below:
 * `/tmp/kilo/sysui-live-jadx/sources/com/android/systemui/statusbar/notification/row/ExpandableNotificationRow.java`
 * (referred to as `ROW`).
 *
 * The fake intentionally has no Android types: the real row is a `View`, but every fact under
 * test is a boolean/height read or a write to one of those booleans.
 */
enum class FakePinnedStatus(val isPinned: Boolean) {
    NotPinned(false),
    PinnedByUser(true),
    PinnedBySystem(true),
}

class FakeRow(
    val key: String,
    val pkg: String? = null,
    val groupKey: String? = null,
    val entry: FakeEntry = FakeEntry(key),
    private val groupManager: FakeGroupManager = FakeGroupManager(),
    private val presenter: FakePresenter? = null,
) {

    // ── row fields ───────────────────────────────────────────────────────────
    var onKeyguard: Boolean = false
    var shouldShowPublic: Boolean = false
    var isSummaryWithChildren: Boolean = false
    /** `GroupMembershipManagerImpl.isGroupSummary(entry)` — what the arrow branches on. */
    var isGroupSummary: Boolean = false
    /** `mNotificationParent != null` (ROW:1492). */
    var childInGroup: Boolean = false
    var isMinimized: Boolean = false
    /** `mChildrenContainer.showingAsLowPriority()`. */
    var childrenContainerShowingAsLowPriority: Boolean = false
    var expandable: Boolean = true
    var enableNonGroupedNotificationExpand: Boolean = true
    /** The view's real `mExpandClickListener` exists. */
    var arrowPresent: Boolean = true

    // `@set:JvmName` keeps the live field name readable in Kotlin (`row.isSystemExpanded`)
    // while avoiding a JVM clash with the live setter `setSystemExpanded(boolean)` below.
    @set:JvmName("setSystemExpandedField")
    var isSystemExpanded: Boolean = false
    var isSystemChildExpanded: Boolean = false
    @set:JvmName("setUserExpandedField")
    var userExpanded: Boolean = false
    var hasUserChangedExpansion: Boolean = false
    var expandedWhenPinned: Boolean = false
    var isHeadsUp: Boolean = false
        private set
    var isPinned: Boolean = false
        private set

    /** `mPrivateLayout.mIsHeadsUp` — set by the row's `setHeadsUp`. */
    var contentHeadsUp: Boolean = false
        private set

    // ── heights ──────────────────────────────────────────────────────────────
    var collapsedHeight: Int = 169
    var headsUpHeight: Int = 255
    var expandHeight: Int = 549
    var childrenHeight: Int = 400
    var actualHeight: Int = 0
    var intrinsicHeightPx: Int = 0

    var heightNotificationCount: Int = 0
        private set
    var lastHeightNotifyAnimated: Boolean = false
        private set
    var groupOverflowUpdates: Int = 0
        private set

    /**
     * ROW:1515-1536.
     *
     *  - ROW:1518 `if (shouldShowPublic()) {` → redaction always reads collapsed.
     *  - ROW:1521 `if (zIsOnOrGoingKeyguard && !z) {` → the keyguard gate the v2 engine rewrites.
     *  - ROW:1524 `if ((this.mHasUserChangedExpansion || (!this.mIsSystemExpanded && !this.mIsSystemChildExpanded)) && !this.mUserExpanded) {`
     */
    fun isExpanded(allowOnKeyguard: Boolean): Boolean {
        if (shouldShowPublic) return false
        if (onKeyguard && !allowOnKeyguard) return false
        val collapsedByFlags =
            (hasUserChangedExpansion || (!isSystemExpanded && !isSystemChildExpanded)) && !userExpanded
        return !collapsedByFlags
    }

    /**
     * ROW:3784-3801.
     *
     *  - ROW:3785 `if (this.mIsSummaryWithChildren && !shouldShowPublic() && z2 && !this.mChildrenContainer.showingAsLowPriority()) {`
     *  - ROW:3787 `((GroupExpansionManagerImpl) this.mGroupExpansionManager).setGroupExpanded(getEntryLegacy(), z);`
     *  - ROW:3793-3794 `this.mHasUserChangedExpansion = true; this.mUserExpanded = z;`
     *
     * The group branch returns before either field is written, which is why the group path needs
     * its own collapse memory in `RowStateStore`.
     */
    fun setUserExpanded(z: Boolean, fromUser: Boolean) {
        if (isSummaryWithChildren && !shouldShowPublic && fromUser &&
            !childrenContainerShowingAsLowPriority
        ) {
            groupManager.setGroupExpanded(entry, z)
            return
        }
        if (!z || expandable) {
            val wasExpanded = isExpanded(false)
            hasUserChangedExpansion = true
            userExpanded = z
            if (wasExpanded || !isExpanded(false) || actualHeight == intrinsicHeightPx) return
            notifyHeightChanged(true)
        }
    }

    /**
     * Live single-argument form at ROW:3355-3356:
     * `public void setUserExpanded(boolean z) { setUserExpanded(z, false); }`
     *
     * It therefore does **not** take the group branch. That matters: on this build the arrow
     * reaches the group through `GroupExpansionManagerImpl` directly, not through this setter.
     */
    fun setUserExpanded(z: Boolean) = setUserExpanded(z, false)

    /**
     * ROW:3273-3278.
     *
     *  - ROW:3274 `if (z != this.mIsSystemExpanded) {`
     *  - ROW:3276 `this.mIsSystemExpanded = z;`
     *  - ROW:3277 `notifyHeightChanged(false);`
     */
    fun setSystemExpanded(z: Boolean) {
        if (z != isSystemExpanded) {
            isSystemExpanded = z
            notifyHeightChanged(false)
        }
    }

    /**
     * ROW:3204-3222.
     *
     *  - ROW:3211 `if (pinnedStatus.isPinned()) {`
     *  - ROW:3213 `this.mExpandedWhenPinned = false;`
     *  - ROW:3214-3215 `} else if (this.mExpandedWhenPinned) { setUserExpanded(true);`
     *
     * Unpinning a row the user expanded while pinned leaks that expansion into `mUserExpanded`
     * — the mechanism behind owner bug 1 (code-review §8.1).
     */
    fun setPinnedStatus(status: FakePinnedStatus) {
        val before = intrinsicHeightPx
        isPinned = status.isPinned
        if (before != intrinsicHeightPx) notifyHeightChanged(false)
        if (status.isPinned) {
            expandedWhenPinned = false
        } else if (expandedWhenPinned) {
            setUserExpanded(true)
        }
    }

    /**
     * ROW:2895-2906.
     *
     *  - ROW:2898 `this.mIsHeadsUp = z;`
     *  - ROW:2899 `this.mPrivateLayout.setHeadsUp(z);`
     *  - ROW:2901 `this.mChildrenContainer.updateGroupOverflow();`
     */
    fun setHeadsUp(z: Boolean) {
        isHeadsUp = z
        contentHeadsUp = z
        if (isSummaryWithChildren) groupOverflowUpdates++
    }

    /**
     * ROW:3761-3772.
     *
     *  - ROW:3768-3769 `if (this.mExpandedWhenPinned) { return Math.max(getMaxExpandHeight(), getHeadsUpHeight()); }`
     *  - ROW:3771 `return z ? Math.max(getCollapsedHeight(), getHeadsUpHeight()) : getHeadsUpHeight();`
     */
    fun getPinnedHeadsUpHeight(z: Boolean): Int {
        if (isSummaryWithChildren) return childrenHeight
        if (expandedWhenPinned) return maxOf(expandHeight, headsUpHeight)
        return if (z) maxOf(collapsedHeight, headsUpHeight) else headsUpHeight
    }

    /**
     * ROW:1582-1583:
     * `if (this.mEnableNonGroupedNotificationExpand) { return this.mPinnedStatus.isPinned() ? this.mExpandedWhenPinned : isExpanded(false); }`
     */
    fun isShowingExpanded(): Boolean {
        if (!enableNonGroupedNotificationExpand) return false
        return if (isPinned) expandedWhenPinned else isExpanded(false)
    }

    /**
     * The real arrow listener's branches, ROW:260-310.
     *
     *  - summary, ROW:267 `isGroupSummary(getEntryLegacy())`: ROW:276 toggles the group and
     *    ROW:278 reports the **new** state to `onExpandClicked`.
     *  - pinned, ROW:293-295 toggles `mExpandedWhenPinned`.
     *  - unpinned, ROW:301-302 `z = !isExpanded(false); setUserExpanded(z);`
     *  - ROW:305 reports `z` to `onExpandClicked` for both single branches.
     *
     * Returns whether the click could be delivered at all (the arrow listener is present).
     *
     * [suppressPresenter] models Engine 2's `Attribution.ours` suppressor
     * (`NotifEngineV2.kt:595-604`): the row still performs its own state transition, but the
     * final `StatusBarNotificationPresenter.onExpandClicked` call — and therefore
     * `mHeadsUpManager.setExpanded`, which is what cancels HUD auto-removal — never runs. The
     * default `false` is the live, unsuppressed behaviour.
     */
    fun arrowClick(suppressPresenter: Boolean = false): Boolean {
        if (!arrowPresent) return false
        // ROW:266 outer guard on the group branch only.
        if (!shouldShowPublic && (!isMinimized || isExpanded(false))) {
            if (isGroupSummary) {
                val wasExpanded = groupManager.isGroupExpanded(entry)
                groupManager.setGroupExpanded(entry, !wasExpanded)
                val nowExpanded = groupManager.isGroupExpanded(entry)
                if (!suppressPresenter) presenter?.onExpandClicked(entry, nowExpanded)
                return true
            }
        }
        val z: Boolean
        if (isPinned) {
            z = !expandedWhenPinned
            expandedWhenPinned = z
        } else {
            z = !isExpanded(false)
            setUserExpanded(z)
        }
        notifyHeightChanged(true)
        if (!suppressPresenter) presenter?.onExpandClicked(entry, z)
        return true
    }

    /**
     * ROW:2545-2548 (live PRESENT):
     * `boolean zIsExpanded = isExpanded(false); this.mHasUserChangedExpansion = false; this.mUserExpanded = false;`
     */
    fun resetUserExpansion() {
        hasUserChangedExpansion = false
        userExpanded = false
    }

    /** ROW:1491-1493: `return this.mNotificationParent != null;` */
    fun isChildInGroup(): Boolean = childInGroup

    /**
     * ROW:1539-1541:
     * `return ((GroupExpansionManagerImpl) this.mGroupExpansionManager).isGroupExpanded(getEntryLegacy());`
     */
    fun isGroupExpanded(): Boolean = groupManager.isGroupExpanded(entry)

    private fun notifyHeightChanged(animated: Boolean) {
        heightNotificationCount++
        lastHeightNotifyAnimated = animated
    }
}
