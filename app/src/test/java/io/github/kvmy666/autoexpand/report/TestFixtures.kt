package io.github.kvmy666.autoexpand.report

import io.github.kvmy666.autoexpand.hook.notif.diag.BuildFields
import io.github.kvmy666.autoexpand.hook.notif.diag.CapsRow
import io.github.kvmy666.autoexpand.hook.notif.diag.CounterRow
import io.github.kvmy666.autoexpand.hook.notif.diag.DecisionRow
import io.github.kvmy666.autoexpand.hook.notif.diag.DiagKey
import io.github.kvmy666.autoexpand.hook.notif.diag.DiagLogRow
import io.github.kvmy666.autoexpand.hook.notif.diag.DiagSnapshot
import io.github.kvmy666.autoexpand.hook.notif.diag.HookStatRow
import io.github.kvmy666.autoexpand.hook.notif.diag.RuntimeFields
import io.github.kvmy666.autoexpand.selftest.PostedNotification
import io.github.kvmy666.autoexpand.selftest.SelfTestId

object TestFixtures {

    fun caps(
        arrow: Boolean = true,
        requiredPresent: Boolean = true,
        setGroup: Boolean = true,
        summaryChildren: Boolean = true,
        fallbackArrow: String? = null,
    ): List<CapsRow> {
        val required = setOf("row", "expansionRead", "expansionWrite")
        val rows = LinkedHashMap<String, CapsRow>()
        for (name in OwnerBaseline.expectedCapabilities) {
            rows[name] = CapsRow(name, name in required, requiredPresent,
                "Resolved.$name", listOf(name), null)
        }
        rows["row"] = CapsRow("row", true, requiredPresent,
            "ExpandableNotificationRow", listOf("ExpandableNotificationRow"), null)
        rows["expansionRead"] = CapsRow("expansionRead", true, requiredPresent,
            "ExpandableNotificationRow.isExpanded", listOf("isExpanded(boolean)"), null)
        rows["expansionWrite"] = CapsRow("expansionWrite", true, requiredPresent,
            "ExpandableNotificationRow.setSystemExpanded", listOf("setSystemExpanded"), null)
        rows["arrowField"] = CapsRow("arrowField", false, arrow,
            if (arrow) "ExpandableNotificationRow.mExpandClickListener" else null,
            listOf("mExpandClickListener"), fallbackArrow)
        rows["arrowOnClick"] = CapsRow("arrowOnClick", false, arrow,
            "ExpandableNotificationRow\$1.onClick", listOf("onClick(View)"), null)
        rows["isSummaryWithChildren"] = CapsRow("isSummaryWithChildren", false,
            summaryChildren, "ExpandableNotificationRow.isSummaryWithChildren",
            listOf("isSummaryWithChildren()"), null)
        rows["setGroupExpanded"] = CapsRow("setGroupExpanded", false, setGroup,
            if (setGroup) "GroupExpansionManagerImpl.setGroupExpanded" else null,
            listOf("setGroupExpanded(NotificationEntry,boolean)",
                "setGroupExpanded(EntryAdapter,boolean)"), null)
        rows["presenterOnExpandClicked"] = CapsRow("presenterOnExpandClicked", false, true,
            "StatusBarNotificationPresenter.onExpandClicked", listOf("onExpandClicked"), null)
        rows["notifyHeightChanged"] = CapsRow("notifyHeightChanged", false, true,
            "ExpandableNotificationRow.notifyHeightChanged", listOf("notifyHeightChanged"), null)
        return rows.values.toList()
    }

    fun snapshot(
        caps: List<CapsRow> = caps(),
        counters: List<CounterRow> = emptyList(),
        decisions: List<DecisionRow> = emptyList(),
        hooks: List<HookStatRow> = listOf(HookStatRow("NotifHooks.setPinnedStatus", "bound", 1, 0, 0, 0, null)),
        family: String = "oplus",
        sdk: Int = 36,
        display: String = "CPH2747_16.0.9.400(EX01)",
        engineReady: Boolean = true,
        installed: Boolean = true,
        rootEntry: String = "PRESENT",
        logs: List<DiagLogRow> = emptyList(),
    ): DiagSnapshot = DiagSnapshot(
        build = BuildFields(
            appVersion = "4.0.0", appCode = 40000, androidRelease = "16", sdk = sdk,
            display = display, systemUiVersion = "16.99.12", pid = 1234, startedAtMs = 1L,
        ),
        runtime = RuntimeFields(
            family = family, familyVia = "OplusNotificationChildrenContainer",
            engineReady = engineReady, runtimeReady = true, engineInstalled = installed,
            logEnabled = true, rootEntry = rootEntry,
        ),
        caps = caps,
        hooks = hooks,
        counters = counters,
        decisions = decisions,
        generatedAtMs = 1_000L,
        logs = logs,
    )

    fun decision(
        seq: Long,
        decision: String,
        reason: String,
        key: String,
        label: String = "pinned(true)",
        at: Long = seq * 10,
    ) = DecisionRow(seq, at, label, decision, reason, DiagKey.pkgOf(key), DiagKey.hashOf(key))

    fun counter(
        surface: String,
        property: String,
        applied: Int = 0,
        skipped: Int = 0,
        failed: Int = 0,
        reasons: Map<String, Int> = emptyMap(),
    ) = CounterRow(surface, property, applied, skipped, failed, reasons)

    fun posted(vararg keys: String, primary: List<String> = keys.toList(), summary: String? = null) =
        PostedNotification(keys.toList(), primary, summary)

    const val HUD_KEY = "0|io.github.kvmy666.autoexpand|4001|null|10000"
    const val SHADE_KEY = "0|io.github.kvmy666.autoexpand|4011|null|10000"
    const val SUMMARY_KEY = "0|io.github.kvmy666.autoexpand|4020|null|10000"
    const val CHILD_KEY = "0|io.github.kvmy666.autoexpand|4021|null|10000"
    const val STALE_KEY = "0|io.github.kvmy666.autoexpand|4030|null|10000"
    const val FRESH_KEY = "0|io.github.kvmy666.autoexpand|4031|null|10000"

    fun hudSinglePass(): Pair<DiagSnapshot, DiagSnapshot> {
        val before = snapshot()
        val after = snapshot(
            counters = listOf(counter("HUD", "arrowExpand", applied = 1)),
            decisions = listOf(decision(11, "EXPAND", "hud-pinned-0ms", HUD_KEY)),
        )
        return before to after
    }

    fun shadeSinglePass(): Pair<DiagSnapshot, DiagSnapshot> {
        val before = snapshot()
        val after = snapshot(
            counters = listOf(counter("SHADE", "isSystemExpanded", applied = 1)),
            decisions = listOf(decision(21, "EXPAND", "shade-single", SHADE_KEY, "onNotificationUpdated")),
        )
        return before to after
    }

    fun scenario(id: SelfTestId) = id
}
