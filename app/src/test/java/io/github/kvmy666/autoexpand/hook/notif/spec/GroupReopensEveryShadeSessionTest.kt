package io.github.kvmy666.autoexpand.hook.notif.spec

import io.github.kvmy666.autoexpand.hook.notif.PrefsFacts
import io.github.kvmy666.autoexpand.hook.notif.fake.FakeEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SystemUI collapses every group when the shade closes
 * (`GroupExpansionManagerImpl.collapseGroups()`). The core must therefore open each eligible
 * summary once per surface session and again in the next session, not "only on new content".
 *
 * Covered:
 *  - two summary triggers inside one session write the GROUP setter at most once;
 *  - the shade-close bulk reset (`collapseGroups`) followed by [ExpandEngineModel.endGroupSession]
 *    starts a new session that reopens the group exactly once.
 */
class GroupReopensEveryShadeSessionTest {

    private fun summary(key: String, whenMillis: Long): FakeEntry = FakeEntry(
        key = key,
        summaryKey = key,
        isSummary = true,
        pkg = "com.app",
        groupKey = key,
        whenMillis = whenMillis,
        postTime = whenMillis,
    )

    private fun child(parent: FakeEntry, suffix: String, whenMillis: Long): FakeEntry = FakeEntry(
        key = "${parent.key}|$suffix",
        summaryKey = parent.key,
        pkg = parent.pkg,
        groupKey = parent.groupKey,
        whenMillis = whenMillis,
        postTime = whenMillis,
    )

    private fun prefs(): PrefsFacts = PrefsFacts(
        shadeEnabled = true,
        lockscreenEnabled = true,
        excludedApps = emptySet(),
        groupParentsEnabled = true,
        groupChildrenEnabled = false,
    )

    @Test
    fun `group opens once per shade session and reopens after collapseGroups`() {
        val e = ExpandEngineModel()
        val now = e.world.clock.wallClockMs
        val group = summary("0|com.app|g:session", now)
        val first = child(group, "c1", now)
        val second = child(group, "c2", now + 1)
        e.handle(EngineEvent.Prefs(prefs()))
        e.handle(EngineEvent.Post(group))
        e.handle(EngineEvent.Post(first))
        e.handle(EngineEvent.Post(second))

        val open = e.handle(EngineEvent.Attach(group))
        assertEquals("the first summary trigger opens the group", SpecDecision.EXPAND_GROUP, open.decision)
        assertEquals(
            "exactly one GROUP open on the first trigger",
            1, e.writes.count { it.surface == Surface.GROUP && it.property == "groupExpanded" && it.value == true },
        )
        assertEquals(
            "the open reselects each child once",
            setOf(first.key, second.key), e.reselects.toSet(),
        )
        assertEquals("exactly two reselects", 2, e.reselects.size)
        assertTrue("the group is open", e.world.row(group.key)!!.isGroupExpanded())

        // A second trigger in the same session must not fire the GROUP setter again.
        e.handle(EngineEvent.Attach(group))
        assertEquals(
            "no GROUP write on a second same-session trigger",
            0, e.writes.count { it.surface == Surface.GROUP },
        )
        assertEquals(
            "no reselect on a second same-session trigger",
            0, e.writes.count { it.property == "reselectLayout" },
        )
        assertTrue("the second trigger has no reselect keys", e.reselects.isEmpty())

        // Shade close: the system collapses every group, then the session ends.
        e.world.groups.collapseGroups()
        assertFalse("collapseGroups shut the group", e.world.row(group.key)!!.isGroupExpanded())
        e.endGroupSession()

        val reopened = e.handle(EngineEvent.Attach(group))
        assertEquals("the next session reopens the group", SpecDecision.EXPAND_GROUP, reopened.decision)
        assertEquals(
            "exactly one GROUP open in the new session",
            1, e.writes.count { it.surface == Surface.GROUP && it.property == "groupExpanded" && it.value == true },
        )
        assertTrue("the group is open again", e.world.row(group.key)!!.isGroupExpanded())
    }

    @Test
    fun `shade open signal reopens without row callbacks`() {
        val e = ExpandEngineModel()
        val now = e.world.clock.wallClockMs
        val group = summary("0|com.app|g:signal", now)
        val first = child(group, "c1", now)
        val second = child(group, "c2", now + 1)
        e.handle(EngineEvent.Prefs(prefs()))
        e.handle(EngineEvent.Post(group))
        e.handle(EngineEvent.Post(first))
        e.handle(EngineEvent.Post(second))

        val open = e.handle(EngineEvent.Attach(group))
        assertEquals("the first summary trigger opens the group", SpecDecision.EXPAND_GROUP, open.decision)
        assertTrue("the group is open", e.world.row(group.key)!!.isGroupExpanded())

        // Shade close: the system collapses every group, then the session ends.
        e.world.groups.collapseGroups()
        assertFalse("collapseGroups shut the group", e.world.row(group.key)!!.isGroupExpanded())
        e.endGroupSession()

        // Only the shade-open signal, no Attach/Update row callbacks: the real device shape.
        val reopened = e.shadeOpen()
        assertEquals("the shade-open signal reopens the group", SpecDecision.EXPAND_GROUP, reopened.decision)
        assertEquals(
            "exactly one GROUP open from the shade-open signal",
            1, e.writes.count { it.surface == Surface.GROUP && it.property == "groupExpanded" && it.value == true },
        )
        assertEquals(
            "the open reselects each child once",
            setOf(first.key, second.key), e.reselects.toSet(),
        )
        assertEquals("exactly two reselects", 2, e.reselects.size)
        assertTrue("the group is open again", e.world.row(group.key)!!.isGroupExpanded())
    }
}
