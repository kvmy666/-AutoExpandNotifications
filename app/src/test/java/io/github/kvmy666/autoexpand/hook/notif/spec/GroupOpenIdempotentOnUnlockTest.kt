package io.github.kvmy666.autoexpand.hook.notif.spec

import io.github.kvmy666.autoexpand.hook.notif.PrefsFacts
import io.github.kvmy666.autoexpand.hook.notif.fake.FakeEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The unlock frame fires two triggers (`setOnKeyguard(false)` then `onAttachedToWindow`). The
 * group must open exactly once: one `GROUP groupExpanded=true`, one layout reselect per child on
 * the first trigger, and no group/reselect writes on the second.
 */
class GroupOpenIdempotentOnUnlockTest {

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

    @Test
    fun `two unlock triggers open the group once`() {
        val e = ExpandEngineModel()
        val now = e.world.clock.wallClockMs
        val group = summary("0|com.app|g:unlock", now)
        val firstChild = child(group, "c1", now)
        val secondChild = child(group, "c2", now + 1)

        e.handle(
            EngineEvent.Prefs(
                PrefsFacts(
                    shadeEnabled = true,
                    lockscreenEnabled = true,
                    excludedApps = emptySet(),
                    groupParentsEnabled = true,
                    groupChildrenEnabled = false,
                ),
            ),
        )
        e.handle(EngineEvent.Post(group))
        e.handle(EngineEvent.Post(firstChild))
        e.handle(EngineEvent.Post(secondChild))
        e.handle(EngineEvent.Update(firstChild)) // new content while the group is closed
        e.handle(EngineEvent.Keyguard(false))

        val first = e.handle(EngineEvent.Attach(group))
        val firstGroupWrites = e.writes.count {
            it.surface == Surface.GROUP && it.property == "groupExpanded" && it.value == true
        }
        val firstReselects = e.reselects.toList()

        val second = e.handle(EngineEvent.Attach(group))
        val secondGroupWrites =
            e.writes.count { it.surface == Surface.GROUP }
        val secondReselects = e.writes.count { it.property == "reselectLayout" }

        assertEquals("first trigger opens the group", SpecDecision.EXPAND_GROUP, first.decision)
        assertEquals("exactly one GROUP write on the first trigger", 1, firstGroupWrites)
        assertEquals(
            "the first trigger reselects each child once",
            setOf(firstChild.key, secondChild.key), firstReselects.toSet(),
        )
        assertEquals("one reselect per child", 2, firstReselects.size)

        assertEquals(
            "the second trigger sees the group already open",
            SpecDecision.ALREADY_EXPANDED, second.decision,
        )
        assertEquals("the second trigger writes no GROUP", 0, secondGroupWrites)
        assertEquals("the second trigger reselects nothing", 0, secondReselects)
        assertTrue("the second handle has no reselect keys", e.reselects.isEmpty())
        assertTrue("the group is open", e.world.row(group.key)!!.isGroupExpanded())
        assertEquals(
            "one GROUP write across both unlock triggers",
            1, firstGroupWrites + secondGroupWrites,
        )
    }
}
