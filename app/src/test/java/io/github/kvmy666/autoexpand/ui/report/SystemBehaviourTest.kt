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
        assertEquals("Not checked yet", ui.headline)
        assertNotNull(ui.note)
        assertEquals(4, ui.rows.size)
        assertEquals("Pop-up notifications", ui.rows[0].title)
        assertTrue(ui.rows[0].description.startsWith("Opens a pop-up"))
        assertEquals("Not checked", ui.rows[0].status)
        assertEquals(SystemHealth.UNKNOWN, ui.rows[0].health)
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
        assertEquals("Checked just now", ui.headline)
        assertEquals("Working", ui.rows[0].status)
        assertTrue(ui.rows[0].description.contains("Opened 2, skipped 1 so far"))
        assertEquals(SystemHealth.WORKING, ui.rows[0].health)
        assertEquals("Working", ui.rows[1].status)
        assertEquals("Working", ui.rows[2].status)
        assertEquals("Working", ui.rows[3].status)
    }

    @Test
    fun engineNotReadyMarksEverySurfaceOff() {
        val ui = systemBehaviourUi(snapshot = snapshot(engineReady = false))
        assertTrue(ui.rows.all { it.status == "Not working" })
        assertTrue(ui.rows.all { it.health == SystemHealth.OFF })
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
        assertEquals("Needs attention", ui.headline)
        assertTrue(ui.rows.all { it.status == "Not working" })
        assertTrue(ui.rows.all { it.health == SystemHealth.OFF })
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
