package io.github.kvmy666.autoexpand.hook.notif.spec

import io.github.kvmy666.autoexpand.hook.notif.PrefsFacts
import io.github.kvmy666.autoexpand.hook.notif.fake.FakeEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A real user collapse (`UserArrow` reporting the group closed) suppresses reopening until new
 * content arrives in that group. New content clears the memory and re-allows exactly one open,
 * even though the session is still the same one.
 */
class UserCollapseSuppressesUntilNewContentTest {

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
    fun `user collapse suppresses reopening until new content`() {
        val e = ExpandEngineModel()
        val now = e.world.clock.wallClockMs
        val group = summary("0|com.app|g:user", now)
        val first = child(group, "c1", now)
        val second = child(group, "c2", now + 1)
        e.handle(EngineEvent.Prefs(prefs()))
        e.handle(EngineEvent.Post(group))
        e.handle(EngineEvent.Post(first))
        e.handle(EngineEvent.Post(second))

        val open = e.handle(EngineEvent.Attach(group))
        assertEquals("the summary opens the group", SpecDecision.EXPAND_GROUP, open.decision)
        assertTrue("the group is open", e.world.row(group.key)!!.isGroupExpanded())

        // The user taps the real arrow to close the group.
        e.handle(EngineEvent.UserArrow(group))
        assertFalse("the user closed the group", e.world.row(group.key)!!.isGroupExpanded())

        // A later summary render in the same session must not reopen it.
        val suppressed = e.handle(EngineEvent.Attach(group))
        assertEquals("a user-collapsed group is skipped", SpecDecision.SKIP, suppressed.decision)
        assertTrue("the reason names the user collapse", suppressed.reason.contains("usercollapsed"))
        assertEquals(
            "no GROUP write while suppressed",
            0, e.writes.count { it.surface == Surface.GROUP },
        )
        assertFalse("the group stays closed", e.world.row(group.key)!!.isGroupExpanded())

        // New content in that group clears the memory and re-allows one open.
        e.handle(EngineEvent.Update(second))
        val reopened = e.handle(EngineEvent.Attach(group))
        assertEquals("new content reopens the group", SpecDecision.EXPAND_GROUP, reopened.decision)
        assertEquals(
            "exactly one GROUP write after new content",
            1, e.writes.count { it.surface == Surface.GROUP && it.property == "groupExpanded" && it.value == true },
        )
        assertTrue("the group is open again", e.world.row(group.key)!!.isGroupExpanded())
    }
}
