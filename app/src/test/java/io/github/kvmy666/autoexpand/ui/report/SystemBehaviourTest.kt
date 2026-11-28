package io.github.kvmy666.autoexpand.ui.report

import io.github.kvmy666.autoexpand.hook.notif.diag.BuildFields
import io.github.kvmy666.autoexpand.hook.notif.diag.CapsRow
import io.github.kvmy666.autoexpand.hook.notif.diag.CounterRow
import io.github.kvmy666.autoexpand.hook.notif.diag.DecisionRow
import io.github.kvmy666.autoexpand.hook.notif.diag.DiagSnapshot
import io.github.kvmy666.autoexpand.hook.notif.diag.HookStatRow
import io.github.kvmy666.autoexpand.hook.notif.diag.RuntimeFields
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemBehaviourTest {

    @Test
    fun missingDumpFallsBackToStaticTextWithReason() {
        val ui = systemBehaviourUi(snapshot = null, unavailableReason = "timeout-2000ms")
        assertEquals("Static description", ui.headline)
        assertNotNull(ui.note)
        assertTrue(ui.note!!.contains("timeout-2000ms"))
        assertEquals(4, ui.rows.size)
        assertEquals("Heads-up", ui.rows[0].title)
        assertTrue(ui.rows[0].description.startsWith("Expands the banner"))
        assertEquals("—", ui.rows[0].status)
    }

    @Test
    fun liveDumpShowsPerSurfaceDecisionAndCapabilityStatus() {
        val ui = systemBehaviourUi(
            snapshot = snapshot(
                counters = listOf(
                    CounterRow("HUD", "arrowExpand", applied = 2, skipped = 1, failed = 0,
                        reasons = mapOf("not-pinned" to 1)),
                ),
                decisions = listOf(
                    DecisionRow(1, 10, "pinned(true)", "EXPAND", "fresh", "org.telegram.messenger", "abc12345"),
                ),
            ),
        )
        assertTrue(ui.headline.startsWith("Live from SystemUI"))
        assertEquals("OK", ui.rows[0].status)
        assertTrue(ui.rows[0].description.contains("2 applied / 1 skipped / 0 failed"))
        assertTrue(ui.rows[0].description.contains("last EXPAND (fresh)"))
        assertEquals("OK", ui.rows[1].status)
        assertEquals("OK", ui.rows[2].status)
        assertEquals("OK", ui.rows[3].status)
    }

    @Test
    fun engineNotReadyMarksEverySurfaceOff() {
        val ui = systemBehaviourUi(snapshot = snapshot(engineReady = false))
        assertTrue(ui.headline.contains("engine not ready"))
        assertTrue(ui.rows.all { it.status == "engine off" })
    }

    @Test
    fun missingRequiredCapabilityIsVisible() {
        val ui = systemBehaviourUi(
            snapshot = snapshot(
                caps = listOf(
                    CapsRow("row", true, false, null, listOf("ExpandableNotificationRow"), null),
                    CapsRow("expansionRead", true, true, "isExpanded", emptyList(), null),
                    CapsRow("expansionWrite", true, true, "setSystemExpanded", emptyList(), null),
                ),
            ),
        )
        assertTrue(ui.headline.contains("missing row"))
        assertTrue(ui.rows.all { it.status == "missing row" })
    }

    private fun snapshot(
        engineReady: Boolean = true,
        caps: List<CapsRow> = requiredCaps(),
        counters: List<CounterRow> = emptyList(),
        decisions: List<DecisionRow> = emptyList(),
    ): DiagSnapshot = DiagSnapshot(
        build = BuildFields("4.0.0", 40000, "16", 36, "CPH2747", "16.99.12", 1, 0),
        runtime = RuntimeFields("oplus", "OplusNotificationChildrenContainer", engineReady,
            runtimeReady = true, engineInstalled = true, logEnabled = false, rootEntry = "DEFERRED"),
        caps = caps,
        hooks = listOf(
            HookStatRow("NotifHooks.setPinnedStatus", "bound", 1, 0, 0, 0, null),
            HookStatRow("NotifHooks.setHeadsUp", "bound", 1, 0, 0, 0, null),
            HookStatRow("SystemUiAdapter.onExpandClicked", "bound", 1, 0, 0, 0, null),
            HookStatRow("NotifHooks.setSystemExpanded", "bound", 1, 0, 0, 0, null),
            HookStatRow("NotifHooks.onNotificationUpdated", "bound", 1, 0, 0, 0, null),
            HookStatRow("NotifHooks.onAttachedToWindow", "bound", 1, 0, 0, 0, null),
            HookStatRow("NotifHooks.isExpanded", "bound", 1, 0, 0, 0, null),
            HookStatRow("NotifHooks.setOnKeyguard", "bound", 1, 0, 0, 0, null),
            HookStatRow("SystemUiAdapter.collapseGroups", "bound", 1, 0, 0, 0, null),
            HookStatRow("SystemUiAdapter.setGroupExpanded", "bound", 1, 0, 0, 0, null),
            HookStatRow("SystemUiAdapter.addNotification", "bound", 1, 0, 0, 0, null),
        ),
        counters = counters,
        decisions = decisions,
        generatedAtMs = 1L,
    )

    private fun requiredCaps(): List<CapsRow> = listOf(
        CapsRow("row", true, true, "ExpandableNotificationRow", emptyList(), null),
        CapsRow("expansionRead", true, true, "isExpanded", emptyList(), null),
        CapsRow("expansionWrite", true, true, "setSystemExpanded", emptyList(), null),
    )
}
