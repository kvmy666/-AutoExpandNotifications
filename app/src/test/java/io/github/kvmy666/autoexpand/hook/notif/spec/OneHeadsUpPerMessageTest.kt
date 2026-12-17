package io.github.kvmy666.autoexpand.hook.notif.spec

import io.github.kvmy666.autoexpand.hook.notif.PrefsFacts
import io.github.kvmy666.autoexpand.hook.notif.fake.FakeEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * GRP3 — a message (key + `when`) gets at most one heads-up.
 *
 * Owner phone, 00:17:23: a fresh chat HUD was shown, the app cancelled and re-posted it, and
 * SystemUI re-routed the alert to an old sibling. The stale-sibling REPLACE substituted the same,
 * already shown message, so it popped a second time (nine times in two minutes).
 */
class OneHeadsUpPerMessageTest {

    private val prefs = PrefsFacts(
        shadeEnabled = true,
        lockscreenEnabled = true,
        excludedApps = emptySet(),
        groupParentsEnabled = false,
        groupChildrenEnabled = false,
        headsupEnabled = true,
        headsupHooksDisabled = false,
    )

    private fun summary(now: Long) = FakeEntry(
        key = "0|com.chat|g:messages",
        summaryKey = "0|com.chat|g:messages",
        isSummary = true,
        pkg = "com.chat",
        groupKey = "0|com.chat|g:messages",
        whenMillis = now - 600_000,
        postTime = now - 600_000,
    )

    private fun child(group: FakeEntry, suffix: String, whenMillis: Long) = FakeEntry(
        key = "${group.key}|$suffix",
        summaryKey = group.key,
        pkg = group.pkg,
        groupKey = group.groupKey,
        whenMillis = whenMillis,
        postTime = whenMillis,
    )

    private class Setup(val e: ExpandEngineModel, val fresh: FakeEntry, val stale: FakeEntry)

    /** A fresh chat that already had its heads-up, then was cancelled and re-posted unchanged. */
    private fun shownThenReposted(): Setup {
        val e = ExpandEngineModel()
        val now = e.world.clock.wallClockMs
        e.prefs(prefs)
        val group = summary(now)
        val stale = child(group, "old", now - 3_000_000)
        val fresh = child(group, "laugh", now - 1_000)
        e.post(group)
        e.post(stale)
        e.post(fresh)
        val first = e.hudOffer(fresh)
        assertEquals("the message pops once", SpecDecision.ALLOW, first.decision)
        e.cancel(fresh)
        e.post(fresh) // same content, same `when`
        return Setup(e, fresh, stale)
    }

    @Test
    fun `a re-routed alert does not show an already shown message again`() {
        val s = shownThenReposted()
        val out = s.e.hudOffer(s.stale)
        assertEquals("no second pop through the sibling", SpecDecision.VETO, out.decision)
        assertEquals("shown exactly once", listOf(s.fresh.key), s.e.world.headsUp.showCalls)
    }

    @Test
    fun `the same message offered again is vetoed as a repeat`() {
        val s = shownThenReposted()
        val out = s.e.hudOffer(s.fresh)
        assertEquals(SpecDecision.VETO, out.decision)
        assertTrue("reason names the repeat", out.reason.contains("hud-repeat"))
        assertEquals("shown exactly once", listOf(s.fresh.key), s.e.world.headsUp.showCalls)
    }

    @Test
    fun `a new message in the same chat still pops`() {
        val s = shownThenReposted()
        val newer = s.fresh.copy(whenMillis = s.fresh.whenMillis + 500, postTime = s.fresh.postTime + 500)
        s.e.update(newer)
        val out = s.e.hudOffer(s.stale)
        assertEquals("the newer message replaces the stale offer", SpecDecision.REPLACE, out.decision)
        assertEquals(listOf(s.fresh.key, s.fresh.key), s.e.world.headsUp.showCalls)
    }

    @Test
    fun `a single offered twice is untouched`() {
        val e = ExpandEngineModel()
        val now = e.world.clock.wallClockMs
        e.prefs(prefs)
        val single = FakeEntry(key = "0|com.one|1|null|10", pkg = "com.one", whenMillis = now, postTime = now)
        e.post(single)
        assertEquals(SpecDecision.ALLOW, e.hudOffer(single).decision)
        e.cancel(single)
        e.post(single)
        assertEquals("singles keep the stock behaviour", SpecDecision.ALLOW, e.hudOffer(single).decision)
    }
}
