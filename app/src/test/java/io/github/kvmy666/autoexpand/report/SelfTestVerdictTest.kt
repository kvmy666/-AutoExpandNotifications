package io.github.kvmy666.autoexpand.report

import io.github.kvmy666.autoexpand.selftest.LogLine
import io.github.kvmy666.autoexpand.selftest.LogSlice
import io.github.kvmy666.autoexpand.selftest.PostedNotification
import io.github.kvmy666.autoexpand.selftest.SelfTestId
import io.github.kvmy666.autoexpand.selftest.SelfTestVerdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SelfTestVerdictTest {

    private val noLog = LogSlice(available = false, reason = "no-root")

    private fun judge(
        id: SelfTestId,
        posted: PostedNotification,
        before: io.github.kvmy666.autoexpand.hook.notif.diag.DiagSnapshot?,
        after: io.github.kvmy666.autoexpand.hook.notif.diag.DiagSnapshot?,
        features: FeatureFacts = FeatureFacts(),
    ) = SelfTestVerdict.judge(id, posted, before, after, noLog, features)

    @Test
    fun hudSinglePassNeedsAnAppliedArrowAndAnExpandDecision() {
        val (before, after) = TestFixtures.hudSinglePass()
        val result = judge(SelfTestId.HUD_SINGLE,
            TestFixtures.posted(TestFixtures.HUD_KEY), before, after)
        assertEquals(SelfTestStatus.PASS, result.status)
        assertTrue(result.reason.contains("arrow"))
    }

    @Test
    fun hudSingleNoArrowSkipsWithTheMissingCapabilityName() {
        val before = TestFixtures.snapshot()
        val after = TestFixtures.snapshot(
            caps = TestFixtures.caps(arrow = false),
            counters = listOf(TestFixtures.counter("HUD", "arrowExpand",
                skipped = 1, reasons = mapOf("no-arrow" to 1))),
            decisions = listOf(TestFixtures.decision(11, "SKIP", "no-arrow",
                TestFixtures.HUD_KEY)),
        )
        val result = judge(SelfTestId.HUD_SINGLE,
            TestFixtures.posted(TestFixtures.HUD_KEY), before, after)
        assertEquals(SelfTestStatus.SKIPPED, result.status)
        assertTrue(result.reason.contains("capability missing"))
        assertTrue(result.reason.contains("arrowField"))
    }

    @Test
    fun missingEntryIdentitySkipsInsteadOfTwelveFailures() {
        val caps = TestFixtures.caps().map {
            if (it.name == "entryKey") it.copy(present = false, resolved = null) else it
        }
        val after = TestFixtures.snapshot(caps = caps)
        val result = judge(SelfTestId.HUD_SINGLE,
            TestFixtures.posted(TestFixtures.HUD_KEY), TestFixtures.snapshot(), after)
        assertEquals(SelfTestStatus.SKIPPED, result.status)
        assertTrue(result.reason.contains("entryKey"))
    }

    @Test
    fun missingGroupSetterSkipsWithTheMissingCapabilityName() {
        val caps = TestFixtures.caps(setGroup = false).map {
            if (it.name == "expansionWrite") it.copy(present = false, resolved = null) else it
        }
        val after = TestFixtures.snapshot(caps = caps)
        val posted = TestFixtures.posted(TestFixtures.SUMMARY_KEY, TestFixtures.CHILD_KEY,
            primary = listOf(TestFixtures.SUMMARY_KEY), summary = TestFixtures.SUMMARY_KEY)
        val result = judge(SelfTestId.SHADE_GROUP, posted, TestFixtures.snapshot(), after)
        assertEquals(SelfTestStatus.SKIPPED, result.status)
        assertTrue(result.reason.contains("setGroupExpanded"))
    }

    @Test
    fun hudUpdateRequiresTheUpdateEventToo() {
        val (before, after) = TestFixtures.hudSinglePass()
        val result = judge(SelfTestId.HUD_UPDATE,
            TestFixtures.posted(TestFixtures.HUD_KEY), before, after)
        assertEquals(SelfTestStatus.FAIL, result.status)
        assertTrue(result.reason.contains("update"))
    }

    @Test
    fun hudUpdatePassesWhenUpdateAndArrowAreBothObserved() {
        val before = TestFixtures.snapshot()
        val after = TestFixtures.snapshot(
            counters = listOf(TestFixtures.counter("HUD", "arrowExpand", applied = 1)),
            decisions = listOf(
                TestFixtures.decision(11, "UPDATED", "new-content", TestFixtures.HUD_KEY,
                    "onNotificationUpdated"),
                TestFixtures.decision(12, "EXPAND", "hud-pinned-0ms", TestFixtures.HUD_KEY),
            ),
        )
        val result = judge(SelfTestId.HUD_UPDATE,
            TestFixtures.posted(TestFixtures.HUD_KEY), before, after)
        assertEquals(SelfTestStatus.PASS, result.status)
    }

    @Test
    fun hudUpdateHeadSupSkipKeepsExpandedBanner() {
        val before = TestFixtures.snapshot(
            counters = listOf(TestFixtures.counter("HUD", "arrowExpand", applied = 1)),
        )
        val after = TestFixtures.snapshot(
            counters = listOf(TestFixtures.counter("HUD", "arrowExpand", applied = 1)),
            decisions = listOf(
                TestFixtures.decision(100, "SKIP", "headsup", TestFixtures.HUD_KEY,
                    "onNotificationUpdated"),
            ),
        )
        val logs = LogSlice(available = true, lines = listOf(
            LogLine(1L, "AENotif",
                "hud expand pinned key=${TestFixtures.HUD_KEY} age=0 primitive=arrow"),
        ))
        val result = SelfTestVerdict.judge(SelfTestId.HUD_UPDATE,
            TestFixtures.posted(TestFixtures.HUD_KEY), before, after, logs)
        assertEquals(SelfTestStatus.PASS, result.status)
        assertTrue(result.reason.contains("pinned"))
    }

    @Test
    fun hudUpdateHeadSupSkipAfterCollapseFails() {
        val before = TestFixtures.snapshot(
            counters = listOf(TestFixtures.counter("HUD", "arrowExpand", applied = 1)),
        )
        val after = TestFixtures.snapshot(
            counters = listOf(TestFixtures.counter("HUD", "arrowExpand", applied = 1)),
            decisions = listOf(
                TestFixtures.decision(100, "SKIP", "headsup", TestFixtures.HUD_KEY,
                    "onNotificationUpdated"),
                TestFixtures.decision(110, "UNPINNED", "hud-end", TestFixtures.HUD_KEY,
                    "setHeadsUp"),
            ),
        )
        val logs = LogSlice(available = true, lines = listOf(
            LogLine(1L, "AENotif",
                "hud expand pinned key=${TestFixtures.HUD_KEY} age=0 primitive=arrow"),
        ))
        val result = SelfTestVerdict.judge(SelfTestId.HUD_UPDATE,
            TestFixtures.posted(TestFixtures.HUD_KEY), before, after, logs)
        assertEquals(SelfTestStatus.FAIL, result.status)
        assertTrue(result.reason.contains("collapse"))
    }

    @Test
    fun hudUpdateHeadSupSkipAfterCollapseWriteFails() {
        val before = TestFixtures.snapshot(
            counters = listOf(
                TestFixtures.counter("HUD", "arrowExpand", applied = 1),
                TestFixtures.counter("HUD", "expandedWhenPinned", applied = 0),
            ),
        )
        val after = TestFixtures.snapshot(
            counters = listOf(
                TestFixtures.counter("HUD", "arrowExpand", applied = 1),
                TestFixtures.counter("HUD", "expandedWhenPinned", applied = 1),
            ),
            decisions = listOf(
                TestFixtures.decision(100, "SKIP", "headsup", TestFixtures.HUD_KEY,
                    "onNotificationUpdated"),
            ),
        )
        val logs = LogSlice(available = true, lines = listOf(
            LogLine(1L, "AENotif",
                "hud expand pinned key=${TestFixtures.HUD_KEY} age=0 primitive=arrow"),
        ))
        val result = SelfTestVerdict.judge(SelfTestId.HUD_UPDATE,
            TestFixtures.posted(TestFixtures.HUD_KEY), before, after, logs)
        assertEquals(SelfTestStatus.FAIL, result.status)
        assertTrue(result.reason.contains("collapse"))
    }

    @Test
    fun cancelPassesOnlyWhenTheEngineSawIt() {
        val before = TestFixtures.snapshot()
        val after = TestFixtures.snapshot(
            decisions = listOf(TestFixtures.decision(11, "CANCELLED", "cancelled",
                TestFixtures.HUD_KEY, "removeNotification")),
        )
        val pass = judge(SelfTestId.HUD_CANCEL,
            TestFixtures.posted(TestFixtures.HUD_KEY), before, after)
        assertEquals(SelfTestStatus.PASS, pass.status)

        val fail = judge(SelfTestId.HUD_CANCEL,
            TestFixtures.posted(TestFixtures.HUD_KEY), before, TestFixtures.snapshot())
        assertEquals(SelfTestStatus.FAIL, fail.status)
        assertTrue(fail.reason.contains("cancel"))
    }

    @Test
    fun staleSiblingIsReplacedByTheFreshChild() {
        val before = TestFixtures.snapshot()
        val after = TestFixtures.snapshot(
            counters = listOf(
                TestFixtures.counter("HUD", "replaceEntry", applied = 1),
                TestFixtures.counter("HUD", "arrowExpand", applied = 1),
            ),
            decisions = listOf(
                TestFixtures.decision(11, "REPLACE", "replace stale", TestFixtures.STALE_KEY),
                TestFixtures.decision(12, "EXPAND", "hud-pinned-0ms", TestFixtures.FRESH_KEY),
            ),
        )
        val posted = TestFixtures.posted(TestFixtures.STALE_KEY, TestFixtures.FRESH_KEY,
            TestFixtures.SUMMARY_KEY, primary = listOf(TestFixtures.FRESH_KEY),
            summary = TestFixtures.SUMMARY_KEY)
        val result = judge(SelfTestId.HUD_STALE_FRESH, posted, before, after)
        assertEquals(SelfTestStatus.PASS, result.status)
    }

    @Test
    fun staleSiblingExpandedIsAFailure() {
        val before = TestFixtures.snapshot()
        val after = TestFixtures.snapshot(
            counters = listOf(TestFixtures.counter("HUD", "arrowExpand", applied = 1)),
            decisions = listOf(
                TestFixtures.decision(11, "EXPAND", "hud-pinned-0ms", TestFixtures.STALE_KEY),
            ),
        )
        val posted = TestFixtures.posted(TestFixtures.STALE_KEY, TestFixtures.FRESH_KEY,
            TestFixtures.SUMMARY_KEY, primary = listOf(TestFixtures.FRESH_KEY),
            summary = TestFixtures.SUMMARY_KEY)
        val result = judge(SelfTestId.HUD_STALE_FRESH, posted, before, after)
        assertEquals(SelfTestStatus.FAIL, result.status)
        assertTrue(result.reason.contains("stale"))
    }

    @Test
    fun groupSummaryFirstPassesWhenAChildExpands() {
        val before = TestFixtures.snapshot()
        val after = TestFixtures.snapshot(
            counters = listOf(TestFixtures.counter("HUD", "arrowExpand", applied = 1)),
            decisions = listOf(
                TestFixtures.decision(11, "ALLOW", "hud-summary-stock", TestFixtures.SUMMARY_KEY),
                TestFixtures.decision(12, "EXPAND", "hud-pinned-0ms", TestFixtures.CHILD_KEY),
            ),
        )
        val posted = TestFixtures.posted(TestFixtures.SUMMARY_KEY, TestFixtures.CHILD_KEY,
            primary = listOf(TestFixtures.SUMMARY_KEY, TestFixtures.CHILD_KEY),
            summary = TestFixtures.SUMMARY_KEY)
        val result = judge(SelfTestId.HUD_GROUP_SUMMARY_FIRST, posted, before, after)
        assertEquals(SelfTestStatus.PASS, result.status)
    }

    @Test
    fun shadeSinglePassesOnTheAppliedSetter() {
        val (before, after) = TestFixtures.shadeSinglePass()
        val result = judge(SelfTestId.SHADE_SINGLE,
            TestFixtures.posted(TestFixtures.SHADE_KEY), before, after)
        assertEquals(SelfTestStatus.PASS, result.status)
    }

    @Test
    fun shadeSingleFeatureOffIsSkipped() {
        val (before, after) = TestFixtures.shadeSinglePass()
        val result = judge(SelfTestId.SHADE_SINGLE,
            TestFixtures.posted(TestFixtures.SHADE_KEY), before, after,
            FeatureFacts(shadeEnabled = false))
        assertEquals(SelfTestStatus.SKIPPED, result.status)
        assertTrue(result.reason.contains("shade disabled"))
    }

    @Test
    fun shadeGroupPassesOnTheGroupSetter() {
        val before = TestFixtures.snapshot()
        val after = TestFixtures.snapshot(
            counters = listOf(TestFixtures.counter("GROUP", "groupExpanded", applied = 1)),
            decisions = listOf(TestFixtures.decision(11, "EXPAND_GROUP", "group-open",
                TestFixtures.SUMMARY_KEY, "onNotificationUpdated")),
        )
        val posted = TestFixtures.posted(TestFixtures.SUMMARY_KEY, TestFixtures.CHILD_KEY,
            primary = listOf(TestFixtures.SUMMARY_KEY), summary = TestFixtures.SUMMARY_KEY)
        val result = judge(SelfTestId.SHADE_GROUP, posted, before, after)
        assertEquals(SelfTestStatus.PASS, result.status)
    }

    @Test
    fun lockscreenPassesOnTheArgumentRewrite() {
        val before = TestFixtures.snapshot()
        val after = TestFixtures.snapshot(
            counters = listOf(TestFixtures.counter("LS", "allowOnKeyguard", applied = 1)),
            decisions = listOf(TestFixtures.decision(11, "READ_REWRITTEN", "ls-rewrite",
                TestFixtures.HUD_KEY, "isExpanded(false)")),
        )
        val result = judge(SelfTestId.LOCKSCREEN_ROW,
            TestFixtures.posted(TestFixtures.HUD_KEY), before, after)
        assertEquals(SelfTestStatus.PASS, result.status)
    }

    @Test
    fun whenZeroVetoIsAFailureEvenThoughTheBodyIsFresh() {
        val before = TestFixtures.snapshot()
        val after = TestFixtures.snapshot(
            decisions = listOf(TestFixtures.decision(11, "VETO", "hud-stale",
                TestFixtures.HUD_KEY, "showNotification")),
        )
        val result = judge(SelfTestId.HUD_WHEN_ZERO,
            TestFixtures.posted(TestFixtures.HUD_KEY), before, after)
        assertEquals(SelfTestStatus.FAIL, result.status)
        assertTrue(result.reason.contains("hud-stale"))
    }

    @Test
    fun missingAfterDumpIsAFailureNotASkip() {
        val result = judge(SelfTestId.HUD_SINGLE,
            TestFixtures.posted(TestFixtures.HUD_KEY), TestFixtures.snapshot(), null)
        assertEquals(SelfTestStatus.FAIL, result.status)
        assertTrue(result.reason.contains("dump unavailable"))
    }

    @Test
    fun counterRestartIsTreatedAsAZeroBaseline() {
        val before = TestFixtures.snapshot(counters = listOf(
            TestFixtures.counter("HUD", "arrowExpand", applied = 9)),
            decisions = listOf(TestFixtures.decision(99, "EXPAND", "hud-pinned-0ms",
                TestFixtures.HUD_KEY)),
        )
        val after = TestFixtures.snapshot(
            counters = listOf(TestFixtures.counter("HUD", "arrowExpand", applied = 1)),
            decisions = listOf(TestFixtures.decision(1, "EXPAND", "hud-pinned-0ms",
                TestFixtures.HUD_KEY)),
        )
        val delta = SelfTestVerdict.delta(before, after)
        assertEquals(1, delta.applied["HUD.arrowExpand"])
        assertEquals(1, delta.newDecisions.size)
    }
}
