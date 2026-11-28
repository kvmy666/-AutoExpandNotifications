package io.github.kvmy666.autoexpand.hook.notif.spec

import io.github.kvmy666.autoexpand.hook.notif.PrefsFacts
import io.github.kvmy666.autoexpand.hook.notif.fake.FakeEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The one-writer / no-silent-failure contract for the pure [ExpandEngine] core.
 *
 * This drives the same full event script as [EngineContractTest.assertX10] but asserts the
 * property mechanically, independent of the per-scenario expectations: every event names a
 * reason, a source and a log line, and no event writes the same
 * `(surface, key, property)` twice.
 */
class OneWriterPerPropertyTest {

    @Test
    fun `every event is observable and writes each property once`() {
        val e = ExpandEngineModel()
        val w = e.world
        val now = w.clock.wallClockMs
        val group = FakeEntry(
            key = "0|com.app|g:e",
            summaryKey = "0|com.app|g:e",
            isSummary = true,
            pkg = "com.app",
            groupKey = "0|com.app|g:e",
            whenMillis = now,
            postTime = now,
        )
        val kid = FakeEntry(
            key = "${group.key}|kid",
            summaryKey = group.key,
            pkg = "com.app",
            groupKey = group.groupKey,
            whenMillis = now,
            postTime = now,
        )
        val note = FakeEntry(
            key = "0|com.app|1|null|10",
            pkg = "com.app",
            whenMillis = now,
            postTime = now,
        )
        val other = FakeEntry(
            key = "0|com.app|2|null|11",
            pkg = "com.app",
            whenMillis = now + 1_000,
            postTime = now + 1_000,
        )
        val facts = PrefsFacts(
            shadeEnabled = true,
            lockscreenEnabled = true,
            excludedApps = emptySet(),
            groupParentsEnabled = true,
            groupChildrenEnabled = true,
            headsupEnabled = true,
            headsupHooksDisabled = false,
        )

        val script = listOf(
            EngineEvent.Post(group),
            EngineEvent.Post(kid),
            EngineEvent.Post(note),
            EngineEvent.Post(other),
            EngineEvent.Prefs(facts),
            EngineEvent.Update(other),
            EngineEvent.Attach(group),
            EngineEvent.Update(kid),
            EngineEvent.Keyguard(true),
            EngineEvent.SystemIsExpanded(note, false),
            EngineEvent.ShadeSystemExpanded(note, false),
            EngineEvent.ShadeSystemExpanded(note, true),
            EngineEvent.HeadsUp(note, true),
            EngineEvent.Tick(60),
            EngineEvent.Pinned(note, true),
            EngineEvent.HudOffer(note),
            EngineEvent.UserArrow(kid),
            EngineEvent.UserGroupToggle(group, false),
            EngineEvent.SystemGroupSetExpanded(group, true, true),
            EngineEvent.Swipe(group),
            EngineEvent.Swipe(group),
            EngineEvent.ResetUserExpansion(note),
            EngineEvent.Cancel(note),
            EngineEvent.Swipe(note),
            EngineEvent.HudEnd(note),
            EngineEvent.Tick(250),
            EngineEvent.Keyguard(false),
            EngineEvent.SystemGroupSetExpanded(group, false, false),
            EngineEvent.Install(true, true),
        )

        for (event in script) {
            val name = event::class.simpleName ?: event.toString()
            val out = e.handle(event)
            assertTrue("$name must name a reason", out.reason.isNotBlank())
            assertTrue("$name must name a source", out.source.isNotBlank())
            assertTrue("$name must log a line", out.logLine.isNotBlank())
            val duplicates = e.writes.groupBy { it.propertyId }.filterValues { it.size > 1 }
            assertTrue("$name wrote ${duplicates.keys} more than once", duplicates.isEmpty())
        }
    }

    @Test
    fun `group swipe is gated by the parents preference`() {
        val e = ExpandEngineModel()
        val now = e.world.clock.wallClockMs
        val group = FakeEntry(
            key = "0|com.app|g:swipe-off",
            summaryKey = "0|com.app|g:swipe-off",
            isSummary = true,
            pkg = "com.app",
            groupKey = "0|com.app|g:swipe-off",
            whenMillis = now,
            postTime = now,
        )
        val kid = FakeEntry(
            key = "${group.key}|kid",
            summaryKey = group.key,
            pkg = "com.app",
            groupKey = group.groupKey,
            whenMillis = now,
            postTime = now,
        )
        e.handle(
            EngineEvent.Prefs(
                PrefsFacts(
                    shadeEnabled = true,
                    lockscreenEnabled = true,
                    excludedApps = emptySet(),
                    groupParentsEnabled = false,
                    groupChildrenEnabled = false,
                ),
            ),
        )
        e.handle(EngineEvent.Post(group))
        e.handle(EngineEvent.Post(kid))
        e.handle(EngineEvent.Update(kid))

        val out = e.handle(EngineEvent.Swipe(group))
        assertEquals("the swipe is skipped", SpecDecision.SKIP, out.decision)
        assertTrue(
            "the reason names the parents gate",
            out.reason.contains("groupparentsoff"),
        )
        assertEquals("no GROUP write", 0, e.writes.count { it.surface == Surface.GROUP })
        assertEquals("no reselect write", 0, e.writes.count { it.property == "reselectLayout" })
    }

    @Test
    fun `install has exactly one engine and one active writer`() {
        val e = ExpandEngineModel()
        val out = e.handle(EngineEvent.Install(engine1 = true, engine2 = true))
        assertEquals(SpecDecision.INSTALLED, out.decision)
        assertEquals("one engine is installed", 1, e.installPlan.installed.size)
        assertEquals("the single adaptive engine", "autoexpand", e.installPlan.installed.single().name)
        assertEquals(
            "one distinct active writer across every surface",
            1, Surface.entries.map { e.installPlan.activeWriter[it] }.distinct().size,
        )
    }
}
