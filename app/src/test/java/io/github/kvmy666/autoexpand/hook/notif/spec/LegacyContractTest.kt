package io.github.kvmy666.autoexpand.hook.notif.spec

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The contract, run against the **current** Engine 2 replay ([LegacyEngineModel]).
 *
 * Every test here is green by construction: the owner expectations the legacy engine already
 * satisfies live in [EngineContractTest]; the ones it does not are in `LegacyKnownFailures`
 * behind the `LEGACY_KNOWN_FAILURES=1` gate. The `LEG-*` tests are executable characterizations
 * of the patch mechanisms the ledger names (PL-15/20/21/23/25/26/28/35/48/53): they pin the
 * current step so the new engine has to state its replacement explicitly.
 *
 * One test per ledger test id (`CT-*` from `.pm/reports/R2/patch-ledger.md`, plus the `LEG-*`
 * ids).
 */
class LegacyContractTest : EngineContractTest({ LegacyEngineModel() }) {

    // ── CT ids named by the ledger ──────────────────────────────────────────

    /** PL-31/32 — shade single writer. */
    @Test
    fun `CT-D1 single expands in the shade and survives a render`() {
        assertD1ShadeSingleExpands()
    }

    /** PL-39 — conversation row keeps the shade contract; the line clamp is device-only. */
    @Test
    fun `CT-D3 conversation row expands in the shade`() {
        assertD1ShadeSingleExpands()
    }

    /** PL-53 / PL-05 — summary opens, children stay one-line. */
    @Test
    fun `CT-D4 group summary opens with one-line children`() {
        assertD4ShadeSummaryChildrenOneLine()
    }

    /** PL-09 — children ON reconcile each child. */
    @Test
    fun `CT-D9 group children ON expand`() {
        assertD9ShadeGroupChildrenOnExpands()
    }

    /** PL-19 — the user's group collapse is remembered. */
    @Test
    fun `CT-D14 user group collapse is remembered`() {
        assertD14UserCollapseRemembered()
    }

    /**
     * PL-49 — the shade rewrite has **no** newest guard.
     *
     * This is an executable characterization, not a green owner contract: the owner expectation
     * ("only the newest key expands") is asserted in `KF-BUG2`. A cold trigger defers the old
     * row, but the very next render rewrite expands it. The new engine must make this test's
     * second half false, at which point it moves to [EngineContractTest].
     */
    @Test
    fun `CT-D17 shade rewrite has no newest guard`() {
        val e = engine()
        val w = e.world
        val now = w.clock.wallClockMs
        e.prefs(prefs())
        val old = single("0|com.app|1|null|10", whenMillis = now)
        val fresh = single("0|com.app|2|null|11", whenMillis = now + 1_000)
        // The fresh row arrives first so the older row is never the newest: it stays collapsed
        // and the render rewrite is the only thing that could expand it.
        e.post(fresh)
        e.post(old)
        e.update(fresh)
        e.update(old)

        val defer = e.attach(old)
        assertEquals("PL-25: the cold trigger defers the older row", SpecDecision.DEFER, defer.decision)
        assertFalse("PL-25: cold attach did not expand it", isExpanded(e, old.key))

        val render = e.shadeSystemExpanded(old, false)
        assertEquals(
            "PL-49: the render rewrite has no newest guard (characterization)",
            SpecDecision.EXPAND, render.decision,
        )
        assertTrue(
            "PL-49 characterization: the older row is expanded by the render rewrite",
            isExpanded(e, old.key),
        )
        assertTrue("PL-49: the newest row is also expanded", isExpanded(e, fresh.key))
    }

    /** PL-16 — the stale sibling is replaced by the fresh chat. */
    @Test
    fun `CT-H9 stale sibling is replaced by the fresh chat`() {
        assertH9StaleSiblingThenFresh()
    }

    /** PL-17/18 — the read-only half of the HUD entry choice. */
    @Test
    fun `CT-H10 fresh grouped content is allowed and a stale-only offer is vetoed`() {
        assertH10FreshAllowedStaleVetoed()
    }

    /** PL-07/13/37/38/40/41 — the swipe surface. */
    @Test
    fun `CT-H16 swipe toggles without launching the app`() {
        assertH16SwipeTogglesWithoutLaunch()
    }

    /** PL-42/44 — Auto is the absent-pref answer; the legacy boolean migrates. */
    @Test
    fun `CT-X1 engine selection resolves auto and legacy`() {
        assertX1EngineAutoResolves()
    }

    /** PL-43 — an explicit mode always wins (the process cache is source-verified only). */
    @Test
    fun `CT-X3 engine selection is stable and explicit`() {
        assertX3EngineSelectionIsStable()
    }

    /** PL-45 — one observability layer: every event names its reason. */
    @Test
    fun `CT-X5 every event is observable`() {
        assertX10EveryEventIsObservableAndSingleWriter()
    }

    /** X10 — one writer per property, and no event is silent (the structural half of owner 8). */
    @Test
    fun `CT-X10 one writer per property and every event has a reason`() {
        assertX10EveryEventIsObservableAndSingleWriter()
    }

    /** PL-27/30 — both engines install, one is the effective writer. */
    @Test
    fun `CT-X9 one active writer per surface`() {
        assertX9OneActiveWriterPerSurface()
    }

    /** D2 / D3 — the silent and conversation rows share the single shade contract. */
    @Test
    fun `D2 D3 silent and conversation rows expand in the shade`() {
        assertD1ShadeSingleExpands()
    }

    /** D10 — an Android 16 auto-bundle behaves like any group summary. */
    @Test
    fun `D10 bundle summary opens with one-line children`() {
        assertD4ShadeSummaryChildrenOneLine(aggregate = true)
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

    /**
     * D19 — two quick shade cycles must not thrash.
     *
     * This is the housekeeping half (resetUserExpansion outside its contested window). The
     * 250 ms unlock conflict that owner bug 1 is about is `KF-BUG1`.
     */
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

    /**
     * H8 — a grouped child HUD is expanded by the grouped 60 ms post.
     *
     * Characterization of the legacy timing (`NotifEngineV2.kt:866-886`): the owner's 0 ms
     * expectation for this path is `KF-BUG4`; the row shape itself is DEV-H8.
     */
    @Test
    fun `H8 grouped child HUD expands on the 60 ms post`() {
        val e = engine()
        val w = e.world
        val now = w.clock.wallClockMs
        val group = summary(whenMillis = now)
        val kid = child(group, "chat", whenMillis = now)
        e.prefs(prefs(children = false))
        e.post(group)
        e.post(kid)
        e.update(kid) // newest; the closed-group child stays one-line
        assertFalse("H8: precondition, collapsed", isExpanded(e, kid.key))

        e.hudOffer(kid)
        val scheduled = e.headsUp(kid, true)
        assertEquals("H8: the grouped path is scheduled", SpecDecision.SCHEDULED, scheduled.decision)
        assertTrue("H8: the grouped reason names the post", scheduled.reason.contains("grouped"))
        assertFalse("H8: nothing before the post", isExpanded(e, kid.key))

        e.tick(60)
        assertTrue("H8: the grouped setter ran at 60 ms", isExpanded(e, kid.key))
    }

    /** X12 — the absent pinned setter is logged, not swallowed. */
    @Test
    fun `X12 pinned setter absence is logged`() {
        assertX12PinnedSetterAbsenceLogged()
    }

    // ── LEG ids named by the ledger ─────────────────────────────────────────

    /** PL-25 — the newest slot is per-event, strictly newer, and no clear on cancel. */
    @Test
    fun `LEG-COLD-NEWEST strict when and cold-trigger defer`() {
        val e = engine()
        val w = e.world
        val now = w.clock.wallClockMs
        e.prefs(prefs())
        val old = single("0|com.app|1|null|10", whenMillis = now)
        val fresh = single("0|com.app|2|null|11", whenMillis = now + 1_000)
        val equal = single("0|com.app|3|null|12", whenMillis = now + 1_000)
        e.post(old)
        e.update(old)
        e.post(fresh)
        e.update(fresh)
        e.post(equal)

        val older = e.attach(old)
        assertEquals("an older row defers on a cold trigger", SpecDecision.DEFER, older.decision)
        val tie = e.update(equal)
        assertEquals(
            "an equal `when` does not promote the new key (strict >)",
            SpecDecision.DEFER, tie.decision,
        )
        assertFalse("the tie row is not expanded", isExpanded(e, equal.key))
        assertTrue("the strictly newer row stays expanded", isExpanded(e, fresh.key))
        // No clear on cancel: the newest slot survives a cancel.
        e.cancel(fresh)
        assertEquals(
            "a cancel leaves the newest slot alone",
            SpecDecision.DEFER, e.attach(old).decision,
        )
    }

    /** PL-31/49 — the four rewrite branches. */
    @Test
    fun `LEG-SYSEXP-REWRITE expand is rewritten, skip is not`() {
        val expand = engine()
        expand.prefs(prefs())
        val note = single()
        expand.post(note)
        expand.update(note)
        val rewritten = expand.shadeSystemExpanded(note, false)
        assertEquals("expand is rewritten", SpecDecision.EXPAND, rewritten.decision)
        assertTrue("the system flag is set", rowOf(expand, note.key).isSystemExpanded)

        val skip = engine()
        skip.prefs(prefs(excluded = setOf("com.app")))
        skip.post(note)
        skip.update(note) // post-token: skip
        val skipped = skip.shadeSystemExpanded(note, false)
        assertEquals("an excluded row is not rewritten", SpecDecision.SKIP, skipped.decision)
        assertEquals(
            "no shade write on skip",
            0, skip.writes.count { it.surface == Surface.SHADE },
        )

        val summaryEngine = engine()
        summaryEngine.prefs(prefs(parents = true))
        val group = summary()
        summaryEngine.post(group)
        summaryEngine.attach(group) // opens via the after-hook
        val summaryRender = summaryEngine.shadeSystemExpanded(group, false)
        assertEquals("a summary render opens via the after-hook", SpecDecision.ALREADY_EXPANDED, summaryRender.decision)
        assertEquals(
            "the summary's own content is never set",
            0, summaryEngine.writes.count { it.surface == Surface.SHADE },
        )
    }

    /** PL-20 — the single HUD arrow is a +60 ms post, not synchronous. */
    @Test
    fun `LEG-HUD-60 single HUD arrow runs at 60 ms`() {
        val e = engine()
        val w = e.world
        val note = single()
        e.prefs(prefs())
        e.post(note)
        e.update(note)
        // Put the row back to collapsed without a user intent, so the 60 ms click is what expands it.
        val row = rowOf(e, note.key)
        row.setSystemExpanded(false)
        row.resetUserExpansion()

        e.hudOffer(note)
        val scheduled = e.headsUp(note, true)
        assertEquals("the HUD schedules the arrow", SpecDecision.SCHEDULED, scheduled.decision)
        assertTrue("the +60 ms post is named", scheduled.reason.endsWith("60"))
        assertFalse("nothing expands before the post runs", isExpanded(e, note.key))

        e.tick(60)
        assertTrue("the arrow ran after 60 ms", isExpanded(e, note.key))
    }

    /** PL-15 — the HUD exit always writes user-collapse state after 250 ms. */
    @Test
    fun `LEG-HUD-EXIT-250 exit collapse poisons user expansion`() {
        val e = engine()
        val w = e.world
        val note = single()
        e.prefs(prefs())
        e.post(note)
        e.update(note)
        val row = rowOf(e, note.key)
        row.setSystemExpanded(false)
        row.resetUserExpansion()

        e.hudOffer(note)
        e.headsUp(note, true)
        e.tick(60)
        assertTrue("precondition, the HUD row is expanded", isExpanded(e, note.key))

        val exit = e.hudEnd(note)
        assertEquals("the exit collapse is scheduled", SpecDecision.SCHEDULED, exit.decision)
        assertTrue("the +250 ms post is named", exit.reason.endsWith("250"))
        assertTrue("nothing collapses before the post runs", isExpanded(e, note.key))

        e.tick(250)
        assertFalse("the exit collapse closes the row", isExpanded(e, note.key))
        assertTrue(
            "the exit collapse sets mHasUserChangedExpansion (the poisoning)",
            row.hasUserChangedExpansion,
        )
    }

    /** PL-21 / PL-28 — one process-wide HUD slot, overwritten by the next banner. */
    @Test
    fun `LEG-HUDKEY one global HUD slot`() {
        val e = engine()
        val w = e.world
        val now = w.clock.wallClockMs
        e.prefs(prefs())
        val first = single("0|com.app|1|null|10", whenMillis = now)
        val second = single("0|com.app|2|null|11", whenMillis = now + 1_000)
        e.post(first)
        e.update(first)
        e.post(second)
        e.update(second)

        e.hudOffer(first)
        e.headsUp(first, true) // not newest: records the slot, then skips
        assertTrue(
            "the slot is recorded before the newest check",
            e.writes.any { it.property == "hudKey" && it.value == first.key },
        )

        e.hudOffer(second)
        e.headsUp(second, true)
        assertTrue(
            "the second banner overwrites the one slot",
            e.writes.any { it.property == "hudKey" && it.value == second.key },
        )
        e.headsUp(first, false)
        assertEquals(
            "ending the first banner cannot clear the second's slot",
            0, e.writes.count { it.property == "hudKey" && it.value == null },
        )
    }

    /** PL-35 / PL-48 — the absent pinned setter aborts the whole pin block. */
    @Test
    fun `LEG-PIN-ABSENT pinned setter throws and writes nothing`() {
        val e = engine()
        val w = e.world
        val note = single()
        e.prefs(prefs())
        e.post(note)
        e.update(note)
        e.hudOffer(note)
        e.headsUp(note, true)

        val pin = e.pinned(note, true)
        assertEquals("the pin path reports the absent setter", SpecDecision.PIN_SETTER_ABSENT, pin.decision)
        assertTrue("nothing after the throw runs", e.writes.isEmpty())
        assertFalse("the pinned flag is untouched", rowOf(e, note.key).expandedWhenPinned)
        assertFalse("the system flag is untouched", rowOf(e, note.key).isSystemExpanded)
    }

    /** PL-23 / PL-47 — resetUserExpansion is present and its after-hook re-expands old rows. */
    @Test
    fun `LEG-RESET-RECONCILE reset after-hook expands an old row`() {
        val e = engine()
        val w = e.world
        val now = w.clock.wallClockMs
        e.prefs(prefs())
        val old = single("0|com.app|1|null|10", whenMillis = now)
        val fresh = single("0|com.app|2|null|11", whenMillis = now + 1_000)
        e.post(fresh)
        e.post(old)
        e.update(fresh)
        e.update(old)
        assertEquals("precondition, the old update defers", SpecDecision.DEFER, e.update(old).decision)
        assertEquals("precondition, cold attach defers", SpecDecision.DEFER, e.attach(old).decision)
        assertFalse("precondition, old row collapsed", isExpanded(e, old.key))

        val reset = e.resetUserExpansion(old)
        assertEquals(
            "resetUserExpansion is not a cold trigger, so reconcile expands",
            SpecDecision.EXPAND, reset.decision,
        )
        assertTrue("the old row is expanded by the reset after-hook", isExpanded(e, old.key))
    }

    /** PL-53 — every summary render reaches ExpandGroup, and a second render does not toggle shut. */
    @Test
    fun `LEG-GROUP-AUTOOPEN every summary render opens the group`() {
        val e = engine()
        e.prefs(prefs(parents = true))
        val group = summary()
        e.post(group)
        assertEquals("the first render opens", SpecDecision.EXPAND_GROUP, e.attach(group).decision)
        assertTrue("the group is open", rowOf(e, group.key).isGroupExpanded())
        assertEquals(
            "the next render is AlreadyExpanded, not a toggle",
            SpecDecision.ALREADY_EXPANDED, e.attach(group).decision,
        )
        assertTrue("still open", rowOf(e, group.key).isGroupExpanded())
    }

    /** PL-26 — our arrow clicks never reach the presenter; a user tap does. */
    @Test
    fun `LEG-SUPPRESSOR our clicks do not call the presenter`() {
        val e = engine()
        val w = e.world
        val note = single()
        e.prefs(prefs())
        e.post(note)
        e.update(note)
        val row = rowOf(e, note.key)
        row.setSystemExpanded(false)
        row.resetUserExpansion()

        e.hudOffer(note)
        e.headsUp(note, true)
        e.tick(60)
        assertTrue("our HUD arrow expanded the row", isExpanded(e, note.key))
        assertTrue(
            "the presenter was never called for our attributed click",
            w.presenter.calls.isEmpty(),
        )

        e.userArrow(note)
        assertFalse("a real user tap does reach the presenter", w.presenter.calls.isEmpty())
    }
}
