package io.github.kvmy666.autoexpand.hook.notif.spec

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The four owner bugs, asserted as the **owner's** expected end state.
 *
 * The current engine does not satisfy them, so each test fails — that is the point. The normal
 * gate must stay green, so every test first calls
 * `Assume.assumeTrue(System.getenv("LEGACY_KNOWN_FAILURES") == "1")`; without the variable the
 * four methods are reported as *skipped*, not failed. The explicit run sets it.
 *
 * Each failure message names the owner bug and the ledger row(s) that cause it:
 *  - bug 1 → PL-15 (250 ms exit collapse), PL-10 (arrow collapse / keyguard), PL-11 (suppressor)
 *  - bug 2 → PL-49 (rewrite without a newest guard), PL-47 (reset reconcile), PL-53 (summary auto-open)
 *  - bug 3 → PL-11 (suppressed presenter), PL-15 (250 ms collapse)
 *  - bug 4 → PL-48 (absent pinned setter), PL-20 (60 ms post), PL-12 (grouped user setter)
 */
class LegacyKnownFailures {

    private fun engine() = LegacyEngineModel()

    private fun single(
        key: String = "0|com.app|1|null|10",
        whenMillis: Long = EngineContractTest.DEFAULT_WALL,
    ) = io.github.kvmy666.autoexpand.hook.notif.fake.FakeEntry(
        key = key,
        pkg = "com.app",
        whenMillis = whenMillis,
        postTime = whenMillis,
    )

    private fun rowOf(e: NotifEngineSpec, key: String) =
        e.world.row(key) ?: error("no fake row for $key")

    private fun isExpanded(e: NotifEngineSpec, key: String): Boolean =
        rowOf(e, key).isExpanded(true)

    /**
     * H18 / H19 / D20 / D21 / L5 / L10 / L11 / L16 — the HUD exit must not poison the shade.
     *
     * Owner expectation: after a banner ends, opening the shade shows a stable expanded row and
     * nothing has recorded a user collapse (`mHasUserChangedExpansion` stays false).
     */
    @Test
    fun `KF-BUG1 unlock to shade keeps a stable expanded row`() {
        assumeTrue(System.getenv("LEGACY_KNOWN_FAILURES") == "1")
        val e = engine()
        val now = e.world.clock.wallClockMs
        val note = single(whenMillis = now)
        e.prefs(
            io.github.kvmy666.autoexpand.hook.notif.PrefsFacts(
                shadeEnabled = true,
                lockscreenEnabled = true,
                excludedApps = emptySet(),
            ),
        )
        e.post(note)
        e.update(note) // newest + expanded
        e.hudOffer(note)
        e.headsUp(note, true)
        e.pinned(note, true) // the pinned path aborts, but the 60 ms arrow is still scheduled
        e.tick(60)
        e.hudEnd(note)
        e.tick(250) // the legacy exit collapse writes user state

        // Unlock and render the shade immediately after the HUD (the owner's repro).
        e.keyguard(false)
        e.shadeSystemExpanded(note, false)

        assertFalse(
            "KF-BUG1 (owner bug 1) — the HUD exit collapse must not write a user collapse; " +
                "ledger PL-15 (250 ms collapse) / PL-10 (arrow collapse) / PL-11 (suppressor)",
            rowOf(e, note.key).hasUserChangedExpansion,
        )
        assertTrue(
            "KF-BUG1 (owner bug 1) — the shade row must be expanded and stable after unlock; " +
                "ledger PL-15 / PL-10",
            isExpanded(e, note.key),
        )
    }

    /**
     * D17 / D18 / H24 / H25 (+ the aggregate render path) — old rows must not self-expand.
     *
     * Owner expectation: only the newest key is expanded; a render of an older row changes
     * nothing.
     */
    @Test
    fun `KF-BUG2 only the newest row expands`() {
        assumeTrue(System.getenv("LEGACY_KNOWN_FAILURES") == "1")
        val e = engine()
        val now = e.world.clock.wallClockMs
        val old = single("0|com.app|1|null|10", whenMillis = now)
        val fresh = single("0|com.app|2|null|11", whenMillis = now + 1_000)
        e.prefs(
            io.github.kvmy666.autoexpand.hook.notif.PrefsFacts(
                shadeEnabled = true,
                lockscreenEnabled = true,
                excludedApps = emptySet(),
            ),
        )
        // Fresh first: the old row is never the newest, so it stays collapsed until a render
        // touches it. That makes the failure attributable to the missing newest guard, not to
        // the row having been expanded as the first notification.
        e.post(fresh)
        e.post(old)
        e.update(fresh)
        e.update(old)
        e.attach(old) // cold trigger defers it

        assertTrue("KF-BUG2 precondition: the newest row is expanded", isExpanded(e, fresh.key))

        assertFalse(
            "KF-BUG2 precondition: the old row is collapsed before the render",
            isExpanded(e, old.key),
        )

        // A list render of the older row. Engine 2 rewrites the argument with no newest guard.
        e.shadeSystemExpanded(old, false)

        assertFalse(
            "KF-BUG2 (owner bug 2) — only the newest key may be expanded; the older row must not " +
                "self-expand on a render. Ledger PL-49 (no newest guard) / PL-47 (reset reconcile) " +
                "/ PL-53 (summary render auto-open, D18/aggregate)",
            isExpanded(e, old.key),
        )
        assertTrue("KF-BUG2: the newest row stays expanded", isExpanded(e, fresh.key))
    }

    /**
     * H15 / H18 / H7 / H10 — the banner must survive its own default timer.
     *
     * Owner expectation: expanding the HUD calls `mHeadsUpManager.setExpanded(true)` (which
     * cancels auto-removal) and no 250 ms collapse runs while the banner is visible.
     */
    @Test
    fun `KF-BUG3 heads up does not collapse by itself`() {
        assumeTrue(System.getenv("LEGACY_KNOWN_FAILURES") == "1")
        val e = engine()
        val now = e.world.clock.wallClockMs
        val note = single(whenMillis = now)
        e.prefs(
            io.github.kvmy666.autoexpand.hook.notif.PrefsFacts(
                shadeEnabled = true,
                lockscreenEnabled = true,
                excludedApps = emptySet(),
            ),
        )
        e.post(note)
        e.update(note)
        // Collapse the shade row without a user intent so the HUD arrow is the state writer.
        rowOf(e, note.key).setSystemExpanded(false)
        rowOf(e, note.key).resetUserExpansion()

        e.hudOffer(note)
        e.headsUp(note, true)
        e.tick(60)

        assertTrue("KF-BUG3 precondition: the banner looks expanded", isExpanded(e, note.key))
        assertFalse(
            "KF-BUG3 precondition: no exit collapse ran yet",
            e.writes.any { it.property == "userExpansion" && it.value == false },
        )

        assertTrue(
            "KF-BUG3 (owner bug 3) — the HUD's expansion must reach " +
                "mHeadsUpManager.setExpanded(true) and cancel auto-removal; ledger PL-11 " +
                "(suppressed presenter) / PL-15 (250 ms collapse)",
            e.world.headsUp.isAutoRemovalCancelled(note.key),
        )
        assertNull(
            "KF-BUG3 (owner bug 3) — the banner must not be auto-removed while visible; " +
                "ledger PL-11",
            e.world.headsUp.autoRemove(),
        )
    }

    /**
     * H1–H4 / H8 / H12 / H23 / H26 — expanded at 0 ms.
     *
     * Owner expectation: the pin/`setHeadsUp` callback itself sets the expanded state; there is
     * no 60 ms post and no swallowed absent-setter throw.
     */
    @Test
    fun `KF-BUG4 heads up is expanded in the pin callback`() {
        assumeTrue(System.getenv("LEGACY_KNOWN_FAILURES") == "1")
        val e = engine()
        val now = e.world.clock.wallClockMs
        val note = single(whenMillis = now)
        e.prefs(
            io.github.kvmy666.autoexpand.hook.notif.PrefsFacts(
                shadeEnabled = true,
                lockscreenEnabled = true,
                excludedApps = emptySet(),
            ),
        )
        e.post(note)
        e.update(note)
        // The row is collapsed when it enters the HUD (the owner's "first frame" case).
        rowOf(e, note.key).setSystemExpanded(false)
        rowOf(e, note.key).resetUserExpansion()

        e.hudOffer(note)
        e.headsUp(note, true)
        e.pinned(note, true) // no Tick: the 60 ms post must not be what expands it

        assertTrue(
            "KF-BUG4 (owner bug 4) — mExpandedWhenPinned / user-expanded must be set inside the " +
                "pin/setHeadsUp callback (0 ms), not after the 60 ms post and not skipped by the " +
                "absent setter. Ledger PL-48 (absent setter) / PL-20 (60 ms post) / PL-12 " +
                "(grouped user setter)",
            rowOf(e, note.key).expandedWhenPinned || isExpanded(e, note.key),
        )
    }
}
