package io.github.kvmy666.autoexpand.hook.notif.spec

import io.github.kvmy666.autoexpand.hook.notif.EngineSelection
import io.github.kvmy666.autoexpand.hook.notif.PrefsFacts
import io.github.kvmy666.autoexpand.hook.notif.fake.FakeEntry
import io.github.kvmy666.autoexpand.hook.notif.fake.FakePinnedStatus
import io.github.kvmy666.autoexpand.hook.notif.fake.FakeRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

/**
 * The owner-expected end state for every JVM-expressible row of
 * `.pm/reports/REV1/scenarios.md`, grouped by surface (HUD / shade / lock screen / cross).
 *
 * Abstract and parameterised by an [EngineFactory], so the same expectations run against
 * [LegacyEngineModel] today and against the new engine later. Each helper cites the scenario id
 * and the owner expectation it encodes. A helper only carries expectations the current engine
 * satisfies; owner bugs 1–4 are asserted in `LegacyKnownFailures` instead (CT-X10 keeps the
 * boundary explicit).
 *
 * Conventions:
 *  - every helper builds a fresh engine, so tests cannot leak the single HUD slot or collapse
 *    memory into each other;
 *  - "expanded" means the honest read `isExpanded(allowOnKeyguard = true)` (ROW:1515-1523);
 *  - a *group child* is asserted on its own expansion, never on the summary's height.
 */
abstract class EngineContractTest(private val factory: EngineFactory) {

    protected fun engine(): NotifEngineSpec = factory()

    // ── fixtures ─────────────────────────────────────────────────────────────

    protected fun prefs(
        shade: Boolean = true,
        lockscreen: Boolean = true,
        excluded: Set<String> = emptySet(),
        parents: Boolean = false,
        children: Boolean = false,
        headsup: Boolean = true,
        hooksDisabled: Boolean = false,
    ): PrefsFacts = PrefsFacts(
        shadeEnabled = shade,
        lockscreenEnabled = lockscreen,
        excludedApps = excluded,
        groupParentsEnabled = parents,
        groupChildrenEnabled = children,
        headsupEnabled = headsup,
        headsupHooksDisabled = hooksDisabled,
    )

    /**
     * A standalone notification. `when` is the message timestamp the freshness rule reads
     * (`Notification.when`); `postTime` is the fallback (`NotifEngineV2.kt:164-170`).
     */
    protected fun single(
        key: String = "0|com.app|1|null|10",
        pkg: String = "com.app",
        whenMillis: Long = DEFAULT_WALL,
    ): FakeEntry = FakeEntry(
        key = key,
        pkg = pkg,
        whenMillis = whenMillis,
        postTime = whenMillis,
    )

    /** A group summary (app group or Android 16 auto-bundle). */
    protected fun summary(
        key: String = "0|com.app|g:chat",
        pkg: String = "com.app",
        whenMillis: Long = DEFAULT_WALL,
        aggregate: Boolean = false,
    ): FakeEntry {
        val groupKey = if (aggregate) "$key|g:Aggregate_AlertingSection" else key
        return FakeEntry(
            key = key,
            summaryKey = key,
            isSummary = true,
            pkg = pkg,
            groupKey = groupKey,
            whenMillis = whenMillis,
            postTime = whenMillis,
        )
    }

    /** A child of [parent]'s group. */
    protected fun child(
        parent: FakeEntry,
        suffix: String = "child",
        whenMillis: Long = DEFAULT_WALL,
    ): FakeEntry = FakeEntry(
        key = "${parent.key}|$suffix",
        summaryKey = parent.key,
        pkg = parent.pkg,
        groupKey = parent.groupKey,
        whenMillis = whenMillis,
        postTime = whenMillis,
    )

    protected fun rowOf(engine: NotifEngineSpec, key: String): FakeRow =
        engine.world.row(key) ?: error("no fake row for $key")

    protected fun isExpanded(engine: NotifEngineSpec, key: String): Boolean =
        rowOf(engine, key).isExpanded(true)

    // ═══════════════════════════════════════════════════════════════════════
    // HUD surface
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * H9 — "stale sibling present: the fresh chat HUDs, the stale one never does".
     *
     * Owner expectation: the HUD manager is offered the newest fresh child, not the stale
     * sibling (`NotifEngineV2.kt:947-962`, AGENTS user-confirmed).
     */
    protected fun assertH9StaleSiblingThenFresh() {
        val e = engine()
        val w = e.world
        val now = w.clock.wallClockMs
        e.prefs(prefs())

        val group = summary(whenMillis = now - 300_000)
        val stale = child(group, "stale", whenMillis = now - 120_000)
        val fresh = child(group, "fresh", whenMillis = now)
        e.post(group)
        e.post(stale)
        e.post(fresh)
        e.update(stale) // newest = stale first
        e.update(fresh) // strictly newer `when` promotes the fresh chat

        val out = e.hudOffer(stale)
        assertEquals("H9: a stale offer must be replaced", SpecDecision.REPLACE, out.decision)
        assertTrue("H9: the replace is logged", out.logLine.contains("replace stale"))
        assertTrue("H9: the fresh chat is shown", w.headsUp.contains(fresh.key))
        assertFalse("H9: the stale sibling is never shown", w.headsUp.contains(stale.key))
        assertEquals("H9: exactly one HUD entry was created", listOf(fresh.key), w.headsUp.showCalls)
    }

    /**
     * H10 (read-only half) — "new content HUDs; the old one must not".
     *
     * A fresh grouped child is allowed and a stale-only offer is vetoed to no HUD. The
     * "no HUD at all after >60 s with no newer entry" half is a legacy gap and lives on the
     * device row DEV-H10.
     */
    protected fun assertH10FreshAllowedStaleVetoed() {
        val allowed = engine()
        allowed.prefs(prefs())
        val now = allowed.world.clock.wallClockMs
        val group = summary(whenMillis = now)
        val chat = child(group, "chat", whenMillis = now)
        allowed.post(chat)
        allowed.update(chat)
        val allow = allowed.hudOffer(chat)
        assertEquals("H10: fresh grouped content is allowed", SpecDecision.ALLOW, allow.decision)
        assertTrue("H10: the fresh chat is shown", allowed.world.headsUp.contains(chat.key))

        val vetoed = engine()
        vetoed.prefs(prefs())
        val g2 = summary(whenMillis = now)
        val old = child(g2, "old", whenMillis = now - 120_000)
        vetoed.post(g2)
        vetoed.post(old)
        vetoed.update(old)
        val veto = vetoed.hudOffer(old)
        assertEquals("H10: a stale-only offer is vetoed", SpecDecision.VETO, veto.decision)
        assertTrue("H10: the stale chat never HUDs", vetoed.world.headsUp.showCalls.isEmpty())
    }

    /**
     * X12 — "setExpandedWhenPinned absent: the absence is logged, not swallowed".
     *
     * Owner expectation for item 8: the pin path must not fail silently. The pinned path cannot
     * write because the setter is absent (EVIDENCE.md:21); the owner's 0 ms expansion is
     * asserted in `KF-BUG4`.
     */
    protected fun assertX12PinnedSetterAbsenceLogged() {
        val e = engine()
        val w = e.world
        val now = w.clock.wallClockMs
        val chat = single(whenMillis = now)
        e.prefs(prefs())
        e.post(chat)
        e.update(chat)
        e.hudOffer(chat)
        e.headsUp(chat, true)

        val pin = e.pinned(chat, true)
        assertEquals(
            "X12: the pinned path must report the absent setter",
            SpecDecision.PIN_SETTER_ABSENT, pin.decision,
        )
        assertTrue("X12: the reason names the missing method", pin.reason.contains("setter"))
        assertFalse(
            "X12: no setSystemExpanded write can come from the aborted pin block",
            e.writes.any { it.surface == Surface.SHADE && it.property == "isSystemExpanded" },
        )
        assertFalse("X12: the pinned flag is not written directly", rowOf(e, chat.key).expandedWhenPinned)
    }

    // ═══════════════════════════════════════════════════════════════════════
    // Shade surface
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * D1 / D2 / D3 — "single posted into an open shade: expanded and stable".
     *
     * The arrival expands it; the next render's `setSystemExpanded(false)` is rewritten to true
     * (`NotifEngineV2.kt:466-497`) and does not collapse it again. D3's line clamp is not row
     * state (device DEV-D3).
     */
    protected fun assertD1ShadeSingleExpands() {
        val e = engine()
        val w = e.world
        e.prefs(prefs())
        val note = single()
        e.post(note)
        val arrival = e.update(note)
        assertEquals("D1: the single expands", SpecDecision.EXPAND, arrival.decision)
        assertTrue("D1: expanded after arrival", isExpanded(e, note.key))

        val render = e.shadeSystemExpanded(note, false)
        assertEquals("D1: the render write is rewritten", SpecDecision.EXPAND, render.decision)
        assertTrue("D1: still expanded after a render", isExpanded(e, note.key))
        assertTrue("D1: the system flag is set", rowOf(e, note.key).isSystemExpanded)
        assertEquals(
            "D1: the rewrite is the only SHADE writer for that property",
            1,
            e.writes.count { it.surface == Surface.SHADE && it.property == "isSystemExpanded" },
        )

        // A second render is idempotent.
        e.shadeSystemExpanded(note, false)
        assertTrue("D1: stable across renders", isExpanded(e, note.key))
    }

    /**
     * D4 / D10 — "group summary: parent open, children one-line".
     *
     * The summary's real arrow opens the group; with `expand_group_children_enabled=0` no child
     * is written (`NotifEngineV2.kt:387-392,402-407`). A later render keeps it open
     * (`AlreadyExpanded`, `:274-283`). [aggregate] exercises the Android 16 bundle key (D10).
     */
    protected fun assertD4ShadeSummaryChildrenOneLine(aggregate: Boolean = false) {
        val e = engine()
        val w = e.world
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
            "D4: children are not written with the children toggle off",
            0,
            e.writes.count { it.key == first.key || it.key == second.key },
        )

        // Every summary render reaches the after-hook reconcile; it must not toggle the group shut.
        val render = e.shadeSystemExpanded(group, false)
        assertEquals("D4: an open group stays open on render", SpecDecision.ALREADY_EXPANDED, render.decision)
        assertTrue("D4: still open", rowOf(e, group.key).isGroupExpanded())
        assertFalse("D4: children still one-line", isExpanded(e, first.key))
    }

    /** D7 / D11 — "child of a closed group, children OFF: one line". */
    protected fun assertD7ShadeChildOfClosedGroupOneLine(aggregate: Boolean = false) {
        val e = engine()
        e.prefs(prefs(children = false))
        val group = summary(aggregate = aggregate, key = "0|com.app|g:closed")
        val kid = child(group, "kid")
        e.post(group) // registered so the pipeline says "group child"; never opened
        e.post(kid)

        val out = e.update(kid)
        assertEquals("D7: a closed-group child is skipped", SpecDecision.SKIP, out.decision)
        assertTrue("D7: the reason is the group child", out.reason.contains("groupchild"))
        assertFalse("D7: the child stays one-line", isExpanded(e, kid.key))
        assertFalse("D7: the group is still closed", rowOf(e, group.key).isGroupExpanded())
    }

    /**
     * D12 — "lone group child, no summary: an ordinary single, expanded".
     *
     * `pipelineGrouped=false` and no live summary makes `isGroupChild=false`
     * (`ExpandPolicy.kt:100-105`), so the single rules apply.
     */
    protected fun assertD12ShadeLoneGroupChildExpands() {
        val e = engine()
        e.prefs(prefs())
        val lone = FakeEntry(
            key = "0|com.app|g:lone",
            summaryKey = "0|com.app|g:lone",
            pkg = "com.app",
            groupKey = "0|com.app|g:lone",
            whenMillis = DEFAULT_WALL,
            postTime = DEFAULT_WALL,
        )
        e.post(lone)
        // The cold trigger defers it as group-forming (the group key still looks grouped), so
        // the open-shade render is the writer that classifies it as an ordinary single.
        e.update(lone)
        val out = e.shadeSystemExpanded(lone, false)
        assertEquals("D12: a lone child is an ordinary single", SpecDecision.EXPAND, out.decision)
        assertTrue("D12: it expands", isExpanded(e, lone.key))
    }

    /**
     * D14 — "user taps the summary arrow closed: it stays closed".
     *
     * The group-memory observer records the user collapse (`NotifEngineV2.kt:1184-1213`) and the
     * policy returns `Skip(UserCollapsed)` (`ExpandPolicy.kt:247`) on the next render.
     */
    protected fun assertD14UserCollapseRemembered() {
        val e = engine()
        e.prefs(prefs(parents = true))
        val group = summary()
        e.post(group)
        e.attach(group)
        assertTrue("D14: precondition, the group is open", rowOf(e, group.key).isGroupExpanded())

        e.userArrow(group)
        assertFalse("D14: the user closed the group", rowOf(e, group.key).isGroupExpanded())

        val next = e.attach(group)
        assertEquals("D14: the next render respects the user", SpecDecision.SKIP, next.decision)
        assertTrue("D14: the reason is user-collapsed", next.reason.contains("usercollapsed"))
        assertFalse("D14: it stays closed", rowOf(e, group.key).isGroupExpanded())
    }

    /**
     * D15 — "the user reopens it: it opens and the memory is cleared".
     */
    protected fun assertD15UserReopenClearsMemory() {
        val e = engine()
        e.prefs(prefs(parents = true))
        val group = summary()
        e.post(group)
        e.attach(group)
        e.userArrow(group) // close + memory
        assertFalse("D15: closed", rowOf(e, group.key).isGroupExpanded())

        e.userArrow(group) // reopen -> memory cleared
        assertTrue("D15: reopened", rowOf(e, group.key).isGroupExpanded())
        val next = e.attach(group)
        assertEquals("D15: the render is a no-op", SpecDecision.ALREADY_EXPANDED, next.decision)
        assertTrue("D15: it stays open", rowOf(e, group.key).isGroupExpanded())
    }

    /**
     * D16 — "an app update after a user collapse reopens the group (new content)".
     *
     * `onNotificationUpdated` clears the collapse memory before reconcile
     * (`NotifEngineV2.kt:541`, `RowStateStore.kt:130-133`).
     */
    protected fun assertD16GroupUpdateClearsUserCollapse() {
        val e = engine()
        e.prefs(prefs(parents = true))
        val group = summary()
        e.post(group)
        e.attach(group)
        e.userArrow(group)
        assertFalse("D16: closed by the user", rowOf(e, group.key).isGroupExpanded())

        val update = e.update(group)
        assertEquals("D16: new content reopens", SpecDecision.EXPAND_GROUP, update.decision)
        assertTrue("D16: open again", rowOf(e, group.key).isGroupExpanded())
    }

    /**
     * D6 — "first render before the children attach: open once they exist".
     *
     * `Skip(GroupNotReady)` (`ExpandPolicy.kt:245`), then the later render opens it.
     */
    protected fun assertD6GroupNotReadyThenOpens() {
        val e = engine()
        e.prefs(prefs(parents = true))
        val group = summary()
        e.post(group)
        rowOf(e, group.key).isSummaryWithChildren = false // children have not adopted yet

        val early = e.attach(group)
        assertEquals("D6: not ready is a skip", SpecDecision.SKIP, early.decision)
        assertTrue("D6: the reason is group-not-ready", early.reason.contains("groupnotready"))
        assertFalse("D6: nothing was opened", rowOf(e, group.key).isGroupExpanded())

        rowOf(e, group.key).isSummaryWithChildren = true // children attached
        val later = e.attach(group)
        assertEquals("D6: a later render opens it", SpecDecision.EXPAND_GROUP, later.decision)
        assertTrue("D6: the group is open", rowOf(e, group.key).isGroupExpanded())
    }

    /**
     * D5 — "group parents OFF: the summary stays closed".
     */
    protected fun assertD5ShadeParentsOff() {
        val e = engine()
        e.prefs(prefs(parents = false))
        val group = summary()
        e.post(group)
        val out = e.attach(group)
        assertEquals("D5: parents off skips the summary", SpecDecision.SKIP, out.decision)
        assertTrue("D5: the reason is group-parents-off", out.reason.contains("groupparentsoff"))
        assertFalse("D5: the group is closed", rowOf(e, group.key).isGroupExpanded())
    }

    /**
     * D24 — "excluded package: untouched in the shade".
     */
    protected fun assertD24ShadeExcludedUntouched() {
        val e = engine()
        e.prefs(prefs(excluded = setOf("com.app")))
        val note = single()
        e.post(note)
        val out = e.update(note)
        assertEquals("D24: an excluded app is skipped", SpecDecision.SKIP, out.decision)
        assertTrue("D24: the reason is package-excluded", out.reason.contains("pkgexcluded"))
        assertFalse("D24: the row is untouched", isExpanded(e, note.key))
        assertEquals("D24: no shade write", 0, e.writes.count { it.surface == Surface.SHADE })
    }

    /**
     * D9 — "group open, children ON: each child expands".
     */
    protected fun assertD9ShadeGroupChildrenOnExpands() {
        val e = engine()
        e.prefs(prefs(parents = true, children = true))
        val group = summary()
        val first = child(group, "one")
        val second = child(group, "two")
        e.post(group)
        e.post(first)
        e.post(second)

        val out = e.attach(group)
        assertEquals("D9: the summary opens", SpecDecision.EXPAND_GROUP, out.decision)
        assertTrue("D9: the group is open", rowOf(e, group.key).isGroupExpanded())
        assertTrue("D9: child one expands", isExpanded(e, first.key))
        assertTrue("D9: child two expands", isExpanded(e, second.key))
    }

    // ═══════════════════════════════════════════════════════════════════════
    // Lock-screen surface
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * L1 — "single posted while locked: expanded in place, no locked-shade transition".
     *
     * The engine rewrites only the `isExpanded(allowOnKeyguard)` argument
     * (`NotifEngineV2.kt:434-459`); `shouldShowPublic()` stays in front.
     */
    protected fun assertL1LsSingleGate() {
        val e = engine()
        e.prefs(prefs(lockscreen = true))
        val note = single()
        e.post(note)
        e.update(note) // expansion + LS token
        rowOf(e, note.key).onKeyguard = true
        e.keyguard(true)

        val read = e.systemIsExpanded(note, false)
        assertEquals("L1: the argument is rewritten", SpecDecision.READ_REWRITTEN, read.decision)
        assertTrue("L1: the rewrite is on the LS surface", e.writes.any {
            it.surface == Surface.LS && it.key == note.key && it.property == "allowOnKeyguard" &&
                it.value == true
        })
        assertTrue("L1: the row reads expanded on the keyguard", isExpanded(e, note.key))
    }

    /**
     * L3 / L13 — "group summary on the keyguard: the stock collapsed summary".
     *
     * `Skip(GroupOnKeyguard)` (`ExpandPolicy.kt:239`); the keyguard size calculator budgets a
     * collapsed summary.
     */
    protected fun assertL3LsGroupSummaryCollapsed(aggregate: Boolean = false) {
        val e = engine()
        e.prefs(prefs(parents = true))
        val group = summary(aggregate = aggregate, key = "0|com.app|g:ls")
        e.post(group)
        rowOf(e, group.key).onKeyguard = true
        val out = e.keyguard(true)
        assertEquals("L3: the event is handled", SpecDecision.NOOP, out.decision)

        val render = e.attach(group)
        assertEquals("L3: the summary is skipped", SpecDecision.SKIP, render.decision)
        assertTrue("L3: the reason is group-on-keyguard", render.reason.contains("grouponkeyguard"))
        assertFalse("L3: the group stays closed", rowOf(e, group.key).isGroupExpanded())
    }

    /**
     * L4 — "group child on the keyguard: one line".
     */
    protected fun assertL4LsGroupChildOneLine() {
        val e = engine()
        e.prefs(prefs())
        val group = summary()
        val kid = child(group, "kid")
        e.post(group)
        e.post(kid)
        rowOf(e, kid.key).onKeyguard = true
        val out = e.update(kid)
        assertEquals("L4: the child is skipped", SpecDecision.SKIP, out.decision)
        assertTrue("L4: reason group child", out.reason.contains("groupchild"))
        assertFalse("L4: one line", isExpanded(e, kid.key))
    }

    /**
     * L6 — "a shade-expanded row locked: it stays expanded, with no locked-shade transition".
     */
    protected fun assertL6LsExpandedRowSurvivesLock() {
        val e = engine()
        e.prefs(prefs())
        val note = single()
        e.post(note)
        e.update(note)
        assertTrue("L6: expanded in the shade", isExpanded(e, note.key))

        rowOf(e, note.key).onKeyguard = true
        val lock = e.keyguard(true)
        assertEquals("L6: the lock is handled", SpecDecision.NOOP, lock.decision)
        assertFalse(
            "L6: locking does not write user-collapse state",
            e.writes.any { it.property == "userExpansion" && it.value == false },
        )
        val read = e.systemIsExpanded(note, false)
        assertEquals("L6: the gate keeps it expanded", SpecDecision.READ_REWRITTEN, read.decision)
        assertTrue("L6: still expanded", isExpanded(e, note.key))
    }

    /**
     * L2 — "lockscreen toggle OFF: untouched".
     */
    protected fun assertL2LsFeatureOff() {
        val e = engine()
        e.prefs(prefs(lockscreen = false))
        val note = single()
        e.post(note)
        rowOf(e, note.key).onKeyguard = true
        val out = e.update(note)
        assertEquals("L2: the feature is off", SpecDecision.SKIP, out.decision)
        assertTrue("L2: reason feature-off", out.reason.contains("featureoff"))

        val read = e.systemIsExpanded(note, false)
        assertEquals("L2: the gate is disabled", SpecDecision.SKIP, read.decision)
        assertEquals("L2: no LS write", 0, e.writes.count { it.surface == Surface.LS })
        assertFalse("L2: not expanded", isExpanded(e, note.key))
    }

    /**
     * L15 — "excluded app on the keyguard: untouched".
     */
    protected fun assertL15LsExcludedUntouched() {
        val e = engine()
        e.prefs(prefs(excluded = setOf("com.app")))
        val note = single()
        e.post(note)
        rowOf(e, note.key).onKeyguard = true
        val out = e.update(note)
        assertEquals("L15: excluded", SpecDecision.SKIP, out.decision)
        assertTrue("L15: reason package-excluded", out.reason.contains("pkgexcluded"))

        val read = e.systemIsExpanded(note, false)
        assertEquals("L15: the gate refuses too", SpecDecision.SKIP, read.decision)
        assertEquals("L15: no LS write", 0, e.writes.count { it.surface == Surface.LS })
        assertFalse("L15: untouched", isExpanded(e, note.key))
    }

    // ═══════════════════════════════════════════════════════════════════════
    // Cross-cutting policy / observability
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * X3 — "mode changed without a restart: no silent switch".
     *
     * The resolver is pure and the process answer is cached (`EngineSelection.kt:35-37,63-79`).
     * The cache lifetime itself is a private field; this asserts the rule the cache resolves:
     * an explicit mode always wins and a legacy boolean only counts when no mode was written.
     */
    protected fun assertX3EngineSelectionIsStable() {
        assertEquals(EngineSelection.Mode.V1, EngineSelection.resolveMode("v1", true))
        assertEquals(EngineSelection.Mode.V2, EngineSelection.resolveMode("v2", false))
        assertEquals(EngineSelection.Mode.AUTO, EngineSelection.resolveMode("auto", true))
        assertEquals(EngineSelection.Mode.AUTO, EngineSelection.resolveMode("AUTO", null))
        assertEquals(EngineSelection.Mode.AUTO, EngineSelection.resolveMode("engine3", null))
    }

    /**
     * X1 — "boot on OOS16: one adaptive engine, v2".
     *
     * Auto is the absent-pref answer and the legacy boolean migrates to V2/V1; the brand rule
     * itself is device-only (`DEV-X1`) because it reads `Build`/`SystemProperties`.
     */
    protected fun assertX1EngineAutoResolves() {
        assertEquals(EngineSelection.Mode.AUTO, EngineSelection.resolveMode(null, null))
        assertEquals(EngineSelection.Mode.V2, EngineSelection.resolveMode(null, true))
        assertEquals(EngineSelection.Mode.V1, EngineSelection.resolveMode(null, false))
        assertEquals(
            "an explicit mode is not overridden by the legacy boolean",
            EngineSelection.Mode.AUTO, EngineSelection.resolveMode("auto", true),
        )
    }

    /**
     * X5 / X10 — "every failure logs its reason; one writer per property".
     *
     * Drives one event of every type and asserts:
     *  - every [Outcome] has a non-blank reason/source/log line;
     *  - within one event, no `(surface, key, property)` is written twice.
     *
     * This is the CT-X10 structural contract; X5 is its probe/observability reading (the third
     * hook layer is a device row, DEV-X5).
     */
    protected fun assertX10EveryEventIsObservableAndSingleWriter() {
        val e = engine()
        val w = e.world
        val now = w.clock.wallClockMs
        val group = summary(key = "0|com.app|g:e", whenMillis = now)
        val kid = child(group, "kid", whenMillis = now)
        val note = single("0|com.app|1|null|10", whenMillis = now)
        val other = single("0|com.app|2|null|11", whenMillis = now + 1_000)

        val script = listOf(
            EngineEvent.Post(group),
            EngineEvent.Post(kid),
            EngineEvent.Post(note),
            EngineEvent.Post(other),
            EngineEvent.Prefs(prefs(parents = true, children = true)),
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
            assertTrue("X10: $name must name a reason", out.reason.isNotBlank())
            assertTrue("X10: $name must name a source", out.source.isNotBlank())
            assertTrue("X10: $name must log a line", out.logLine.isNotBlank())
            val duplicates = e.writes.groupBy { it.propertyId }.filterValues { it.size > 1 }
            assertTrue(
                "X10: $name wrote ${duplicates.keys} more than once",
                duplicates.isEmpty(),
            )
        }
    }

    /**
     * X9 — "both engines installed: one effective writer".
     *
     * The live process installs Engine 1 unconditionally and Engine 2 when selected
     * (`MainHook.kt:94,125`), but Engine 1's notification bodies early-return under V2
     * (`NotificationExpander.kt:420` `v2OwnsHud`). The contract is one *active* writer per
     * surface, not one install.
     */
    protected fun assertX9OneActiveWriterPerSurface() {
        val e = engine()
        val out = e.install(engine1 = true, engine2 = true)
        assertEquals("X9: install reports", SpecDecision.INSTALLED, out.decision)
        val plan = e.installPlan
        assertEquals(
            "X9: both engines are installed",
            setOf("engine1", "engine2"), plan.installed.map { it.name }.toSet(),
        )
        assertTrue(
            "X9: Engine 1's notification bodies are gated under V2",
            plan.installed.first { it.name == "engine1" }.gatedUnderV2,
        )
        assertEquals(
            "X9: one active writer across every surface",
            1, Surface.entries.map { plan.activeWriter[it] }.distinct().size,
        )
        for (surface in Surface.entries) {
            assertEquals(
                "X9: ${surface.label} is written by Engine 2",
                "engine2", plan.activeWriter[surface],
            )
        }

        val onlyE1 = engine()
        onlyE1.install(engine1 = true, engine2 = false)
        assertEquals(
            "X9: an Engine-1-only install still has one writer",
            "engine1", onlyE1.installPlan.activeWriter[Surface.SHADE],
        )
    }

    /**
     * H16 — "swipe-down on a banner toggles it and never launches the app".
     *
     * A grouped banner uses the real arrow; a single uses Engine 1's 3.3.5 pinned toggle
     * (`NotifEngineV2.kt:667-688`, `NotificationExpander.kt:324-347`). The activity-starter
     * block is not part of the engine, so the counter must not move.
     */
    protected fun assertH16SwipeTogglesWithoutLaunch() {
        val singleEngine = engine()
        val singleWorld = singleEngine.world
        val note = single()
        singleEngine.prefs(prefs())
        singleEngine.post(note)
        singleEngine.update(note)
        // A swipe gesture only exists on a banner, so the row is pinned. Pin resets
        // `mExpandedWhenPinned` (ROW-E), giving the toggle somewhere to go.
        rowOf(singleEngine, note.key).setPinnedStatus(FakePinnedStatus.PinnedByUser)
        assertFalse("H16: precondition, pinned-collapsed", rowOf(singleEngine, note.key).isShowingExpanded())
        val launches = singleWorld.appLaunches

        val singleSwipe = singleEngine.swipe(note)
        assertEquals("H16: the swipe toggles", SpecDecision.SWIPED, singleSwipe.decision)
        assertEquals("H16: no app launch", launches, singleWorld.appLaunches)
        assertTrue("H16: the pinned banner is expanded", rowOf(singleEngine, note.key).isShowingExpanded())

        val groupEngine = engine()
        val group = summary()
        groupEngine.prefs(prefs(parents = true))
        groupEngine.post(group)
        groupEngine.attach(group)
        assertTrue("H16: precondition, group open", rowOf(groupEngine, group.key).isGroupExpanded())
        val groupLaunches = groupEngine.world.appLaunches

        groupEngine.swipe(group)
        assertEquals("H16: no app launch on a grouped swipe", groupLaunches, groupEngine.world.appLaunches)
        assertFalse("H16: the grouped swipe closes the group", rowOf(groupEngine, group.key).isGroupExpanded())
    }

    /** D19 — "shade close/open twice fast: no thrash, stays expanded". */
    protected fun assertD19NoThrashAcrossTwoShadeCycles() {
        val e = engine()
        e.prefs(prefs())
        val note = single()
        e.post(note)
        e.update(note)
        assertTrue("D19: expanded", isExpanded(e, note.key))

        // Two quick shade cycles inside the 1.5 s back-off window. `resetUserExpansion` is the
        // measured SystemUI housekeeping call; it must not leave the row collapsed.
        e.resetUserExpansion(note)
        e.resetUserExpansion(note)
        e.tick(50)
        val second = e.resetUserExpansion(note)
        assertEquals("D19: the second reset reconciles", SpecDecision.ALREADY_EXPANDED, second.decision)
        assertTrue("D19: still expanded", isExpanded(e, note.key))
    }

    companion object {
        /** `FakeClock`'s default wall clock — the `Notification.when` the fixtures use. */
        const val DEFAULT_WALL = 1_700_000_000_000L
    }
}
