package io.github.kvmy666.autoexpand.hook.notif.core

import io.github.kvmy666.autoexpand.hook.notif.PrefsFacts

/**
 * The pure notification core: one engine that decides what every SystemUI surface should do.
 *
 * Nothing in this package imports `android.*`, Xposed or a view type. The adapter owns every
 * reflective read/write; this core only turns an observed event plus a [RowSnapshot] into one
 * [CoreResult] whose [CoreWrite]s the adapter executes.
 *
 * Live primitives the write names refer to (`/tmp/kilo/sysui-live-jadx/…`):
 *  - HUD `arrowExpand` — `ExpandableNotificationRow.mExpandClickListener`
 *    (`NotificationExpandButton` / row arrow, pinned branch toggles `mExpandedWhenPinned`).
 *  - HUD `expandedWhenPinned` — `ExpandableNotificationRow.mExpandedWhenPinned`, cleared before
 *    `setPinnedStatus(NotPinned)` converts it into `mUserExpanded`.
 *  - HUD `replaceEntry` — `HeadsUpManagerImpl.showNotification(NotificationEntry, boolean)`
 *    argument substitution (the stale sibling is the only entry the ROM offers).
 *  - SHADE `isSystemExpanded` — `ExpandableNotificationRow.setSystemExpanded(boolean)` setter or
 *    the matching argument rewrite.
 *  - SHADE `userExpansion` — `ExpandableNotificationRow.setUserExpanded(boolean, boolean)`
 *    (`(false, false)`), never the arrow.
 *  - GROUP `groupExpanded` — `GroupExpansionManagerImpl.setGroupExpanded(NotificationEntry,
 *    boolean)` (`mExpandedGroups` holds summaries).
 *  - LS `allowOnKeyguard` — the `isExpanded(boolean)` argument only.
 */

/** Which surface a [CoreWrite] belongs to. [STATE] is engine bookkeeping and is adapter-ignored. */
enum class CoreSurface { HUD, SHADE, LS, GROUP, STATE }

/** One property write the adapter executes. [value] is `Any?` so keys/timestamps share a record. */
data class CoreWrite(
    val surface: CoreSurface,
    val key: String,
    val property: String,
    val value: Any?,
    val source: String,
)

/** The primary outcome of one [CoreEvent]. */
enum class CoreDecision {
    REGISTERED,
    ATTACHED,
    UPDATED,
    EXPAND,
    ALREADY_EXPANDED,
    EXPAND_GROUP,
    COLLAPSE,
    SKIP,
    DEFER,
    ALLOW,
    VETO,
    REPLACE,
    PINNED,
    UNPINNED,
    CANCELLED,
    SWIPED,
    READ_REWRITTEN,
    GROUP_MEMORY,
    TICK,
    INSTALLED,
    PREFS_APPLIED,
    NOOP,
}

/**
 * The non-silent answer to one event.
 *
 * Every field is required to be meaningful: a blank reason/source/log line is a silent failure,
 * which the owner explicitly forbade. The adapter logs [logLine] with the `AENotif` tag.
 */
data class CoreResult(
    val decision: CoreDecision,
    val reason: String,
    val source: String,
    val logLine: String,
    val writes: List<CoreWrite> = emptyList(),
) {
    init {
        require(reason.isNotBlank()) { "CoreResult.reason must not be blank" }
        require(source.isNotBlank()) { "CoreResult.source must not be blank" }
        require(logLine.isNotBlank()) { "CoreResult.logLine must not be blank" }
    }
}

/**
 * Immutable capture of one notification row at one instant.
 *
 * The fields mirror `ExpandableNotificationRow` plus the notification pipeline facts used on the
 * live OxygenOS build: `mIsHeadsUp`, `mPinnedStatus.isPinned()`,
 * `mChildrenContainer`/`GroupMembershipManagerImpl.isGroupSummary`, `isExpanded(true)`,
 * `mHasUserChangedExpansion`, `mUserExpanded`, `isGroupExpanded()`, and
 * `Notification.when`/`StatusBarNotification.getPostTime()`.
 */
data class RowSnapshot(
    val key: String,
    val pkg: String?,
    val groupKey: String?,
    val onKeyguard: Boolean,
    val isHeadsUp: Boolean,
    val isPinned: Boolean,
    val isChildInGroup: Boolean,
    val isSummaryWithChildren: Boolean,
    val isGroupSummary: Boolean,
    val expandedUngated: Boolean,
    val hasUserChangedExpansion: Boolean,
    val userExpanded: Boolean,
    val groupExpanded: Boolean,
    val pipelineGrouped: Boolean?,
    val pkgHasLiveSummary: Boolean,
    val whenMillis: Long,
    val postTime: Long,
    val expandedWhenPinned: Boolean = false,
    val arrowPresent: Boolean = true,
    val childCount: Int = 0,
    val isDozing: Boolean = false,
)

/** Everything the core can ask the process. The adapter implements this; the core never sleeps. */
interface CoreWorld {
    fun snapshot(key: String): RowSnapshot?

    /**
     * Every attached summary row; the proactive session-start path opens these without a row
     * event. The production adapter enumerates its live row registry.
     */
    fun summaries(): List<RowSnapshot>

    fun childrenOf(summaryKey: String): List<RowSnapshot>

    /** Key of the summary a child belongs to; null when the pipeline has no summary for it. */
    fun summaryKeyOf(key: String): String?

    fun wallNow(): Long

    fun uptimeNow(): Long
}

/**
 * One observation from SystemUI or the harness.
 *
 * The names are the live entry points: `onNotificationPosted`/`onNotificationUpdated`/
 * `onAttachedToWindow`, `setOnKeyguard`, `setSystemExpanded(boolean)`, `setHeadsUp(boolean)`,
 * `setPinnedStatus(PinnedStatus)`, `HeadsUpManagerImpl.showNotification`, `resetUserExpansion()`,
 * `isExpanded(boolean)`, and the row's real arrow click.
 */
sealed interface CoreEvent {
    data class Post(val key: String) : CoreEvent
    data class Update(val key: String) : CoreEvent
    data class Attach(val key: String) : CoreEvent
    data class Keyguard(val on: Boolean) : CoreEvent
    data class RowKeyguard(val key: String, val on: Boolean) : CoreEvent

    /**
     * The current surface session ended (the shade closed via
     * `GroupExpansionManagerImpl.collapseGroups()`, or the keyguard came on). No writes.
     */
    data class SessionEnd(val reason: String) : CoreEvent

    /**
     * A new surface session began without a row callback, signalled by
     * `NotificationStackScrollLayout.setIsExpanded(true)`. The engine proactively opens every
     * eligible summary so a plain shade re-open needs no `Attach`/`Update`.
     */
    data class SessionStart(val reason: String) : CoreEvent

    data class Prefs(val facts: PrefsFacts) : CoreEvent

    /** `ExpandableNotificationRow.setSystemExpanded(boolean)` as SystemUI called it. */
    data class ShadeSystemExpanded(val key: String, val requested: Boolean) : CoreEvent

    /** `ExpandableNotificationRow.setHeadsUp(boolean)`. */
    data class HeadsUp(val key: String, val up: Boolean) : CoreEvent

    /** `ExpandableNotificationRow.setPinnedStatus(PinnedStatus)`. */
    data class Pinned(val key: String, val pinned: Boolean) : CoreEvent

    /** `HeadsUpManagerImpl.showNotification(NotificationEntry, boolean)` offer. */
    data class HudOffer(val key: String) : CoreEvent

    /** The heads-up window ended (`setHeadsUp(false)` reached the row). */
    data class HudEnd(val key: String) : CoreEvent

    /** `ExpandableNotificationRow.resetUserExpansion()` — observe only. */
    data class ResetUserExpansion(val key: String) : CoreEvent

    /** `ExpandableNotificationRow.isExpanded(boolean allowOnKeyguard)` read. */
    data class SystemIsExpanded(val key: String, val allowOnKeyguard: Boolean) : CoreEvent

    /** The user tapped the row's own arrow; [groupExpandedNow] is the post-click group state. */
    data class UserArrow(val key: String, val groupExpandedNow: Boolean? = null) : CoreEvent

    /** The user tapped a summary's arrow toggle. */
    data class UserGroupToggle(val key: String, val expanded: Boolean) : CoreEvent

    /** Owner swipe-down gesture on a banner. */
    data class Swipe(val key: String) : CoreEvent

    /** The banner was removed (timeout, cancel, app withdrawal). */
    data class Cancel(val key: String) : CoreEvent

    /** Install request. Exactly one engine is installed by the single-engine build. */
    data class Install(val engineCount: Int = 1) : CoreEvent
}
