package io.github.kvmy666.autoexpand.hook.notif.spec

import io.github.kvmy666.autoexpand.hook.notif.Decision
import io.github.kvmy666.autoexpand.hook.notif.ExpandPolicy
import io.github.kvmy666.autoexpand.hook.notif.PrefsFacts
import io.github.kvmy666.autoexpand.hook.notif.RowFacts
import io.github.kvmy666.autoexpand.hook.notif.fake.FakeEntry
import io.github.kvmy666.autoexpand.hook.notif.fake.FakeRow

/**
 * A test-only replay of **the current Engine 2** (`NotifEngineV2.kt`, 1253 lines), step by step.
 *
 * Every step cites the live line it reproduces. The live bytecode facts it depends on are from
 * `/tmp/kilo/sysui-live-jadx/EVIDENCE.md` (the only valid reference for this build):
 *  - `resetUserExpansion` is PRESENT (`ROW-I`, EVIDENCE.md:65-66) — so its after-hook runs.
 *  - `setExpandedWhenPinned` is ABSENT (EVIDENCE.md:21,67) — so the pinned path throws before
 *    `setSystemExpanded` (`NotifEngineV2.kt:924-925`).
 *  - `isExpanded(boolean)` has `shouldShowPublic()` in front of the keyguard gate (EVIDENCE.md:36).
 *  - the arrow's group branch calls `setGroupExpanded` directly; its pinned branch toggles
 *    `mExpandedWhenPinned`; its unpinned branch calls `setUserExpanded(!isExpanded(false))`
 *    (EVIDENCE.md:46-54), and the final `onExpandClicked` reaches `mHeadsUpManager.setExpanded`
 *    (EVIDENCE.md:72-73) — which is what cancels HUD auto-removal (EVIDENCE.md:77).
 *
 * The model deliberately reproduces the **defects** as well as the good behaviour: that is what
 * lets [EngineContractTest] prove the good parts and [LegacyKnownFailures] prove the bad ones.
 * Time comes only from [FakeWorld.clock]; `postDelayed` work runs on [EngineEvent.Tick].
 *
 * Faithfulness notes (deviations are end-state equivalent, not simplifications of behaviour):
 *  - `Attribution.ours` is modelled by `FakeRow.arrowClick(suppressPresenter = true)`: the row's
 *    own state transition runs, the presenter's `onExpandClicked` does not
 *    (`NotifEngineV2.kt:595-604`).
 *  - the live `setSystemExpanded` hook runs `before` **and** `after` for a summary. The before
 *    hook writes nothing for a summary decision (`ExpandGroup`/`Collapse` are both `Unit`,
 *    `NotifEngineV2.kt:485`), so this model runs only the after-reconcile for summaries. The
 *    observable end state is identical and it keeps the one-writer property exact.
 *  - the layout/height hooks (`:724-821`) and `repairChildLayouts` (`:331-347`) force rendered
 *    heights/visible types. Those are not row state, so they are not modelled; the contract
 *    asserts state, and the frame-level part is device-only (DEV-H1 etc.).
 */
class LegacyEngineModel(
    override val world: FakeWorld = FakeWorld(),
) : NotifEngineSpec {

    // ── live fields, same names ──────────────────────────────────────────────
    // `NotifEngineV2.kt:81-102`
    private var prefsFacts = PrefsFacts(true, true, emptySet())
    private var lsGateEnabled = true
    private var newestChildKey: String? = null
    private var newestChildEntry: FakeEntry? = null
    private var newestChildWhen = 0L
    private var hudKey: String? = null
    private var hudPendingKey: String? = null
    private var hudPendingAt = 0L
    private val hudExpandedKeys = HashSet<String>()
    private val groupSummaryPkgs = HashMap<String, Long>()
    private val tokens = HashMap<String, Boolean>()

    private val rowState = LegacyRowState()

    private val out = ArrayList<Write>()
    override val writes: List<Write> get() = out.toList()

    /**
     * `MainHook.kt:94,125`: Engine 1 installs unconditionally, Engine 2 when selected. Engine 1's
     * notification write bodies early-return under V2 (`NotificationExpander.kt:420` `v2OwnsHud`),
     * so the *effective* writer per surface is Engine 2 alone.
     */
    override var installPlan: InstallPlan = liveInstallPlan(e1 = true, e2 = true)
        private set

    // ── entry point ──────────────────────────────────────────────────────────

    override fun handle(event: EngineEvent): Outcome {
        out.clear()
        return when (event) {
            is EngineEvent.Post -> {
                world.register(event.entry)
                outcome(
                    SpecDecision.REGISTERED, "post", "EngineEvent.Post",
                    "spec post key=${event.entry.key}",
                )
            }
            is EngineEvent.Update -> {
                val row = world.register(event.entry)
                // `NotifEngineV2.kt:535-543`: onNotificationUpdated clears the collapse memory
                // *before* reconcile; reconcile then owns the newest slot (`:225-233`).
                rowState.onNotificationUpdated(event.entry.key)
                reconcile(row, "onNotificationUpdated")
            }
            is EngineEvent.Attach -> reconcile(world.register(event.entry), "onAttachedToWindow")
            is EngineEvent.Keyguard -> onKeyguard(event.on)
            is EngineEvent.Prefs -> {
                prefsFacts = event.facts
                // `NotifEngineV2.kt:122`
                lsGateEnabled = event.facts.lockscreenEnabled
                outcome(
                    SpecDecision.PREFS_APPLIED, "prefs", "NotifEngineV2.kt:106-133",
                    "v2 prefs shade=${event.facts.shadeEnabled} ls=${event.facts.lockscreenEnabled} " +
                        "parents=${event.facts.groupParentsEnabled} children=${event.facts.groupChildrenEnabled}",
                )
            }
            is EngineEvent.Tick -> {
                world.clock.advance(event.ms)
                val ran = world.runDue()
                outcome(
                    SpecDecision.TICK, "ran-$ran", "FakeWorld.runDue",
                    "spec tick +${event.ms}ms ran=$ran pending=${world.pendingTasks()}",
                )
            }
            is EngineEvent.Swipe -> onSwipe(event.entry)
            is EngineEvent.UserArrow -> onUserArrow(event.entry)
            is EngineEvent.UserGroupToggle -> onUserGroupToggle(event.entry, event.expanded)
            is EngineEvent.Cancel -> onCancel(event.entry)
            is EngineEvent.ShadeSystemExpanded -> onSystemExpanded(event.entry, event.requested)
            is EngineEvent.HeadsUp -> onHeadsUp(event.entry, event.up)
            is EngineEvent.Pinned -> onPinned(event.entry, event.pinned)
            is EngineEvent.ResetUserExpansion -> onResetUserExpansion(event.entry)
            is EngineEvent.HudOffer -> onHudOffer(event.entry)
            is EngineEvent.HudEnd -> onHeadsUp(event.entry, false)
            is EngineEvent.SystemIsExpanded -> onIsExpanded(event.entry, event.allowOnKeyguard)
            is EngineEvent.SystemGroupSetExpanded ->
                onSystemGroupExpanded(event.entry, event.expanded, event.userInitiated)
            is EngineEvent.Install -> {
                installPlan = liveInstallPlan(event.engine1, event.engine2)
                outcome(
                    SpecDecision.INSTALLED, "install", "MainHook.kt:94,125",
                    "v2 install e1=${event.engine1} e2=${event.engine2} " +
                        "active=${installPlan.activeWriter.values.distinct()}",
                )
            }
        }
    }

    // ── the single writer (`NotifEngineV2.kt:219-304`) ───────────────────────

    private fun reconcile(row: FakeRow, trigger: String): Outcome {
        val entry = row.entry
        val facts = capture(entry) ?: return outcome(
            SpecDecision.NOOP, "capture-failed", "NotifEngineV2.kt:221",
            "v2 $trigger capture failed key=${row.key}",
        )

        // `:222-224` — the 120 s package-summary registry (PL-22).
        val factsPkg = facts.pkg
        if (facts.isGroupSummary && factsPkg != null) {
            groupSummaryPkgs[factsPkg] = world.clock.uptimeMs
        }

        // `:225-233` — newest slot. Non-summary, strictly newer `when`, no clear on cancel.
        if (trigger == "onNotificationUpdated" && !facts.isGroupSummary &&
            !row.key.startsWith(INTERNAL_KEY_PREFIX)
        ) {
            val contentWhen = contentWhenOf(entry)
            if (newestChildKey == null || contentWhen > newestChildWhen) {
                newestChildWhen = contentWhen
                newestChildKey = row.key
                newestChildEntry = entry
                write(Surface.STATE, row.key, "newestChildKey", row.key, "NotifEngineV2.kt:228-232")
                write(Surface.STATE, row.key, "newestChildWhen", contentWhen, "NotifEngineV2.kt:228-232")
                write(Surface.STATE, row.key, "newestChildEntry", row.key, "NotifEngineV2.kt:231")
            }
        }

        // `:238-242` — cold triggers do not re-expand an older row (LEG-COLD-NEWEST).
        if (isColdTrigger(trigger) && !facts.isGroupSummary && row.key != newestChildKey) {
            return outcome(
                SpecDecision.DEFER, "not-newest", "NotifEngineV2.kt:238-242",
                "v2 $trigger defer not-newest key=${row.key} newest=$newestChildKey",
            )
        }
        // `:243-247` — a group-forming row (keyed, not a child yet, not a summary) waits.
        if (isColdTrigger(trigger) && facts.belongsToGroup && !facts.isGroupChild &&
            !facts.isGroupSummary
        ) {
            return outcome(
                SpecDecision.DEFER, "group-forming", "NotifEngineV2.kt:243-247",
                "v2 $trigger defer group-forming key=${row.key} kg=${facts.onKeyguard}",
            )
        }

        val decision = ExpandPolicy.decide(
            facts, prefsFacts, rowState.isBackedOff(row.key),
        )
        val result = applyDecision(row, facts, decision, trigger)

        // `:300-303` — repair runs from the state the decision just produced. Gated by the
        // children toggle (`:332`) and by `layoutRepairCapable`, which is false in the model:
        // the repair is a rendered-layout write, not row state.
        if (facts.isSummaryWithChildren && row.isGroupExpanded()) {
            repairChildLayouts(row, trigger)
        }
        return result
    }

    private fun applyDecision(
        row: FakeRow,
        facts: RowFacts,
        decision: Decision,
        trigger: String,
    ): Outcome {
        return when (decision) {
        is Decision.Expand -> {
            setToken(row, true) // `:252`
            val arrow = applyExpanded(row, facts) // `:253`
            outcome(
                SpecDecision.EXPAND, "expand", "NotifEngineV2.kt:251-255",
                "v2 $trigger EXPAND key=${facts.key} kg=${facts.onKeyguard} " +
                    "grouped=${facts.isGroupChild} bundle=${facts.isSystemAggregate}; $arrow",
            )
        }
        is Decision.ExpandGroup -> {
            // `:256-260` — a group never opens over an active HUD.
            if (hudKey != null) {
                return outcome(
                    SpecDecision.DEFER, "expand-group-hud", "NotifEngineV2.kt:256-260",
                    "v2 $trigger defer EXPAND_GROUP hud key=${facts.key}",
                )
            }
            val arrow = applyGroupExpanded(row, facts) // `:261`
            outcome(
                SpecDecision.EXPAND_GROUP, "expand-group", "NotifEngineV2.kt:261-263",
                "v2 $trigger EXPAND_GROUP key=${facts.key}; $arrow",
            )
        }
        is Decision.Collapse -> {
            // `:265-269` — never collapse a heads-up/pinned row, or a key still entering the HUD.
            val pending = facts.key == hudPendingKey &&
                world.clock.uptimeMs - hudPendingAt < HUD_PENDING_WINDOW_MS
            if (facts.isHeadsUp || facts.isPinned || pending) {
                return outcome(
                    SpecDecision.DEFER, "collapse-hud", "NotifEngineV2.kt:264-269",
                    "v2 $trigger defer COLLAPSE hud key=${facts.key}",
                )
            }
            setToken(row, false) // `:270`
            val arrow = applyCollapsed(row, facts) // `:271`
            outcome(
                SpecDecision.COLLAPSE, "collapse-child", "NotifEngineV2.kt:270-273",
                "v2 $trigger COLLAPSE_CHILD key=${facts.key}; $arrow",
            )
        }
        is Decision.AlreadyExpanded -> {
            // `:274-283`
            setToken(row, true)
            if (facts.isSummaryWithChildren) reconcileChildren(row, trigger)
            outcome(
                SpecDecision.ALREADY_EXPANDED, "already", "NotifEngineV2.kt:274-283",
                "v2 $trigger already key=${facts.key} kg=${facts.onKeyguard}",
            )
        }
        is Decision.Skip -> {
            if (decision.why.clearsLockscreenToken) setToken(row, false) // `:285`
            if (facts.isSummaryWithChildren && facts.groupExpanded) reconcileChildren(row, trigger)
            outcome(
                SpecDecision.SKIP, "skip-${decision.why.name.lowercase()}",
                "ExpandPolicy.decide; NotifEngineV2.kt:284-297",
                "v2 $trigger skip=${decision.why} key=${facts.key} kg=${facts.onKeyguard} " +
                    "grpExp=${facts.groupExpanded} exp=${facts.expandedUngated} " +
                    "pipeGrp=${facts.pipelineGrouped} grpKey=${facts.belongsToGroup}",
            )
        }
        }
    }

    // ── appliers (`:349-407`) ────────────────────────────────────────────────

    /** `:349-354` — the real arrow, inside `Attribution.ours`, then `onApplied`. */
    private fun applyExpanded(row: FakeRow, facts: RowFacts): String {
        val clicked = row.arrowClick(suppressPresenter = true)
        if (clicked) {
            if (row.isPinned) {
                write(
                    Surface.HUD, facts.key, "expandedWhenPinned", row.expandedWhenPinned,
                    "NotifEngineV2.kt:349-353 arrow (pinned)",
                )
            } else {
                write(
                    Surface.SHADE, facts.key, "userExpansion", row.userExpanded,
                    "NotifEngineV2.kt:349-353 arrow",
                )
            }
        }
        rowState.onApplied(facts.key) // `:353`
        return if (clicked) "v2 arrow EXPAND key=${facts.key}" else "v2 arrow missing key=${facts.key}"
    }

    /** `:368-373` — the same arrow, used as a toggle to close an over-expanded child. */
    private fun applyCollapsed(row: FakeRow, facts: RowFacts): String {
        val clicked = row.arrowClick(suppressPresenter = true)
        if (clicked) {
            write(
                Surface.SHADE, facts.key, "userExpansion", row.userExpanded,
                "NotifEngineV2.kt:368-372 arrow collapse",
            )
        }
        rowState.onChildCollapsed(facts.key) // `:372`
        return if (clicked) "v2 arrow COLLAPSE key=${facts.key}" else "v2 arrow missing key=${facts.key}"
    }

    /** `:387-393` — the summary's own arrow toggles the group; presenters suppressed. */
    private fun applyGroupExpanded(row: FakeRow, facts: RowFacts): String {
        val before = row.isGroupExpanded()
        val clicked = row.arrowClick(suppressPresenter = true)
        val after = row.isGroupExpanded()
        if (clicked && before != after) {
            write(
                Surface.GROUP, facts.key, "groupExpanded", after,
                "NotifEngineV2.kt:387-392 arrow group",
            )
        }
        rowState.onApplied(facts.key) // `:391`
        reconcileChildren(row, "group") // `:392`
        return if (clicked) "v2 arrow GROUP key=${facts.key}" else "v2 arrow missing key=${facts.key}"
    }

    /** `:402-407` — children are driven by the summary; nothing runs with the toggle off. */
    private fun reconcileChildren(summary: FakeRow, trigger: String) {
        if (!prefsFacts.groupChildrenEnabled) return // `:403`
        for (child in world.childrenOf(summary.key)) {
            try {
                reconcile(world.register(child), "$trigger/child")
            } catch (_: Throwable) {
                // `:405` — one child failure must not stop the others.
            }
        }
    }

    /** `:331-347` — a rendered-layout repair; no row state, and capability-gated. */
    private fun repairChildLayouts(summary: FakeRow, trigger: String) {
        if (!prefsFacts.groupChildrenEnabled) return // `:332`
        // `RowApi.layoutRepairCapable` requires a content view the fake world does not model.
        // The repair writes `selectLayout`, not row state, so the contract cannot assert it here.
    }

    // ── hooked SystemUI calls ────────────────────────────────────────────────

    /**
     * `:466-519` — the shade write.
     *
     * Budget on the before-hook: `Expand`/`AlreadyExpanded` → rewrite the argument to `true` and
     * set the LS token; `Skip` → token `false` (`:496`); `ExpandGroup`/`Collapse` → leave the
     * argument alone. There is **no newest guard** here (PL-49, owner bug 2). A summary is left
     * to the after-hook reconcile (`:508-515`).
     */
    private fun onSystemExpanded(entry: FakeEntry, requested: Boolean): Outcome {
        val row = world.register(entry)
        val togglesOn = prefsFacts.groupParentsEnabled || prefsFacts.groupChildrenEnabled
        if (row.isSummaryWithChildren && togglesOn) {
            row.setSystemExpanded(requested)
            return reconcile(row, "setSystemExpanded")
        }
        if (requested) {
            row.setSystemExpanded(true)
            return outcome(
                SpecDecision.ALLOW, "already-true", "NotifEngineV2.kt:472",
                "v2 setSystemExpanded pass key=${row.key} arg=true",
            )
        }
        val facts = capture(entry) ?: return outcome(
            SpecDecision.NOOP, "capture-failed", "NotifEngineV2.kt:474",
            "v2 setSystemExpanded capture failed key=${row.key}",
        )
        val decision = ExpandPolicy.decide(facts, prefsFacts, rowState.isBackedOff(row.key))
        return when (decision) {
            Decision.ExpandGroup, Decision.Collapse -> {
                row.setSystemExpanded(false)
                outcome(
                    SpecDecision.NOOP, "no-rewrite", "NotifEngineV2.kt:485",
                    "v2 setSystemExpanded no-rewrite key=${row.key} decision=$decision",
                )
            }
            Decision.Expand, Decision.AlreadyExpanded -> {
                // `:487-490` — a summary must not have its own content expanded.
                if (facts.isGroupSummary) {
                    row.setSystemExpanded(false)
                    return outcome(
                        SpecDecision.SKIP, "summary-content", "NotifEngineV2.kt:490",
                        "v2 setSystemExpanded summary key=${row.key} left false",
                    )
                }
                setToken(row, true) // `:491`
                row.setSystemExpanded(true) // `:492` SystemUI performs the write
                write(
                    Surface.SHADE, facts.key, "isSystemExpanded", true,
                    "NotifEngineV2.kt:486-494 setSystemExpanded rewrite",
                )
                rowState.onApplied(facts.key) // `:493`
                outcome(
                    SpecDecision.EXPAND, "rewrite", "NotifEngineV2.kt:486-494",
                    "v2 setSystemExpanded rewritten key=${facts.key} kg=${facts.onKeyguard}",
                )
            }
            is Decision.Skip -> {
                setToken(row, false) // `:496`
                row.setSystemExpanded(false)
                outcome(
                    SpecDecision.SKIP, "skip-${decision.why.name.lowercase()}",
                    "NotifEngineV2.kt:496",
                    "v2 setSystemExpanded skip=${decision.why} key=${facts.key}",
                )
            }
        }
    }

    /**
     * `:832-910` — `setHeadsUp`.
     *
     * `true`: record the HUD key, gate on prefs, require the newest key, then schedule the
     * grouped setter path / single arrow at **+60 ms** (`:885`, `:907`).
     * `false`: clear the slots and, when we expanded it, schedule the **+250 ms** user-state
     * collapse (`:849-860`).
     */
    private fun onHeadsUp(entry: FakeEntry, up: Boolean): Outcome {
        val row = world.register(entry)
        val key = row.key
        // The manager created the entry before it called `setHeadsUp(true)`
        // (EVIDENCE.md:82-83); without it `setExpanded` would refuse the key.
        if (up) world.headsUp.showNotification(entry)

        if (up) {
            if (hudKey != key) {
                hudKey = key
                write(Surface.STATE, key, "hudKey", key, "NotifEngineV2.kt:840")
            }
            if (!hudExpansionAllowed(entry)) { // `:844-845`
                return outcome(
                    SpecDecision.SKIP, "hud-prefs-off", "NotifEngineV2.kt:844-845",
                    "v2 HUD key=$key expansion disabled by prefs/kill-switch/exclusion",
                )
            }
            if (key != newestChildKey) { // `:864`
                return outcome(
                    SpecDecision.SKIP, "hud-not-newest", "NotifEngineV2.kt:864",
                    "v2 HUD skip key=$key newest=$newestChildKey",
                )
            }
            val facts = capture(entry)
            if (facts?.isGroupChild == true) { // `:865`
                // `:866-886` — grouped: `setSystemExpanded(true)` + `setUserExpanded(true,true)`.
                world.postDelayed(60L) {
                    if (row.isExpanded(true)) {
                        markHudExpanded(key)
                        return@postDelayed
                    }
                    expandUserExpanded(row)
                    markHudExpanded(key)
                    rowState.onApplied(key)
                }
                return outcome(
                    SpecDecision.SCHEDULED, "hud-grouped-60", "NotifEngineV2.kt:866-886",
                    "v2 HUD auto-expand scheduled key=$key grouped at +60ms",
                )
            }
            // `:888-907` — single: the real arrow at +60 ms, inside `Attribution.ours`.
            world.postDelayed(60L) {
                if (row.isExpanded(true)) {
                    markHudExpanded(key)
                    return@postDelayed
                }
                val clicked = row.arrowClick(suppressPresenter = true)
                if (clicked) {
                    if (row.isPinned) {
                        write(
                            Surface.HUD, key, "expandedWhenPinned", row.expandedWhenPinned,
                            "NotifEngineV2.kt:889-907 arrow (pinned)",
                        )
                    } else {
                        write(
                            Surface.SHADE, key, "userExpansion", row.userExpanded,
                            "NotifEngineV2.kt:889-907 arrow",
                        )
                    }
                    markHudExpanded(key)
                }
            }
            return outcome(
                SpecDecision.SCHEDULED, "hud-single-60", "NotifEngineV2.kt:888-907",
                "v2 HUD arrow scheduled key=$key single at +60ms",
            )
        }

        // `:846-862` — HUD end.
        var changed = false
        if (hudKey == key) {
            hudKey = null
            write(Surface.STATE, key, "hudKey", null, "NotifEngineV2.kt:847")
            changed = true
        }
        if (hudPendingKey == key) {
            hudPendingKey = null
            write(Surface.STATE, key, "hudPendingKey", null, "NotifEngineV2.kt:848")
            changed = true
        }
        if (hudExpandedKeys.remove(key)) {
            write(Surface.STATE, key, "hudExpanded", false, "NotifEngineV2.kt:849")
            world.postDelayed(250L) {
                if (row.isHeadsUp) return@postDelayed // `:852`
                // `:853-859` — `collapseUserExpanded` under `Attribution.ours`.
                row.setSystemExpanded(false) // `:699`
                write(
                    Surface.SHADE, key, "isSystemExpanded", false,
                    "NotifEngineV2.kt:699-713 HUD exit collapse",
                )
                row.setUserExpanded(false, true) // `:707-712`
                write(
                    Surface.STATE, key, "userExpansion", false,
                    "NotifEngineV2.kt:699-713 HUD exit collapse",
                )
                rowState.onChildCollapsed(key) // `:855`
            }
            return outcome(
                SpecDecision.SCHEDULED, "hud-exit-250", "NotifEngineV2.kt:849-860",
                "v2 HUD auto-collapse scheduled key=$key at +250ms",
            )
        }
        return outcome(
            SpecDecision.NOOP,
            "hud-end", "NotifEngineV2.kt:846-862",
            "v2 setHeadsUp(false) key=$key changed=$changed",
        )
    }

    /**
     * `:911-931` — `setPinnedStatus`.
     *
     * The pinned branch calls `setExpandedWhenPinned` **first**. That method is absent on the
     * live build (EVIDENCE.md:21,67), so the call throws, the surrounding `try` swallows it, and
     * `setSystemExpanded(true)` (`:925`) plus `hudExpandedKeys.add` (`:927`) never run. This is
     * CT-X12 / LEG-PIN-ABSENT, and the reason bug 4 exists.
     */
    private fun onPinned(entry: FakeEntry, pinned: Boolean): Outcome {
        val row = world.register(entry)
        val key = row.key
        if (key != newestChildKey) { // `:917`
            return outcome(
                SpecDecision.SKIP, "pin-not-newest", "NotifEngineV2.kt:917",
                "v2 HUD pin skip key=$key newest=$newestChildKey",
            )
        }
        if (!pinned) { // `:920`
            return outcome(
                SpecDecision.NOOP, "unpin", "NotifEngineV2.kt:920",
                "v2 HUD unpin key=$key",
            )
        }
        if (!hudExpansionAllowed(entry)) { // `:921`
            return outcome(
                SpecDecision.SKIP, "pin-prefs-off", "NotifEngineV2.kt:921",
                "v2 HUD pin key=$key expansion disabled",
            )
        }
        // `:922` logs "pin seen"; `:923-926` then aborts inside `Attribution.ours`.
        return outcome(
            SpecDecision.PIN_SETTER_ABSENT, "pinned-setter-absent",
            "NotifEngineV2.kt:923-929; EVIDENCE.md:21",
            "v2 HUD pin seen key=$key; v2 HUD expand pinned abandoned: " +
                "setExpandedWhenPinned absent -> no setSystemExpanded, no hudExpandedKeys.add",
        )
    }

    /**
     * `:556-581` — `resetUserExpansion` after-hook.
     *
     * The method is PRESENT on this build (EVIDENCE.md:20,65), so the after-hook really runs and
     * reconciles unconditionally unless the key is backed off. `resetUserExpansion` is not a cold
     * trigger (`:161-162`), so an old row with no user collapse is expanded again — the measured
     * bug-2 path (LEG-RESET-RECONCILE).
     */
    private fun onResetUserExpansion(entry: FakeEntry): Outcome {
        val row = world.register(entry)
        val key = row.key
        if (!row.isSummaryWithChildren) rowState.onExpansionWiped(key) // `:568-570`
        if (rowState.isBackedOff(key)) { // `:571-575`
            return outcome(
                SpecDecision.SKIP, "backed-off", "NotifEngineV2.kt:571-575",
                "v2 backing off after repeated wipe key=$key",
            )
        }
        return reconcile(row, "resetUserExpansion") // `:577`
    }

    /**
     * `:1021-1041` — the HUD offer.
     *
     * Grouped content only (`groupKey == null` returns untouched, `:1028`). Fresh
     * (`when > 0`, age in `[-5 s, 60 s]`) is allowed; a stale offer is replaced by the stored
     * newest entry when that entry is itself fresh (`:947-962`), otherwise vetoed to no HUD.
     */
    private fun onHudOffer(entry: FakeEntry): Outcome {
        world.register(entry)
        if (entry.groupKey == null) { // `:1028`
            return outcome(
                SpecDecision.ALLOW, "hud-standalone", "NotifEngineV2.kt:1028",
                "v2 HUD pass standalone key=${entry.key}",
            )
        }
        val contentWhen = entryWhen(entry) // `:1029`
        val age = world.clock.wallClockMs - contentWhen // `:1030`
        if (isFresh(contentWhen)) { // `:1031-1036`
            setHudPending(entry.key, "NotifEngineV2.kt:1032-1033")
            world.headsUp.showNotification(entry)
            return outcome(
                SpecDecision.ALLOW, "hud-fresh", "NotifEngineV2.kt:1031-1036",
                "v2 HUD allow fresh key=${entry.key} when=$contentWhen age=$age",
            )
        }
        // `:1037` then `:947-962`
        val fresh = newestChildEntry
        val freshWhen = fresh?.let { entryWhen(it) } ?: 0L
        if (fresh != null && fresh.key != entry.key && fresh.key == newestChildKey &&
            isFresh(freshWhen)
        ) {
            setHudPending(fresh.key, "NotifEngineV2.kt:954-956")
            world.headsUp.showNotification(fresh)
            return outcome(
                SpecDecision.REPLACE, "hud-replace-stale", "NotifEngineV2.kt:947-962",
                "v2 HUD replace stale key=${entry.key} fresh=${fresh.key} " +
                    "when=$freshWhen age=${world.clock.wallClockMs - freshWhen}",
            )
        }
        // `:1038-1039`
        return outcome(
            SpecDecision.VETO, "hud-veto-stale", "NotifEngineV2.kt:1037-1039",
            "v2 HUD veto stale key=${entry.key} when=$contentWhen age=$age",
        )
    }

    /**
     * `:434-459` — the lock-screen argument gate.
     *
     * `shouldShowPublic()` stays in front (we rewrite only the argument); a token or an
     * Expand/AlreadyExpanded decision flips `allowOnKeyguard` to `true`; every other reason
     * leaves it alone. The gate is the only LS writer.
     */
    private fun onIsExpanded(entry: FakeEntry, allowOnKeyguard: Boolean): Outcome {
        if (!lsGateEnabled) { // `:439`
            return outcome(
                SpecDecision.SKIP, "ls-gate-off", "NotifEngineV2.kt:439",
                "v2 LS gate disabled key=${entry.key}",
            )
        }
        if (allowOnKeyguard) { // `:440`
            return outcome(
                SpecDecision.NOOP, "ls-already-allowed", "NotifEngineV2.kt:440",
                "v2 LS gate pass key=${entry.key} arg=true",
            )
        }
        val row = world.register(entry)
        if (!row.onKeyguard) { // `:442`
            return outcome(
                SpecDecision.SKIP, "ls-not-keyguard", "NotifEngineV2.kt:442",
                "v2 LS gate shade read key=${entry.key}",
            )
        }
        if (tokens[entry.key] == true) { // `:443-446`
            write(
                Surface.LS, entry.key, "allowOnKeyguard", true,
                "NotifEngineV2.kt:443-446 token",
            )
            return outcome(
                SpecDecision.READ_REWRITTEN, "ls-token", "NotifEngineV2.kt:443-446",
                "v2 LS gate flip key=${entry.key} via=token",
            )
        }
        val facts = capture(entry) ?: return outcome(
            SpecDecision.NOOP, "capture-failed", "NotifEngineV2.kt:447",
            "v2 LS gate capture failed key=${entry.key}",
        )
        val decision = ExpandPolicy.decide(facts, prefsFacts, rowState.isBackedOff(facts.key))
        if (decision is Decision.Expand || decision is Decision.AlreadyExpanded) { // `:451-455`
            setToken(row, true)
            write(
                Surface.LS, entry.key, "allowOnKeyguard", true,
                "NotifEngineV2.kt:451-455 decision",
            )
            return outcome(
                SpecDecision.READ_REWRITTEN, "ls-rewrite", "NotifEngineV2.kt:447-455",
                "v2 LS gate flip key=${entry.key} exp=${facts.expandedUngated}",
            )
        }
        return outcome(
            SpecDecision.SKIP, "ls-skip", "NotifEngineV2.kt:448-450",
            "v2 LS gate skip key=${entry.key} decision=$decision",
        )
    }

    /**
     * `:1184-1213` + `:1237-1252` — the group-memory observer.
     *
     * An expand is always the user (nothing else expands a group in this engine); a collapse
     * counts only when a row-frame user-intent frame initiated it. A bulk collapse is ignored.
     */
    private fun onSystemGroupExpanded(
        entry: FakeEntry,
        expanded: Boolean,
        userInitiated: Boolean,
    ): Outcome {
        world.register(entry)
        world.groups.setGroupExpanded(entry, expanded)
        if (expanded) { // `:1200` via="expand"
            rowState.onGroupUserExpansion(entry.key, true)
            return outcome(
                SpecDecision.GROUP_MEMORY, "group-user-expand", "NotifEngineV2.kt:1192-1206",
                "v2 group user expanded=true via=expand key=${entry.key}",
            )
        }
        if (userInitiated) { // `:1200` initiator()
            rowState.onGroupUserExpansion(entry.key, false)
            return outcome(
                SpecDecision.GROUP_MEMORY, "group-user-collapse", "NotifEngineV2.kt:1192-1206",
                "v2 group user expanded=false via=onExpandClicked key=${entry.key}",
            )
        }
        return outcome(
            SpecDecision.NOOP, "group-bulk-collapse", "NotifEngineV2.kt:1198-1203",
            "v2 group system collapse ignored key=${entry.key}",
        )
    }

    // ── user gestures ────────────────────────────────────────────────────────

    /**
     * `:667-688` — the swipe-down gesture.
     *
     * A grouped banner goes through the real arrow. A single goes through Engine 1's 3.3.5
     * toggle (`NotificationExpander.kt:324-347`), which writes `mExpandedWhenPinned` directly.
     * The activity-starter block is Engine 1's, so a swipe never increments [FakeWorld.appLaunches].
     */
    private fun onSwipe(entry: FakeEntry): Outcome {
        val row = world.register(entry)
        val grouped = row.isSummaryWithChildren // `:670`
        if (grouped) {
            row.arrowClick(suppressPresenter = false) // `:672`
            write(
                Surface.GROUP, row.key, "groupExpanded", row.isGroupExpanded(),
                "NotifEngineV2.kt:672 swipe arrow",
            )
        } else {
            val newExpanded = !row.expandedWhenPinned
            row.expandedWhenPinned = newExpanded
            write(
                Surface.HUD, row.key, "expandedWhenPinned", newExpanded,
                "NotificationExpander.kt:324-347 swipe toggle",
            )
            if (!newExpanded) hudExpandedKeys.remove(row.key) // `:676-679`
        }
        return outcome(
            SpecDecision.SWIPED, "swipe-toggle", "NotifEngineV2.kt:667-688",
            "v2 swipe toggle grouped=$grouped key=${row.key} launches=${world.appLaunches}",
        )
    }

    /** A real user tap on the row arrow: unsuppressed presenter, and the group memory. */
    private fun onUserArrow(entry: FakeEntry): Outcome {
        val row = world.register(entry)
        val clicked = row.arrowClick(suppressPresenter = false)
        if (clicked) {
            if (row.isGroupSummary) {
                val now = row.isGroupExpanded()
                write(
                    Surface.GROUP, row.key, "groupExpanded", now,
                    "FakeRow.arrowClick group; NotifEngineV2.kt:1200-1206",
                )
                rowState.onGroupUserExpansion(row.key, now)
            } else if (row.isPinned) {
                write(
                    Surface.HUD, row.key, "expandedWhenPinned", row.expandedWhenPinned,
                    "FakeRow.arrowClick pinned",
                )
            } else {
                write(
                    Surface.SHADE, row.key, "userExpansion", row.userExpanded,
                    "FakeRow.arrowClick unpinned",
                )
            }
        }
        return outcome(
            if (row.isGroupSummary) SpecDecision.GROUP_MEMORY else SpecDecision.EXPAND,
            "user-arrow", "FakeRow.arrowClick",
            "v2 user arrow key=${row.key} clicked=$clicked",
        )
    }

    /** D14/D15 — the user tapped a summary's arrow (the group-memory event). */
    private fun onUserGroupToggle(entry: FakeEntry, expanded: Boolean): Outcome {
        world.register(entry)
        world.groups.setGroupExpanded(entry, expanded)
        val now = world.groups.isGroupExpanded(entry)
        write(
            Surface.GROUP, entry.key, "groupExpanded", now,
            "NotifEngineV2.kt:1192-1206 user group toggle",
        )
        rowState.onGroupUserExpansion(entry.key, now)
        return outcome(
            SpecDecision.GROUP_MEMORY, "user-group-toggle", "NotifEngineV2.kt:1192-1206",
            "v2 group user expanded=$now via=onExpandClicked key=${entry.key}",
        )
    }

    /**
     * `:846-848` — a cancel leaves the HUD slot behind.
     *
     * There is no entry-removed observer; `hudKey` clears only on `setHeadsUp(false)`. H15 is a
     * device row (`DEV-H15`) because a future engine changes the lifecycle, not the state.
     */
    private fun onCancel(entry: FakeEntry): Outcome {
        world.register(entry)
        return outcome(
            SpecDecision.CANCELLED, "cancel-no-observer", "NotifEngineV2.kt:846-848",
            "v2 cancel key=${entry.key}: no observer; hudKey=$hudKey",
        )
    }

    /** `:530-548` — `setOnKeyguard` reconciles every row under the cold-trigger guards. */
    private fun onKeyguard(on: Boolean): Outcome {
        val rows = world.allEntries().map { world.register(it) }
        for (row in rows) {
            row.onKeyguard = on
            reconcile(row, "setOnKeyguard") // `:543`
        }
        return outcome(
            SpecDecision.NOOP, "keyguard-$on", "NotifEngineV2.kt:530-548",
            "v2 setOnKeyguard on=$on rows=${rows.size}",
        )
    }

    // ── capture (`:172-206`) ─────────────────────────────────────────────────

    private fun capture(entry: FakeEntry): RowFacts? {
        val row = world.row(entry.key) ?: return null
        val pkg = entry.pkg
        val summaryAt = pkg?.let { groupSummaryPkgs[it] }
        // `:178-181` — 120 s TTL, measured against uptime.
        val pkgHasLiveSummary = summaryAt != null &&
            world.clock.uptimeMs - summaryAt < SUMMARY_TTL_MS
        return RowFacts(
            key = row.key,
            pkg = pkg,
            groupKey = entry.groupKey,
            onKeyguard = row.onKeyguard,
            isHeadsUp = row.isHeadsUp,
            isPinned = row.isPinned,
            isChildInGroup = row.isChildInGroup(),
            isSummaryWithChildren = row.isSummaryWithChildren,
            isGroupSummary = entry.isSummary, // `FLAG_GROUP_SUMMARY`
            expandedUngated = row.isExpanded(true), // `RowApi.isExpandedUngated`
            hasUserChangedExpansion = row.hasUserChangedExpansion,
            userExpanded = row.userExpanded,
            groupExpanded = row.isGroupExpanded(),
            groupUserCollapsed = rowState.isGroupCollapsedByUser(row.key),
            childCollapseDone = rowState.wasChildCollapsed(row.key),
            pipelineGrouped = world.pipelineGrouped(row.key),
            pkgHasLiveSummary = pkgHasLiveSummary,
        )
    }

    // ── helpers ──────────────────────────────────────────────────────────────

    private fun contentWhenOf(entry: FakeEntry): Long =
        if (entry.whenMillis > 0L) entry.whenMillis else entry.postTime // `:164-170`

    private fun entryWhen(entry: FakeEntry): Long = entry.whenMillis // `:979-982,987-990`

    private fun isFresh(whenMillis: Long): Boolean { // `:999-1003`
        if (whenMillis <= 0L) return false
        val age = world.clock.wallClockMs - whenMillis
        return age in -HUD_AGE_SLACK_MS..HUD_FRESH_MS
    }

    private fun isColdTrigger(trigger: String): Boolean = // `:161-162`
        trigger == "onAttachedToWindow" || trigger == "onNotificationUpdated" ||
            trigger == "setOnKeyguard"

    private fun hudExpansionAllowed(entry: FakeEntry): Boolean { // `:150-158`
        if (!prefsFacts.headsupEnabled) return false
        if (prefsFacts.headsupHooksDisabled) return false
        val pkg = entry.pkg
        return pkg == null || pkg !in prefsFacts.excludedApps
    }

    private fun setToken(row: FakeRow, allow: Boolean) { // `:208-209`
        if (tokens[row.key] == allow) return
        tokens[row.key] = allow
        write(Surface.STATE, row.key, "lsToken", allow, "NotifEngineV2.kt:208-209")
    }

    private fun setHudPending(key: String, source: String) { // `:955-956,1032-1033`
        hudPendingKey = key
        hudPendingAt = world.clock.uptimeMs
        write(Surface.STATE, key, "hudPendingKey", key, source)
        write(Surface.STATE, key, "hudPendingAt", hudPendingAt, source)
    }

    private fun markHudExpanded(key: String) { // `:872,877,894,899`
        if (hudExpandedKeys.add(key)) {
            write(Surface.STATE, key, "hudExpanded", true, "NotifEngineV2.kt:872-899")
        }
    }

    /** `:644-654` — `setSystemExpanded(true)` then `setUserExpanded(true, true)`. */
    private fun expandUserExpanded(row: FakeRow): Boolean {
        if (!row.isSystemExpanded) {
            row.setSystemExpanded(true)
            write(
                Surface.SHADE, row.key, "isSystemExpanded", true,
                "NotifEngineV2.kt:644-645 auto-expand",
            )
        }
        row.setUserExpanded(true, true) // `:646-652`
        if (row.isSummaryWithChildren) {
            write(
                Surface.GROUP, row.key, "groupExpanded", row.isGroupExpanded(),
                "NotifEngineV2.kt:646-652 group setter",
            )
        } else {
            write(
                Surface.STATE, row.key, "userExpansion", row.userExpanded,
                "NotifEngineV2.kt:646-652 user setter",
            )
        }
        return true
    }

    private fun write(
        surface: Surface,
        key: String,
        property: String,
        value: Any?,
        source: String,
    ) {
        out += Write(surface, key, property, value, source)
    }

    private fun outcome(
        decision: SpecDecision,
        reason: String,
        source: String,
        logLine: String,
    ): Outcome = Outcome(decision, reason, source, logLine)

    private fun liveInstallPlan(e1: Boolean, e2: Boolean): InstallPlan {
        val installed = ArrayList<EngineInstall>(2)
        if (e1) installed += EngineInstall(
            "engine1",
            "add/setSystemExpanded/onLayout/HUD quartet/swipe/max-lines",
            gatedUnderV2 = e2,
        )
        if (e2) installed += EngineInstall(
            "engine2",
            "setSystemExpanded/isExpanded/setHeadsUp/setPinnedStatus/resetUserExpansion/" +
                "HUD entry+HUD layout/group setter",
            gatedUnderV2 = false,
        )
        val writer = if (e2) "engine2" else "engine1"
        return InstallPlan(
            installed = installed,
            activeWriter = Surface.entries.associateWith { writer },
        )
    }

    /**
     * `RowStateStore.kt:18-151` — the anti-thrash back-off and the two collapse memories.
     *
     * Reimplemented here because the production object reads `android.os.SystemClock`; the
     * constants and branches are the live ones (1.5 s window, 250 ms debounce, 300 ms contested,
     * 5 s cooldown).
     */
    private class KeyState {
        var wipes = 0
        var lastWipeTs = 0L
        var lastApplyTs = 0L
        var groupCollapsedByUser = false
        var childCollapsed = false
    }

    private inner class LegacyRowState {
        private val states = HashMap<String, KeyState>()

        private fun state(key: String): KeyState = states.getOrPut(key) { KeyState() }

        /** `RowStateStore.kt:64-66`. */
        fun onApplied(key: String) {
            val s = state(key)
            s.lastApplyTs = world.clock.uptimeMs
            write(Surface.STATE, key, "lastApplyTs", s.lastApplyTs, "RowStateStore.kt:64-66")
        }

        /** `RowStateStore.kt:79-89`. */
        fun onExpansionWiped(key: String) {
            val s = state(key)
            val now = world.clock.uptimeMs
            if (now - s.lastWipeTs < WIPE_DEBOUNCE_MS) return
            val sinceLastWipe = now - s.lastWipeTs
            s.lastWipeTs = now
            if (now - s.lastApplyTs > CONTESTED_MS) {
                s.wipes = 0
                return
            }
            s.wipes = if (sinceLastWipe < WIPE_WINDOW_MS) s.wipes + 1 else 1
        }

        /** `RowStateStore.kt:96-105`. */
        fun isBackedOff(key: String): Boolean {
            val s = states[key] ?: return false
            if (s.wipes < 2) return false
            if (world.clock.uptimeMs - s.lastWipeTs > COOLDOWN_MS) {
                s.wipes = 0
                return false
            }
            return true
        }

        /** `RowStateStore.kt:111-114`. */
        fun onGroupUserExpansion(key: String, expanded: Boolean) {
            val s = state(key)
            val collapsed = !expanded
            if (s.groupCollapsedByUser == collapsed) return
            s.groupCollapsedByUser = collapsed
            write(
                Surface.STATE, key, "groupUserCollapsed", collapsed,
                "RowStateStore.kt:111-114",
            )
        }

        /** `RowStateStore.kt:116-118`. */
        fun isGroupCollapsedByUser(key: String): Boolean =
            states[key]?.groupCollapsedByUser == true

        /** `RowStateStore.kt:130-133` — a repost clears both memories. */
        fun onNotificationUpdated(key: String) {
            val s = states[key] ?: return
            if (s.groupCollapsedByUser) {
                s.groupCollapsedByUser = false
                write(
                    Surface.STATE, key, "groupUserCollapsed", false,
                    "RowStateStore.kt:130-133",
                )
            }
            if (s.childCollapsed) {
                s.childCollapsed = false
                write(
                    Surface.STATE, key, "childCollapsed", false,
                    "RowStateStore.kt:130-133",
                )
            }
        }

        /** `RowStateStore.kt:139-140`. */
        fun onChildCollapsed(key: String) {
            val s = state(key)
            if (s.childCollapsed) return
            s.childCollapsed = true
            write(Surface.STATE, key, "childCollapsed", true, "RowStateStore.kt:139-140")
        }

        /** `RowStateStore.kt:142-143`. */
        fun wasChildCollapsed(key: String): Boolean = states[key]?.childCollapsed == true
    }

    internal companion object {
        /** `NotifEngineV2.kt:42-44`. */
        const val INTERNAL_KEY_PREFIX = "-2|"

        /** `NotifEngineV2.kt:60` — the package-summary registry TTL. */
        const val SUMMARY_TTL_MS = 120_000L

        /** `NotifEngineV2.kt:63` — only content this recent may open a grouped heads-up. */
        const val HUD_FRESH_MS = 60_000L

        /** `NotifEngineV2.kt:66`. */
        const val HUD_AGE_SLACK_MS = 5_000L

        /** `NotifEngineV2.kt:265` — the `hudPendingKey` window that defers a collapse. */
        const val HUD_PENDING_WINDOW_MS = 5_000L

        /** `RowStateStore.kt:21,27,33,35`. */
        const val WIPE_WINDOW_MS = 1_500L
        const val WIPE_DEBOUNCE_MS = 250L
        const val CONTESTED_MS = 300L
        const val COOLDOWN_MS = 5_000L
    }
}
