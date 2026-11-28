package io.github.kvmy666.autoexpand.hook.notif.spec

import io.github.kvmy666.autoexpand.hook.notif.PrefsFacts
import io.github.kvmy666.autoexpand.hook.notif.fake.FakeEntry
import io.github.kvmy666.autoexpand.hook.notif.fake.FakePinnedStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The R2 contract, run against the pure [ExpandEngine] core through [ExpandEngineModel].
 *
 * Only the helpers the new engine satisfies are called. `CT-D17`, `X12`, `H8` and every `LEG-*`
 * characterization encode deleted legacy behaviour (a rewrite without a newest guard, the absent
 * pinned setter, the 60 ms grouped post, the single process HUD slot) and are deliberately not
 * invoked here; their replacements are the `KF-*`, `M*`, `HUD-0ms` and `H15` cases below.
 */
class ExpandEngineContractTest : EngineContractTest({ ExpandEngineModel() }) {

    // ── existing good helpers ────────────────────────────────────────────────

    /** Shade single writer. */
    @Test
    fun `CT-D1 single expands in the shade and survives a render`() {
        assertD1ShadeSingleExpands()
    }

    /** Conversation rows keep the same shade contract. */
    @Test
    fun `CT-D3 conversation row expands in the shade`() {
        assertD1ShadeSingleExpands()
    }

    /** Group summary opens, children stay one-line. */
    @Test
    fun `CT-D4 group summary opens with one-line children`() {
        assertGroupOpenChildrenOneLine()
    }

    /** Children ON reconcile each child. */
    @Test
    fun `CT-D9 group children ON expand`() {
        assertD9ShadeGroupChildrenOnExpands()
    }

    /** The user's group collapse is remembered. */
    @Test
    fun `CT-D14 user group collapse is remembered`() {
        assertD14UserCollapseRemembered()
    }

    /** The stale sibling is replaced by the fresh chat. */
    @Test
    fun `CT-H9 stale sibling is replaced by the fresh chat`() {
        assertH9StaleSiblingThenFresh()
    }

    /** Fresh grouped content is allowed, a stale-only offer is vetoed. */
    @Test
    fun `CT-H10 fresh grouped content is allowed and a stale-only offer is vetoed`() {
        assertH10FreshAllowedStaleVetoed()
    }

    /** The swipe surface toggles without launching the app. */
    @Test
    fun `CT-H16 swipe toggles without launching the app`() {
        assertH16SwipeTogglesWithoutLaunch()
    }

    /** D2 / D3 — the silent and conversation rows share the single shade contract. */
    @Test
    fun `D2 D3 silent and conversation rows expand in the shade`() {
        assertD1ShadeSingleExpands()
    }

    /** D10 — an Android 16 auto-bundle behaves like any group summary. */
    @Test
    fun `D10 bundle summary opens with one-line children`() {
        assertGroupOpenChildrenOneLine(aggregate = true)
    }

    /**
     * D4 / D10 with the group-open layout contract: children stay collapsed, and the open-group
     * state change also reselects each child's layout once even with the children toggle OFF.
     * The reselect is not an expansion, so the "children not expanded" assertion counts only
     * non-reselect child writes.
     */
    private fun assertGroupOpenChildrenOneLine(aggregate: Boolean = false) {
        val e = engine()
        e.prefs(prefs(parents = true, children = false))
        val group = summary(aggregate = aggregate, key = "0|com.app|g:topic")
        val first = child(group, "one")
        val second = child(group, "two")
        e.post(group)
        e.post(first)
        e.post(second)

        val open = e.attach(group)
        assertEquals("D4: the summary opens its group", SpecDecision.EXPAND_GROUP, open.decision)
        assertTrue("D4: the group is open", rowOf(e, group.key).isGroupExpanded())
        assertFalse("D4: child one stays one-line", isExpanded(e, first.key))
        assertFalse("D4: child two stays one-line", isExpanded(e, second.key))
        assertEquals(
            "D4: children are not expanded with the children toggle off",
            0,
            e.writes.count {
                (it.key == first.key || it.key == second.key) && it.property != "reselectLayout"
            },
        )
        assertEquals(
            "D4: each child is reselected exactly once",
            setOf(first.key, second.key),
            e.writes.filter { it.property == "reselectLayout" }.map { it.key }.toSet(),
        )
        assertEquals(
            "D4: one reselect per child",
            2, e.writes.count { it.property == "reselectLayout" },
        )

        // Every summary render reaches the after-hook reconcile; it must not toggle the group shut,
        // and an already-open render is not a group state change, so it never reselects.
        val render = e.shadeSystemExpanded(group, false)
        assertEquals("D4: an open group stays open on render", SpecDecision.ALREADY_EXPANDED, render.decision)
        assertTrue("D4: still open", rowOf(e, group.key).isGroupExpanded())
        assertFalse("D4: children still one-line", isExpanded(e, first.key))
        assertTrue(
            "D4: a plain render does not reselect",
            e.writes.none { it.property == "reselectLayout" },
        )
    }

    /** D5 — parents toggle off. */
    @Test
    fun `D5 group parents off leaves the summary closed`() {
        assertD5ShadeParentsOff()
    }

    /** D6 — the first render arrives before the children attach. */
    @Test
    fun `D6 group opens once children attach`() {
        assertD6GroupNotReadyThenOpens()
    }

    /** D7 — a closed group's child stays one-line. */
    @Test
    fun `D7 group child of a closed group stays one-line`() {
        assertD7ShadeChildOfClosedGroupOneLine()
    }

    /** D11 — the same for an Android 16 auto-bundle child. */
    @Test
    fun `D11 bundle child stays one-line`() {
        assertD7ShadeChildOfClosedGroupOneLine(aggregate = true)
    }

    /** D12 — a lone group child is an ordinary single. */
    @Test
    fun `D12 lone group child expands as a single`() {
        assertD12ShadeLoneGroupChildExpands()
    }

    /** D15 — the user reopens the group and the memory clears. */
    @Test
    fun `D15 user reopen clears the collapse memory`() {
        assertD15UserReopenClearsMemory()
    }

    /** D16 — new content after a user collapse reopens the group. */
    @Test
    fun `D16 group update clears the user collapse`() {
        assertD16GroupUpdateClearsUserCollapse()
    }

    /** D19 — two quick shade cycles do not thrash. */
    @Test
    fun `D19 two shade cycles do not thrash`() {
        assertD19NoThrashAcrossTwoShadeCycles()
    }

    /** D24 — an excluded package is untouched in the shade. */
    @Test
    fun `D24 excluded app untouched in the shade`() {
        assertD24ShadeExcludedUntouched()
    }

    /** L1 — the lock-screen argument gate. */
    @Test
    fun `L1 lock-screen gate rewrites the keyguard argument`() {
        assertL1LsSingleGate()
    }

    /** L2 — the lock-screen toggle off. */
    @Test
    fun `L2 lockscreen toggle off leaves the row untouched`() {
        assertL2LsFeatureOff()
    }

    /** L3 — a group summary stays collapsed on the keyguard. */
    @Test
    fun `L3 group summary stays collapsed on the keyguard`() {
        assertL3LsGroupSummaryCollapsed()
    }

    /** L13 — the same for an Android 16 bundle summary. */
    @Test
    fun `L13 bundle summary stays collapsed on the keyguard`() {
        assertL3LsGroupSummaryCollapsed(aggregate = true)
    }

    /** L4 — a group child on the keyguard stays one line. */
    @Test
    fun `L4 group child stays one-line on the keyguard`() {
        assertL4LsGroupChildOneLine()
    }

    /** L6 — a shade-expanded row survives locking. */
    @Test
    fun `L6 expanded row survives lock`() {
        assertL6LsExpandedRowSurvivesLock()
    }

    /** L15 — an excluded app on the keyguard is untouched. */
    @Test
    fun `L15 excluded app untouched on the keyguard`() {
        assertL15LsExcludedUntouched()
    }

    /** X5 — every event is observable. */
    @Test
    fun `CT-X5 every event is observable`() {
        assertX10EveryEventIsObservableAndSingleWriter()
    }

    /** X10 — one writer per property, and no event is silent. */
    @Test
    fun `CT-X10 one writer per property and every event has a reason`() {
        assertX10EveryEventIsObservableAndSingleWriter()
    }

    /** X9 — one engine, one active writer. */
    @Test
    fun `CT-X9 one engine per surface`() {
        assertX9OneEnginePerSurface()
    }

    // ── the four owner bugs ──────────────────────────────────────────────────

    /**
     * H18 / H19 / D20 / D21 / L5 / L10 / L11 / L16 — the HUD exit must not poison the shade.
     *
     * Owner expectation: after a banner ends, opening the shade shows a stable expanded row and
     * nothing has recorded a user collapse (`mHasUserChangedExpansion` stays false).
     */
    @Test
    fun `KF-BUG1 unlock to shade keeps a stable expanded row`() {
        val e = engine()
        val now = e.world.clock.wallClockMs
        val note = single(whenMillis = now)
        e.prefs(prefs())
        e.post(note)
        e.update(note) // newest + expanded
        e.hudOffer(note)
        e.headsUp(note, true)
        e.pinned(note, true) // the 0 ms expansion, no post
        e.hudEnd(note)
        e.pinned(note, false)
        e.keyguard(false)
        e.shadeSystemExpanded(note, false)

        assertFalse(
            "KF-BUG1 (owner bug 1) — the HUD must not write a user collapse",
            rowOf(e, note.key).hasUserChangedExpansion,
        )
        assertTrue(
            "KF-BUG1 (owner bug 1) — the shade row is expanded and stable after unlock",
            isExpanded(e, note.key),
        )
    }

    /**
     * H15 / KF-BUG1 — production ends the HUD with `setHeadsUp(false)`. That hook must clear our
     * `mExpandedWhenPinned` once, leave user expansion untouched, and the following unpin must
     * not write a second clear.
     */
    @Test
    fun `HUD end clears the pin expansion once`() {
        val e = engine()
        val now = e.world.clock.wallClockMs
        val note = single(whenMillis = now)
        e.prefs(prefs())
        e.post(note)
        e.update(note)
        e.hudOffer(note)
        e.headsUp(note, true)
        e.pinned(note, true)

        val end = e.headsUp(note, false)
        assertEquals("HUD end: the pin clear is reported", "hud-end-clear", end.reason)
        assertEquals(
            "HUD end: exactly one HUD pin clear",
            1,
            e.writes.count {
                it.surface == Surface.HUD && it.property == "expandedWhenPinned" && it.value == false
            },
        )
        assertFalse(
            "HUD end: no SHADE user-collapse write",
            e.writes.any { it.surface == Surface.SHADE || it.property == "userExpansion" },
        )
        assertFalse("HUD end: no LS write", e.writes.any { it.surface == Surface.LS })
        assertFalse(
            "HUD end: user expansion stays untouched",
            rowOf(e, note.key).hasUserChangedExpansion,
        )

        e.pinned(note, false)
        assertFalse(
            "HUD end: the following unpin does not clear a second time",
            e.writes.any { it.surface == Surface.HUD && it.property == "expandedWhenPinned" },
        )
        assertFalse(
            "HUD end: the unpin keeps user expansion untouched",
            rowOf(e, note.key).hasUserChangedExpansion,
        )
    }

    /**
     * D17 / D18 / H24 / H25 — old rows must not self-expand.
     *
     * Owner expectation: only the newest key is expanded; a render of an older row changes
     * nothing.
     */
    @Test
    fun `KF-BUG2 only the newest row expands`() {
        val e = engine()
        val now = e.world.clock.wallClockMs
        val old = single("0|com.app|1|null|10", whenMillis = now)
        val fresh = single("0|com.app|2|null|11", whenMillis = now + 1_000)
        e.prefs(prefs())
        e.post(fresh)
        e.post(old)
        e.update(fresh)
        e.update(old)

        val attach = e.attach(old)
        assertEquals("KF-BUG2: the old cold attach defers", SpecDecision.DEFER, attach.decision)
        assertFalse("KF-BUG2: the old row is collapsed before the render", isExpanded(e, old.key))

        val render = e.shadeSystemExpanded(old, false)
        assertEquals("KF-BUG2: the old render is skipped", SpecDecision.SKIP, render.decision)
        assertTrue("KF-BUG2: the reason names the newest guard", render.reason.contains("not-newest"))
        assertTrue("KF-BUG2: the render writes nothing", e.writes.isEmpty())

        assertFalse("KF-BUG2: the old row stays collapsed", isExpanded(e, old.key))
        assertTrue("KF-BUG2: the newest row stays expanded", isExpanded(e, fresh.key))
    }

    /**
     * H15 / H18 / H7 / H10 — the banner must survive its own default timer.
     *
     * Owner expectation: expanding the HUD calls `mHeadsUpManager.setExpanded(true)` (which
     * cancels auto-removal) and no collapse write runs while the banner is visible.
     */
    @Test
    fun `KF-BUG3 heads up does not collapse by itself`() {
        val e = engine()
        val now = e.world.clock.wallClockMs
        val note = single(whenMillis = now)
        e.prefs(prefs())
        e.post(note)
        e.update(note)
        val row = rowOf(e, note.key)
        row.setSystemExpanded(false)
        row.resetUserExpansion()

        e.hudOffer(note)
        e.headsUp(note, true)
        e.pinned(note, true)

        assertTrue(
            "KF-BUG3 (owner bug 3) — the pinned banner is expanded",
            row.expandedWhenPinned || row.isShowingExpanded(),
        )
        assertTrue(
            "KF-BUG3 (owner bug 3) — auto-removal is cancelled",
            e.world.headsUp.isAutoRemovalCancelled(note.key),
        )
        assertNull(
            "KF-BUG3 (owner bug 3) — the banner is not auto-removed",
            e.world.headsUp.autoRemove(),
        )
        assertFalse(
            "KF-BUG3 (owner bug 3) — no user-expansion collapse write",
            e.writes.any { it.property == "userExpansion" && it.value == false },
        )
    }

    /**
     * H1–H4 / H8 / H12 / H23 / H26 — expanded at 0 ms.
     *
     * Owner expectation: the pin callback itself sets the expanded state; there is no 60 ms post
     * and no swallowed absent-setter throw.
     */
    @Test
    fun `KF-BUG4 HUD is expanded in the pin callback`() {
        val e = engine()
        val now = e.world.clock.wallClockMs
        val note = single(whenMillis = now)
        e.prefs(prefs())
        e.post(note)
        e.update(note)
        val row = rowOf(e, note.key)
        row.setSystemExpanded(false)
        row.resetUserExpansion()

        e.hudOffer(note)
        e.headsUp(note, true)
        val uptime = e.world.clock.uptimeMs
        e.pinned(note, true) // no Tick: the pin callback must be the writer

        assertEquals("KF-BUG4 (owner bug 4) — no time passes in the pin callback", uptime, e.world.clock.uptimeMs)
        assertTrue(
            "KF-BUG4 (owner bug 4) — expandedWhenPinned is set synchronously",
            row.expandedWhenPinned,
        )
    }

    // ── the deleted legacy mechanisms, replaced ─────────────────────────────

    /** No HUD arrow (and no pinned flag) exists before the banner starts. */
    @Test
    fun `M1 no pre-HUD click before the banner`() {
        val e = engine()
        val now = e.world.clock.wallClockMs
        val note = single(whenMillis = now)
        e.prefs(prefs())
        e.post(note)
        e.update(note)

        assertFalse(
            "M1: no HUD arrow write before the banner",
            e.writes.any { it.surface == Surface.HUD && it.property == "arrowExpand" },
        )
        assertFalse("M1: expandedWhenPinned is untouched", rowOf(e, note.key).expandedWhenPinned)

        e.pinned(note, true)
        assertTrue(
            "M1: the pin callback writes the arrow",
            e.writes.any { it.surface == Surface.HUD && it.property == "arrowExpand" },
        )
    }

    /** The newest slot is scoped per app/group; app B is never offered for app A's stale row. */
    @Test
    fun `M2 no cross-app promotion`() {
        val e = engine()
        val now = e.world.clock.wallClockMs
        e.prefs(prefs())
        val groupA = summary(key = "0|com.a|g:chat", pkg = "com.a", whenMillis = now - 300_000)
        val staleA = child(groupA, "stale", whenMillis = now - 120_000)
        val freshB = single("0|com.b|1|null|20", pkg = "com.b", whenMillis = now)
        e.post(groupA)
        e.post(staleA)
        e.post(freshB)
        e.update(freshB)
        e.update(staleA)

        val out = e.hudOffer(staleA)
        assertEquals("M2: the stale offer is vetoed", SpecDecision.VETO, out.decision)
        assertFalse(
            "M2: app B is never shown for app A's offer",
            e.world.headsUp.showCalls.contains(freshB.key),
        )
        assertTrue("M2: nothing was shown", e.world.headsUp.showCalls.isEmpty())
    }

    /** The pin callback is synchronous and cancels the manager's auto-removal. */
    @Test
    fun `HUD-0ms the pinned expansion is synchronous`() {
        val e = engine()
        val now = e.world.clock.wallClockMs
        val note = single(whenMillis = now)
        e.prefs(prefs())
        e.post(note)
        e.update(note)
        val row = rowOf(e, note.key)
        row.setSystemExpanded(false)
        row.resetUserExpansion()
        e.hudOffer(note)
        e.headsUp(note, true)

        val uptime = e.world.clock.uptimeMs
        e.pinned(note, true)
        assertEquals("HUD-0ms: no time passes in the callback", uptime, e.world.clock.uptimeMs)
        assertTrue(
            "HUD-0ms: auto-removal is cancelled",
            e.world.headsUp.isAutoRemovalCancelled(note.key),
        )
    }

    /** H21 — `expand_headsup_enabled=0`: the offer is stock, the pin writes nothing. */
    @Test
    fun `H21 headsup off leaves the banner stock`() {
        assertHudPrefsOff(prefs(headsup = false))
    }

    /** H22 — `disable_headsup_hooks_enabled=1`: the offer is stock, the pin writes nothing. */
    @Test
    fun `H22 kill switch on leaves the banner stock`() {
        assertHudPrefsOff(prefs(headsup = true, hooksDisabled = true))
    }

    /** A cancelled HUD must not keep deferring a later `EXPAND_GROUP`. */
    @Test
    fun `H15 cancel frees a later group expansion`() {
        val e = engine()
        val now = e.world.clock.wallClockMs
        e.prefs(prefs(parents = true, children = false))
        val group = summary(whenMillis = now - 1_000)
        val kid = child(group, "kid", whenMillis = now)
        val other = single("0|com.other|1|null|20", pkg = "com.other", whenMillis = now)
        e.post(group)
        e.post(kid)
        e.attach(group) // opens the group
        e.userArrow(group) // the user closes it again
        e.update(kid) // new content clears the collapse memory
        e.hudOffer(other) // an active HUD

        val deferred = e.attach(group)
        assertEquals("H15: an active HUD defers the group", SpecDecision.DEFER, deferred.decision)
        assertTrue("H15: the reason names the HUD", deferred.reason.contains("expand-group-hud"))

        e.cancel(other)
        val opened = e.attach(group)
        assertEquals(
            "H15: a cancelled HUD does not keep deferring",
            SpecDecision.EXPAND_GROUP, opened.decision,
        )
        assertTrue("H15: the group opens", rowOf(e, group.key).isGroupExpanded())
    }

    /**
     * D13 (c) — a `c:`-keyed child during the re-parent window is still a group child when the
     * package has a live summary, even though the pipeline says "not grouped" for a moment.
     */
    @Test
    fun `D13 c re-parent a c group key with a live summary is a child`() {
        val e = engine()
        val now = e.world.clock.wallClockMs
        e.prefs(prefs())
        val group = summary(whenMillis = now)
        val kid = FakeEntry(
            key = "0|com.app|1|null|42",
            summaryKey = group.key,
            pkg = "com.app",
            groupKey = "0|com.app|c:0channel_42",
            whenMillis = now,
            postTime = now,
        )
        e.post(group)
        e.post(kid)
        e.world.setPipelineGrouped(kid.key, false)

        val out = e.update(kid)
        assertEquals("D13c: the re-parented child is skipped", SpecDecision.SKIP, out.decision)
        assertTrue("D13c: the reason is a group child", out.reason.contains("groupchild"))
        assertFalse("D13c: the child stays one-line", isExpanded(e, kid.key))
    }

    // ── grouped-chat HUD and summary entry choice ────────────────────────────

    /**
     * H8 / M3 — the grouped chat is the fresh row: the auto pin path must expand it at 0 ms
     * instead of skipping it as a group child.
     */
    @Test
    fun `HUD grouped child expands at 0 ms`() {
        val e = engine()
        val now = e.world.clock.wallClockMs
        e.prefs(prefs())
        val group = summary(whenMillis = now - 1_000)
        val chat = child(group, "chat", whenMillis = now)
        e.post(group)
        e.post(chat)
        e.update(chat)

        val offer = e.hudOffer(chat)
        assertEquals("HUD grouped child: a fresh chat is allowed", SpecDecision.ALLOW, offer.decision)
        e.headsUp(chat, true)

        val uptime = e.world.clock.uptimeMs
        val pin = e.pinned(chat, true)
        assertEquals("HUD grouped child: the pin expands it", SpecDecision.EXPAND, pin.decision)
        assertEquals("HUD grouped child: no time passes", uptime, e.world.clock.uptimeMs)
        assertTrue(
            "HUD grouped child: expandedWhenPinned is set immediately",
            rowOf(e, chat.key).expandedWhenPinned,
        )
        assertTrue(
            "HUD grouped child: auto-removal is cancelled",
            e.world.headsUp.isAutoRemovalCancelled(chat.key),
        )
    }

    /** A summary offer is replaced by a fresh same-scope child (the stale/summary substitution). */
    @Test
    fun `HUD summary offer replaces with the fresh child`() {
        val e = engine()
        val now = e.world.clock.wallClockMs
        e.prefs(prefs())
        val group = summary(whenMillis = now - 1_000)
        val chat = child(group, "chat", whenMillis = now)
        e.post(group)
        e.post(chat)
        e.update(chat)

        val out = e.hudOffer(group)
        assertEquals(
            "HUD summary: the fresh child replaces the summary",
            SpecDecision.REPLACE, out.decision,
        )
        assertEquals(
            "HUD summary: exactly the child is shown",
            listOf(chat.key), e.world.headsUp.showCalls,
        )
    }

    /** A summary with no fresh child keeps the stock entry and starts no HUD lifecycle. */
    @Test
    fun `HUD summary offer without a child leaves stock`() {
        val e = engine()
        val now = e.world.clock.wallClockMs
        e.prefs(prefs())
        val group = summary(whenMillis = now)
        e.post(group)

        val offer = e.hudOffer(group)
        assertEquals("HUD summary stock: the offer is allowed", SpecDecision.ALLOW, offer.decision)
        assertEquals(
            "HUD summary stock: the reason is the summary path",
            "hud-summary-stock", offer.reason,
        )
        assertEquals(
            "HUD summary stock: the stock summary is shown",
            listOf(group.key), e.world.headsUp.showCalls,
        )

        val pin = e.pinned(group, true)
        assertEquals(
            "HUD summary stock: a summary is never arrow-expanded",
            SpecDecision.SKIP, pin.decision,
        )
        assertTrue("HUD summary stock: no write on pin", e.writes.isEmpty())
        assertFalse(
            "HUD summary stock: the summary is not expanded",
            rowOf(e, group.key).isExpanded(true),
        )
    }

    /** Swipe is a toggle: the pinned write is the distinct `arrowToggle` HUD property. */
    @Test
    fun `Swipe uses the HUD toggle property`() {
        val e = engine()
        val now = e.world.clock.wallClockMs
        val note = single(whenMillis = now)
        e.prefs(prefs())
        e.post(note)
        e.update(note)
        rowOf(e, note.key).setPinnedStatus(FakePinnedStatus.PinnedByUser)

        val out = e.swipe(note)
        assertEquals("Swipe: the gesture is handled", SpecDecision.SWIPED, out.decision)
        assertEquals(
            "Swipe: one HUD write",
            1, e.writes.size,
        )
        assertEquals("Swipe: the property is the toggle", "arrowToggle", e.writes.single().property)
        assertEquals("Swipe: on the HUD surface", Surface.HUD, e.writes.single().surface)
    }

    // ── shared body for H21/H22 ──────────────────────────────────────────────

    private fun assertHudPrefsOff(facts: PrefsFacts) {
        val e = engine()
        val now = e.world.clock.wallClockMs
        val note = single(whenMillis = now)
        e.prefs(facts)
        e.post(note)

        val offer = e.hudOffer(note)
        assertEquals("HUD prefs off: the offer is stock", SpecDecision.ALLOW, offer.decision)

        val pin = e.pinned(note, true)
        assertEquals("HUD prefs off: the pin is skipped", SpecDecision.SKIP, pin.decision)
        assertTrue("HUD prefs off: the pin writes nothing", e.writes.isEmpty())
        assertFalse("HUD prefs off: the row is not expanded", isExpanded(e, note.key))
    }
}
