package io.github.kvmy666.autoexpand.report

import io.github.kvmy666.autoexpand.hook.notif.diag.DiagSnapshot

/**
 * The owner's measured reference: CPH2747 / OxygenOS 16.0.9.400 / SystemUI 16.99.12.
 *
 * Only the pieces confirmed in R4 are listed. A diagnosis uses this as a comparison column, never
 * as a gate: another Oplus build reports "other device/ROM" instead of a false failure.
 */
data class BaselineDiff(val piece: String, val expected: String, val actual: String)

object OwnerBaseline {

    const val NAME = "CPH2747 / OxygenOS 16.0.9.400"

    val expectedCapabilities: Set<String> = linkedSetOf(
        "row",
        "expansionRead",
        "expansionWrite",
        "arrowField",
        "arrowOnClick",
        "setHeadsUp",
        "setPinnedStatus",
        "pinnedStatus",
        "expandedWhenPinnedField",
        "getIntrinsicHeight",
        "getPinnedHeadsUpHeight",
        "contentView",
        "calculateVisibleType",
        "selectLayout",
        "isPinned",
        "isChildInGroup",
        "isSummaryWithChildren",
        "isGroupExpanded",
        "onExpansionChanged",
        "groupExpansionManager",
        "setGroupExpanded",
        "showNotification",
        "onEntryAdded",
        "createHeadsUpEntry",
        "removeNotification",
        "childrenContainer",
        "addNotification",
        "addChildNotification",
        "messagingText",
        "oplusTouchHelper",
        "activityStarter",
        "groupEntrySummary",
        "entryGetParent",
        "entryKey",
        "entrySbn",
        "sbnKey",
        "sbnPackage",
        "sbnGroupKey",
        "sbnNotification",
        "sbnPostTime",
    )

    fun applicable(snapshot: DiagSnapshot): Boolean =
        snapshot.runtime.family == "oplus" && snapshot.build.sdk >= 36

    fun onMeasuredDevice(snapshot: DiagSnapshot): Boolean =
        applicable(snapshot) && snapshot.build.display.contains("CPH2747")

    fun compare(snapshot: DiagSnapshot): List<BaselineDiff> {
        if (!applicable(snapshot)) {
            return listOf(
                BaselineDiff(
                    "device",
                    NAME,
                    "family=${snapshot.runtime.family} sdk=${snapshot.build.sdk}",
                )
            )
        }
        val missing = expectedCapabilities.filter { name ->
            snapshot.cap(name)?.present != true
        }
        return missing.map {
            BaselineDiff(it, "present", snapshot.cap(it)?.let { row ->
                if (row.present) "OK" else "MISSING"
            } ?: "absent")
        }
    }
}
