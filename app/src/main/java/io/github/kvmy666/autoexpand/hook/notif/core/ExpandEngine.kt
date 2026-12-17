package io.github.kvmy666.autoexpand.hook.notif.core

import io.github.kvmy666.autoexpand.hook.notif.Decision
import io.github.kvmy666.autoexpand.hook.notif.ExpandPolicy
import io.github.kvmy666.autoexpand.hook.notif.PrefsFacts
import io.github.kvmy666.autoexpand.hook.notif.RowFacts

/**
 * The single adaptive notification engine, as pure logic.
 *
 * It implements the R2 shape (events in, writes out) and folds [ExpandPolicy] in as the base
 * decision for "should this row expand?" — it does not duplicate those rules. Everything that
 * can fail (reflection, prefs IO, view traversal, logging) lives in the adapter.
 *
 * Surface ownership is strict:
 *  - [CoreSurface.HUD] owns `mExpandedWhenPinned` and the row's own arrow listener;
 *  - [CoreSurface.SHADE] owns `setSystemExpanded` and `setUserExpanded(false, false)`;
 *  - [CoreSurface.GROUP] owns `GroupExpansionManagerImpl.setGroupExpanded`;
 *  - [CoreSurface.LS] owns only the `isExpanded(boolean)` argument;
 *  - [CoreSurface.STATE] is bookkeeping the adapter ignores.
 *
 * The core has no timers and no threads. In particular the 0 ms pinned expansion is a write the
 * adapter performs synchronously inside the pin callback, not a posted task.
 */
class ExpandEngine(
    private val world: CoreWorld,
    initialPrefs: PrefsFacts = PrefsFacts(true, true, emptySet()),
) {

    var prefs: PrefsFacts = initialPrefs

    private val state = RowState()
    private val huds = HudLifecycles()

    fun handle(event: CoreEvent): CoreResult = when (event) {
        is CoreEvent.Post -> onPost(event.key)
        is CoreEvent.Update -> onUpdate(event.key)
        is CoreEvent.Attach -> onAttach(event.key)
        is CoreEvent.Keyguard -> {
            state.noteKeyguard(event.on)
            result(
                CoreDecision.NOOP,
                "keyguard",
                "core.Keyguard",
                "keyguard on=${event.on} writes=none",
            )
        }
        is CoreEvent.RowKeyguard -> {
            state.noteKeyguard(event.on)
            result(
                CoreDecision.NOOP,
                "row-keyguard",
                "core.RowKeyguard",
                "row keyguard key=${event.key} on=${event.on} writes=none",
            )
        }
        is CoreEvent.SessionEnd -> {
            state.endSession()
            result(
                CoreDecision.NOOP,
                "session-end",
                "core.SessionEnd",
                "session end reason=${event.reason} writes=none",
            )
        }
        is CoreEvent.SessionStart -> onSessionStart(event.reason)
        is CoreEvent.Prefs -> {
            prefs = event.facts
            result(
                CoreDecision.PREFS_APPLIED,
                "prefs",
                "core.Prefs",
                "prefs shade=${prefs.shadeEnabled} ls=${prefs.lockscreenEnabled} " +
                    "parents=${prefs.groupParentsEnabled} children=${prefs.groupChildrenEnabled} " +
                    "headsup=${prefs.headsupEnabled} hudHooksOff=${prefs.headsupHooksDisabled}",
            )
        }
        is CoreEvent.ShadeSystemExpanded ->
            onShadeSystemExpanded(event.key, event.requested)
        is CoreEvent.HeadsUp -> onHeadsUp(event.key, event.up)
        is CoreEvent.Pinned -> onPinned(event.key, event.pinned)
        is CoreEvent.HudOffer -> onHudOffer(event.key)
        is CoreEvent.HudEnd -> onHudEnd(event.key)
        is CoreEvent.ResetUserExpansion -> onResetUserExpansion(event.key)
        is CoreEvent.SystemIsExpanded ->
            onSystemIsExpanded(event.key, event.allowOnKeyguard)
        is CoreEvent.UserArrow -> onUserArrow(event.key, event.groupExpandedNow)
        is CoreEvent.UserGroupToggle -> onUserGroupToggle(event.key, event.expanded)
        is CoreEvent.Swipe -> onSwipe(event.key)
        is CoreEvent.Cancel -> onCancel(event.key)
        is CoreEvent.Install -> result(
            CoreDecision.INSTALLED,
            "single-engine",
            "core.Install",
            "install engineCount=${event.engineCount} effective=1",
        )
    }

    // ── arrival / cold triggers ─────────────────────────────────────────────────────────

    private fun onPost(key: String): CoreResult {
        if (internalKey(key)) return internal(key, "core.Post")
        val s = world.snapshot(key)
            ?: return result(CoreDecision.REGISTERED, "no-snapshot", "core.Post", "post key=$key snapshot=missing")
        state.note(s)
        if (!s.isSummaryRow()) {
            state.refreshNewest(s.pkg, s.groupKey, s.key, s.whenMillis)
        }
        markNewContent(s)
        return result(
            CoreDecision.REGISTERED,
            "new-content",
            "core.Post",
            "post key=${s.key} pkg=${s.pkg} grp=${s.groupKey} when=${s.whenMillis}",
        )
    }

    private fun onUpdate(key: String): CoreResult {
        if (internalKey(key)) return internal(key, "core.Update")
        val s = world.snapshot(key)
            ?: return result(CoreDecision.UPDATED, "no-snapshot", "core.Update", "update key=$key snapshot=missing")
        state.note(s)
        if (!s.isSummaryRow()) {
            state.refreshNewest(s.pkg, s.groupKey, s.key, s.whenMillis)
        }
        markNewContent(s)
        return coldTrigger(s, "core.Update")
    }

    private fun onAttach(key: String): CoreResult {
        if (internalKey(key)) return internal(key, "core.Attach")
        val s = world.snapshot(key)
            ?: return result(CoreDecision.ATTACHED, "no-snapshot", "core.Attach", "attach key=$key snapshot=missing")
        val firstSeen = state.note(s)
        if (!s.isSummaryRow()) {
            state.refreshNewest(s.pkg, s.groupKey, s.key, s.whenMillis)
        }
        if (firstSeen) markNewContent(s)
        return coldTrigger(s, "core.Attach")
    }

    /**
     * A post/update/repost is new content for the group it belongs to: the user-collapse memory
     * expires, the per-child "already collapsed" mark resets, and the summary gets a pending
     * new-content flag. A summary render alone can never open a group without that flag.
     */
    private fun markNewContent(s: RowSnapshot) {
        val summaryKey = if (s.isSummaryRow()) s.key else world.summaryKeyOf(s.key)
        if (summaryKey != null) {
            state.setPendingNewContent(summaryKey)
            state.clearGroupCollapsedByUser(summaryKey)
            state.allowGroupOpenAgain(summaryKey)
        }
        state.clearChildCollapsed(s.key)
    }

    private fun coldTrigger(s: RowSnapshot, source: String): CoreResult {
        val facts = s.toFacts()
        if (s.isSummaryRow()) return summaryFlow(s, source)

        val actualChild = s.isActualGroupChild(facts)
        if (s.onKeyguard) {
            if (actualChild) return skip("groupchild", source, s.key)
            // Only the LS gate may write on the keyguard. Still report the preference reason so a
            // disabled lock-screen toggle or an excluded app is not silently expanded.
            return when (val d = ExpandPolicy.decide(facts, prefs, backedOff = false)) {
                is Decision.Skip -> when (d.why) {
                    Decision.Reason.FeatureOff -> skip("featureoff", source, s.key)
                    Decision.Reason.PkgExcluded -> skip("pkgexcluded", source, s.key)
                    else -> skip("keyguard", source, s.key)
                }
                else -> skip("keyguard", source, s.key)
            }
        }

        if (actualChild && !s.isGroupForming()) return childFlow(s, facts, source)

        if (!state.isNewest(s.pkg, s.groupKey, s.key)) {
            return defer("not-newest", source, s.key)
        }
        // A group-keyed row with no live summary is still group-forming: the later shade render
        // may classify it as an ordinary single (D12), but this cold pass must not expand it.
        if (s.isGroupForming()) return defer("group-forming", source, s.key)

        return singleFlow(s, facts, source)
    }

    // ── shade: single rows ──────────────────────────────────────────────────────────────

    private fun singleFlow(s: RowSnapshot, facts: RowFacts, source: String): CoreResult {
        return when (val d = ExpandPolicy.decide(facts, prefs, backedOff = false)) {
            Decision.Expand -> {
                val write = CoreWrite(
                    surface = CoreSurface.SHADE,
                    key = s.key,
                    property = "isSystemExpanded",
                    value = true,
                    source = "core.shade",
                )
                result(
                    CoreDecision.EXPAND,
                    "shade-single",
                    source,
                    "expand single key=${s.key} when=${s.whenMillis}",
                    listOf(write),
                )
            }
            Decision.AlreadyExpanded -> result(
                CoreDecision.ALREADY_EXPANDED,
                "already-expanded",
                source,
                "already expanded key=${s.key}",
            )
            is Decision.Skip -> skip(d.why.token(), source, s.key)
            Decision.ExpandGroup -> skip("groupnotready", source, s.key)
            Decision.Collapse -> skip("groupchild", source, s.key)
        }
    }

    /**
     * `setSystemExpanded(false)` from SystemUI on a shade single. This is the measured argument
     * rewrite (G5): only the newest/current key is rewritten, never an older row (owner bug 2).
     */
    private fun onShadeSystemExpanded(key: String, requested: Boolean): CoreResult {
        if (internalKey(key)) return internal(key, "core.ShadeSystemExpanded")
        if (requested) {
            return result(
                CoreDecision.ALLOW,
                "requested-true",
                "core.ShadeSystemExpanded",
                "allow key=$key requested=true",
            )
        }
        val s = world.snapshot(key)
            ?: return skip("no-snapshot", "core.ShadeSystemExpanded", key)
        val facts = s.toFacts()

        if (s.isSummaryRow()) return summaryFlow(s, "core.ShadeSystemExpanded")
        if (s.isActualGroupChild(facts) && !s.isGroupForming()) {
            return childFlow(s, facts, "core.ShadeSystemExpanded")
        }

        if (s.onKeyguard) return skip("keyguard", "core.ShadeSystemExpanded", key)
        val newest = state.newest(s.pkg, s.groupKey)
        if (newest != null && newest.key != s.key) {
            return skip("not-newest", "core.ShadeSystemExpanded", key)
        }
        if (!prefs.shadeEnabled) return skip("featureoff", "core.ShadeSystemExpanded", key)
        if (s.pkg != null && s.pkg in prefs.excludedApps) {
            return skip("pkgexcluded", "core.ShadeSystemExpanded", key)
        }
        if (s.isHeadsUp) return skip("headsup", "core.ShadeSystemExpanded", key)
        if (s.isPinned) return skip("pinned", "core.ShadeSystemExpanded", key)

        val write = CoreWrite(
            surface = CoreSurface.SHADE,
            key = s.key,
            property = "isSystemExpanded",
            value = true,
            source = "core.shade.rewrite",
        )
        return result(
            CoreDecision.EXPAND,
            "shade-rewrite",
            "core.ShadeSystemExpanded",
            "rewrite setSystemExpanded(false)->true key=${s.key} when=${s.whenMillis} age=${ageOf(s.whenMillis)}",
            listOf(write),
        )
    }

    // ── shade: groups ──────────────────────────────────────────────────────────────────

    private fun summaryFlow(s: RowSnapshot, source: String): CoreResult {
        // Policy order is deliberate: group-on-keyguard, session start, not-ready (keep pending),
        // parents off, user collapse, already open, then open-once-per-session.
        if (s.onKeyguard) return skip("grouponkeyguard", source, s.key)

        // The shade closed (collapseGroups) or the keyguard ended the previous session. The first
        // summary trigger after that opens a fresh session and may reopen a group exactly once.
        val sessionStarted = if (!state.isSessionOpen()) {
            state.startSession()
            true
        } else {
            false
        }
        val sessionTag = if (sessionStarted) " session=started" else ""

        if (!s.isSummaryWithChildren) return skip("groupnotready", source, s.key)
        if (!prefs.groupParentsEnabled) return skip("groupparentsoff", source, s.key)
        if (state.isGroupCollapsedByUser(s.key)) return skip("usercollapsed", source, s.key)

        val pending = state.hasPendingNewContent(s.key)
        if (s.groupExpanded) {
            state.markOpenedThisSession(s.key)
            if (!pending) {
                return result(
                    CoreDecision.ALREADY_EXPANDED,
                    "already-expanded",
                    source,
                    "group already open key=${s.key} no-new-content$sessionTag",
                )
            }
            state.clearPendingNewContent(s.key)
            val writes = if (prefs.groupChildrenEnabled) expandEligibleChildren(s.key) else emptyList()
            return result(
                CoreDecision.ALREADY_EXPANDED,
                "already-expanded-new",
                source,
                "group already open key=${s.key} new-content children=${writes.size}$sessionTag",
                writes,
            )
        }

        // Within one surface session the GROUP setter fires at most once per summary. A closed
        // group that this session already opened is left closed until new content or a new session.
        if (state.wasOpenedThisSession(s.key)) {
            return result(
                CoreDecision.SKIP,
                "already-opened-session",
                source,
                "group closed key=${s.key} already-opened-session$sessionTag",
            )
        }
        if (huds.anyActive()) return defer("expand-group-hud", source, s.key)

        val writes = groupOpenWrites(s)
        val childCount = writes.count { it.source == "core.group-child" }
        val reselectCount = writes.count { it.property == "reselectLayout" }
        state.markOpenedThisSession(s.key)
        state.clearPendingNewContent(s.key)
        return result(
            CoreDecision.EXPAND_GROUP,
            "group-open",
            source,
            "open group key=${s.key} children=$childCount reselect=$reselectCount$sessionTag",
            writes,
        )
    }

    /**
     * The proactive session path: `NotificationStackScrollLayout.setIsExpanded(true)` fires on a
     * plain shade re-open, where no `onAttachedToWindow`/`setSystemExpanded` row callback runs.
     * Open every eligible summary once, without waiting for a row event.
     */
    private fun onSessionStart(reason: String): CoreResult {
        val started = state.beginSession()
        if (huds.anyActive()) {
            return result(
                CoreDecision.DEFER,
                "expand-group-hud",
                "core.SessionStart",
                "defer expand-group-hud reason=$reason started=$started writes=none",
            )
        }

        val writes = ArrayList<CoreWrite>()
        var groups = 0
        for (s in world.summaries()) {
            if (s.onKeyguard) continue
            if (!s.isSummaryWithChildren) continue
            if (!prefs.groupParentsEnabled) continue
            if (state.isGroupCollapsedByUser(s.key)) continue

            if (s.groupExpanded) {
                state.markOpenedThisSession(s.key)
                if (state.hasPendingNewContent(s.key)) {
                    state.clearPendingNewContent(s.key)
                    if (prefs.groupChildrenEnabled) writes += expandEligibleChildren(s.key)
                }
                continue
            }
            if (state.wasOpenedThisSession(s.key)) continue

            writes += groupOpenWrites(s)
            groups++
            state.markOpenedThisSession(s.key)
            state.clearPendingNewContent(s.key)
        }

        val opened = groups > 0
        return result(
            if (opened) CoreDecision.EXPAND_GROUP else CoreDecision.NOOP,
            if (opened) "session-open" else "session-already",
            "core.SessionStart",
            "session start reason=$reason started=$started groups=$groups writes=${writes.size}",
            writes,
        )
    }

    /**
     * The GROUP write set shared by the lazy row trigger and the proactive session start: open the
     * group, expand eligible children when children are ON, then reselect every child's layout.
     */
    private fun groupOpenWrites(s: RowSnapshot): List<CoreWrite> {
        val childWrites =
            if (prefs.groupChildrenEnabled) expandEligibleChildren(s.key) else emptyList()
        val reselects = reselectChildren(s.key)
        val writes = ArrayList<CoreWrite>(1 + childWrites.size + reselects.size)
        writes += CoreWrite(
            surface = CoreSurface.GROUP,
            key = s.key,
            property = "groupExpanded",
            value = true,
            source = "core.group",
        )
        writes += childWrites
        writes += reselects
        return writes
    }

    /**
     * D9: children ON, the summary just opened. Expand each child that is not already expanded,
     * on the keyguard, or part of the HUD. One write per child key, never the arrow.
     */
    private fun expandEligibleChildren(summaryKey: String): List<CoreWrite> {
        val writes = ArrayList<CoreWrite>()
        val seen = HashSet<String>()
        for (child in world.childrenOf(summaryKey)) {
            if (child.key == summaryKey || !seen.add(child.key)) continue
            if (internalKey(child.key) || child.isSummaryRow()) continue
            if (child.onKeyguard || child.isHeadsUp || child.isPinned || child.expandedUngated) continue
            writes += CoreWrite(
                surface = CoreSurface.SHADE,
                key = child.key,
                property = "isSystemExpanded",
                value = true,
                source = "core.group-child",
            )
        }
        return writes
    }

    /**
     * A group state change invalidates the children's single-line layout: an open group card
     * must never keep a child on SINGLELINE. This is independent of the children toggle (the
     * owner's phone runs with it OFF) and writes no expansion state.
     */
    private fun reselectChildren(summaryKey: String): List<CoreWrite> {
        val writes = ArrayList<CoreWrite>()
        val seen = HashSet<String>()
        for (child in world.childrenOf(summaryKey)) {
            if (child.key == summaryKey || !seen.add(child.key)) continue
            if (internalKey(child.key) || child.isSummaryRow()) continue
            writes += CoreWrite(
                surface = CoreSurface.SHADE,
                key = child.key,
                property = "reselectLayout",
                value = true,
                source = "core.group.childLayout",
            )
        }
        return writes
    }

    private fun childFlow(s: RowSnapshot, facts: RowFacts, source: String): CoreResult {
        // L4: a group child on the keyguard is one line, and the arrow expands the group there.
        if (s.onKeyguard) return skip("groupchild", source, s.key)
        // A child of a closed group would inflate the collapsed preview if expanded.
        if (!s.groupExpanded) return skip("groupchild", source, s.key)

        if (!prefs.groupChildrenEnabled) {
            if (!s.expandedUngated || state.wasChildCollapsed(s.key)) {
                return skip("groupchild", source, s.key)
            }
            // Owner bug 1: never collapse a row the HUD owns; that forces the banner out.
            if (s.isHeadsUp || s.isPinned || huds.isActive(s.key)) {
                return defer("collapse-hud", source, s.key)
            }
            state.markChildCollapsed(s.key)
            val write = CoreWrite(
                surface = CoreSurface.SHADE,
                key = s.key,
                property = "userExpansion",
                value = false,
                source = "core.shade.collapse",
            )
            return result(
                CoreDecision.COLLAPSE,
                "groupchild",
                source,
                "collapse child key=${s.key} userExpansion=false",
                listOf(write),
            )
        }

        return when (val d = ExpandPolicy.decide(facts, prefs, backedOff = false)) {
            Decision.Expand -> {
                val write = CoreWrite(
                    surface = CoreSurface.SHADE,
                    key = s.key,
                    property = "isSystemExpanded",
                    value = true,
                    source = "core.shade",
                )
                result(
                    CoreDecision.EXPAND,
                    "groupchild-expand",
                    source,
                    "expand group child key=${s.key} when=${s.whenMillis}",
                    listOf(write),
                )
            }
            Decision.AlreadyExpanded -> result(
                CoreDecision.ALREADY_EXPANDED,
                "already-expanded",
                source,
                "already expanded group child key=${s.key}",
            )
            is Decision.Skip -> skip(d.why.token(), source, s.key)
            Decision.ExpandGroup -> skip("groupchild", source, s.key)
            Decision.Collapse -> skip("groupchild", source, s.key)
        }
    }

    // ── HUD ─────────────────────────────────────────────────────────────────────────────

    private fun onHudOffer(key: String): CoreResult {
        if (internalKey(key)) return internal(key, "core.HudOffer")
        val s = world.snapshot(key)
            ?: return result(
                CoreDecision.ALLOW,
                "no-snapshot",
                "core.HudOffer",
                "hud stock key=$key snapshot=missing",
            )

        val block = hudBlockReason(s)
        if (block != null) {
            return result(
                CoreDecision.ALLOW,
                block,
                "core.HudOffer",
                "hud stock key=$key reason=$block writes=none",
            )
        }

        val summary = s.isSummaryRow()
        // No live group: an ordinary single. Never veto it (its group key may be its own key on
        // OxygenOS, or a lone app group key with no summary).
        val standalone = !summary && (
            s.groupKey == null ||
                !s.looksGroupKeyed() ||
                (!s.pkgHasLiveSummary && s.pipelineGrouped != true)
            )

        if (standalone) {
            huds.offer(s.key, s.pkg, s.groupKey, s.whenMillis)
            return result(
                CoreDecision.ALLOW,
                "hud-standalone",
                "core.HudOffer",
                "v2 HUD allow standalone key=${s.key} when=${s.whenMillis}",
            )
        }

        // A group message alerts once: the same key+`when` re-posted (or re-routed to a sibling by
        // SystemUI) is a repeat, not new content (GRP3).
        val repeat = !summary && state.wasAlerted(s.key, s.whenMillis)
        if (!summary && !repeat && isFresh(s.whenMillis)) {
            huds.offer(s.key, s.pkg, s.groupKey, s.whenMillis)
            state.markAlerted(s.key, s.whenMillis)
            return result(
                CoreDecision.ALLOW,
                "hud-fresh",
                "core.HudOffer",
                "v2 HUD allow fresh key=${s.key} when=${s.whenMillis} age=${ageOf(s.whenMillis)}",
            )
        }

        // Stale sibling or summary: substitute the newest entry from the SAME package + group.
        val newest = state.newest(s.pkg, s.groupKey)
        if (newest != null && newest.key != s.key) {
            val candidate = world.snapshot(newest.key)
            if (candidate != null && !candidate.isSummaryRow() && isFresh(newest.whenMillis) &&
                !state.wasAlerted(candidate.key, newest.whenMillis)
            ) {
                huds.remove(s.key)
                huds.offer(candidate.key, candidate.pkg, candidate.groupKey, newest.whenMillis)
                state.markAlerted(candidate.key, newest.whenMillis)
                val write = CoreWrite(
                    surface = CoreSurface.HUD,
                    key = s.key,
                    property = "replaceEntry",
                    value = candidate.key,
                    source = "core.hud.replace",
                )
                return result(
                    CoreDecision.REPLACE,
                    "replace stale",
                    "core.HudOffer",
                    "v2 HUD replace stale key=${s.key} fresh=${candidate.key} " +
                        "when=${newest.whenMillis} age=${ageOf(newest.whenMillis)}",
                    listOf(write),
                )
            }
        }

        // A summary is not a chat: leave the stock summary entry to the HUD manager when no fresh
        // same-scope child can replace it. Only a stale non-summary offer is vetoed (H10).
        if (summary) {
            return result(
                CoreDecision.ALLOW,
                "hud-summary-stock",
                "core.HudOffer",
                "v2 HUD allow summary stock key=${s.key} when=${s.whenMillis} writes=none",
            )
        }

        val vetoReason = if (repeat) "hud-repeat" else "hud-stale"
        return result(
            CoreDecision.VETO,
            vetoReason,
            "core.HudOffer",
            "v2 HUD veto ${vetoReason.removePrefix("hud-")} key=${s.key} when=${s.whenMillis} " +
                "age=${ageOf(s.whenMillis)}",
        )
    }

    /** HUD `setHeadsUp(boolean)`. It starts/marks the lifecycle; the arrow is a fallback only. */
    private fun onHeadsUp(key: String, up: Boolean): CoreResult {
        if (internalKey(key)) return internal(key, "core.HeadsUp")
        // Production ends the HUD from `setHeadsUp(false)`, not from a separate HudEnd event, so
        // the pin clear must ride on this hook too. onHudEnd is idempotent with Pinned(false).
        if (!up) return onHudEnd(key)
        val s = world.snapshot(key)

        val lc = if (s != null) {
            huds.offer(key, s.pkg, s.groupKey, s.whenMillis, HudPhase.SHOWN)
        } else {
            huds.offer(key, null, null, 0L, HudPhase.SHOWN)
        }
        lc.markShown()

        if (s != null && s.isPinned && hudExpandAllowed(s)) {
            if (lc.expandedByUs || s.expandedWhenPinned) {
                return result(
                    CoreDecision.ALREADY_EXPANDED,
                    "already-pinned",
                    "core.HeadsUp",
                    "hud already pinned-expanded key=$key",
                )
            }
            lc.expandedByUs = true
            val write = hudArrowWrite(s)
            return result(
                CoreDecision.EXPAND,
                "hud-pinned-0ms",
                "core.HeadsUp",
                "hud expand pinned age=0 key=$key fallback=setHeadsUp",
                listOf(write),
            )
        }

        return result(
            CoreDecision.ALLOW,
            "headsup",
            "core.HeadsUp",
            "headsup up key=$key lifecycle=${lc.phase}",
        )
    }

    /**
     * `setPinnedStatus(Pinned)`. The `true` half performs the 0 ms arrow write; the `false` half
     * clears our own `mExpandedWhenPinned` BEFORE SystemUI unpins, so the unpin cannot convert it
     * into `mUserExpanded` (owner bug 1).
     */
    private fun onPinned(key: String, pinned: Boolean): CoreResult {
        if (internalKey(key)) return internal(key, "core.Pinned")
        if (pinned) return onPinnedTrue(key)
        return onPinnedFalse(key)
    }

    private fun onPinnedTrue(key: String): CoreResult {
        val s = world.snapshot(key)
            ?: return skip("no-snapshot", "core.Pinned", key)
        val block = hudBlockReason(s)
        if (block != null) return skip(block, "core.Pinned", key)
        if (s.isDozing) return skip("dozing", "core.Pinned", key)
        if (s.isSummaryRow()) return skip("summary", "core.Pinned", key)
        if (!s.arrowPresent) return skip("no-arrow", "core.Pinned", key)

        val lifecycle = huds.get(key)
        // The entry hook normally decides; when it is absent, the newest key in the scope is the
        // safe fallback. A stale sibling must never be arrow-clicked here.
        val entryAllowed = lifecycle?.isActive == true ||
            (!huds.anyActive() && state.isNewest(s.pkg, s.groupKey, s.key))
        if (!entryAllowed) return skip("not-hud-owner", "core.Pinned", key)

        if (s.expandedWhenPinned || lifecycle?.expandedByUs == true) {
            return result(
                CoreDecision.ALREADY_EXPANDED,
                "already-pinned",
                "core.Pinned",
                "hud already pinned-expanded key=$key",
            )
        }

        val lc = lifecycle ?: huds.offer(key, s.pkg, s.groupKey, s.whenMillis, HudPhase.SHOWN)
        lc.expandedByUs = true
        val write = hudArrowWrite(s)
        return result(
            CoreDecision.EXPAND,
            "hud-pinned-0ms",
            "core.Pinned",
            "hud expand pinned age=0 key=$key",
            listOf(write),
        )
    }

    private fun onPinnedFalse(key: String): CoreResult {
        val s = world.snapshot(key)
        val lc = huds.get(key)
        if (lc != null && lc.expandedByUs && !lc.clearedPinned && s?.expandedWhenPinned == true) {
            lc.clearedPinned = true
            huds.end(key)
            val write = CoreWrite(
                surface = CoreSurface.HUD,
                key = key,
                property = "expandedWhenPinned",
                value = false,
                source = "core.hud.clearPinned",
            )
            return result(
                CoreDecision.UNPINNED,
                "clear-pinned",
                "core.Pinned",
                "clear mExpandedWhenPinned before unpin key=$key",
                listOf(write),
            )
        }
        return result(CoreDecision.UNPINNED, "unpin", "core.Pinned", "pinned=false key=$key clear=none")
    }

    private fun onHudEnd(key: String): CoreResult {
        if (internalKey(key)) return internal(key, "core.HudEnd")
        val s = world.snapshot(key)
        val lc = huds.get(key)
        if (lc != null && lc.expandedByUs && !lc.clearedPinned && s?.expandedWhenPinned == true) {
            lc.clearedPinned = true
            huds.end(key)
            val write = CoreWrite(
                surface = CoreSurface.HUD,
                key = key,
                property = "expandedWhenPinned",
                value = false,
                source = "core.hud.clearPinned",
            )
            return result(
                CoreDecision.UNPINNED,
                "hud-end-clear",
                "core.HudEnd",
                "hud end clears mExpandedWhenPinned key=$key",
                listOf(write),
            )
        }
        huds.end(key)
        return result(CoreDecision.CANCELLED, "hud-end", "core.HudEnd", "hud end key=$key clear=none")
    }

    private fun hudExpandAllowed(s: RowSnapshot): Boolean {
        if (hudBlockReason(s) != null) return false
        if (s.isDozing || s.isSummaryRow()) return false
        return s.arrowPresent
    }

    private fun hudArrowWrite(s: RowSnapshot): CoreWrite = CoreWrite(
        surface = CoreSurface.HUD,
        key = s.key,
        property = "arrowExpand",
        value = true,
        source = "core.hud.arrow",
    )

    private fun hudBlockReason(s: RowSnapshot): String? {
        if (!prefs.headsupEnabled || prefs.headsupHooksDisabled) return "featureoff"
        if (s.pkg != null && s.pkg in prefs.excludedApps) return "pkgexcluded"
        if (s.onKeyguard) return "keyguard"
        return null
    }

    // ── lock screen ────────────────────────────────────────────────────────────────────

    /**
     * `isExpanded(boolean)` is the ONLY lock-screen writer: the core rewrites the argument to
     * true, it never touches the row's expansion state from this path.
     */
    private fun onSystemIsExpanded(key: String, allowOnKeyguard: Boolean): CoreResult {
        if (internalKey(key)) return internal(key, "core.SystemIsExpanded")
        if (!prefs.lockscreenEnabled) return skip("featureoff", "core.SystemIsExpanded", key)
        val s = world.snapshot(key)
            ?: return skip("no-snapshot", "core.SystemIsExpanded", key)
        if (s.pkg != null && s.pkg in prefs.excludedApps) {
            return skip("pkgexcluded", "core.SystemIsExpanded", key)
        }
        if (allowOnKeyguard) {
            return result(
                CoreDecision.NOOP,
                "allow-on-keyguard",
                "core.SystemIsExpanded",
                "pass isExpanded(true) key=$key",
            )
        }
        if (!s.onKeyguard) return skip("not-keyguard", "core.SystemIsExpanded", key)
        if (s.isSummaryRow()) return skip("grouponkeyguard", "core.SystemIsExpanded", key)

        val facts = s.toFacts()
        if (s.isActualGroupChild(facts) && !s.isGroupForming()) {
            return skip("groupchild", "core.SystemIsExpanded", key)
        }

        return when (val d = ExpandPolicy.decide(facts, prefs, backedOff = false)) {
            Decision.Expand, Decision.AlreadyExpanded -> {
                state.setLsAllowed(key, true)
                val write = CoreWrite(
                    surface = CoreSurface.LS,
                    key = key,
                    property = "allowOnKeyguard",
                    value = true,
                    source = "core.ls",
                )
                result(
                    CoreDecision.READ_REWRITTEN,
                    "ls-rewrite",
                    "core.SystemIsExpanded",
                    "rewrite isExpanded(false)->true key=$key",
                    listOf(write),
                )
            }
            is Decision.Skip -> {
                if (d.why.clearsLockscreenToken) state.setLsAllowed(key, false)
                skip(d.why.token(), "core.SystemIsExpanded", key)
            }
            Decision.ExpandGroup -> skip("grouponkeyguard", "core.SystemIsExpanded", key)
            Decision.Collapse -> skip("groupchild", "core.SystemIsExpanded", key)
        }
    }

    // ── observe-only / gestures ────────────────────────────────────────────────────────

    private fun onResetUserExpansion(key: String): CoreResult {
        if (internalKey(key)) return internal(key, "core.ResetUserExpansion")
        val s = world.snapshot(key) ?: return skip("no-snapshot", "core.ResetUserExpansion", key)
        return if (s.expandedUngated) {
            result(
                CoreDecision.ALREADY_EXPANDED,
                "reset",
                "core.ResetUserExpansion",
                "reset observed key=$key expanded=true writes=none",
            )
        } else {
            skip("reset", "core.ResetUserExpansion", key)
        }
    }

    private fun onSwipe(key: String): CoreResult {
        if (internalKey(key)) return internal(key, "core.Swipe")
        val s = world.snapshot(key) ?: return noop("swipe-no-snapshot", "core.Swipe", key)
        if (s.isSummaryRow()) {
            if (!prefs.groupParentsEnabled) return skip("groupparentsoff", "core.Swipe", key)
            val expanded = !s.groupExpanded
            val childWrites =
                if (expanded && prefs.groupChildrenEnabled) {
                    expandEligibleChildren(s.key)
                } else {
                    emptyList()
                }
            val reselects = reselectChildren(s.key)
            val writes = ArrayList<CoreWrite>(1 + childWrites.size + reselects.size)
            writes += CoreWrite(
                surface = CoreSurface.GROUP,
                key = s.key,
                property = "groupExpanded",
                value = expanded,
                source = "core.swipe.group",
            )
            writes += childWrites
            writes += reselects
            return result(
                CoreDecision.SWIPED,
                "swipe-group",
                "core.Swipe",
                "swipe group key=${s.key} expanded=$expanded " +
                    "children=${childWrites.size} reselect=${reselects.size}",
                writes,
            )
        }

        // A user swipe on a pinned row is a toggle, not an expand: it must be a distinct HUD
        // property so the adapter can send it through the toggle path. This applies to a group
        // child too — the banner's chat is the row the owner is swiping.
        if (s.isPinned) {
            huds.get(key)?.let { if (it.isActive) it.expandedByUs = true }
            val write = CoreWrite(
                surface = CoreSurface.HUD,
                key = s.key,
                property = "arrowToggle",
                value = true,
                source = "core.swipe.toggle",
            )
            return result(
                CoreDecision.SWIPED,
                "swipe-single",
                "core.Swipe",
                "swipe pinned single key=${s.key} arrowToggle=true",
                listOf(write),
            )
        }
        return noop("swipe", "core.Swipe", key)
    }

    private fun onUserArrow(key: String, groupExpandedNow: Boolean?): CoreResult {
        if (internalKey(key)) return internal(key, "core.UserArrow")
        val s = world.snapshot(key)
        if (s != null && s.isSummaryRow()) {
            // `groupExpandedNow` is the arrow listener's reported post-click state; without it,
            // fall back to the snapshot's current group state.
            return rememberGroup(key, groupExpandedNow ?: s.groupExpanded, "core.UserArrow")
        }
        return userArrowSingle(s, "core.UserArrow")
    }

    private fun onUserGroupToggle(key: String, expanded: Boolean): CoreResult {
        if (internalKey(key)) return internal(key, "core.UserGroupToggle")
        val s = world.snapshot(key)
        if (s == null || s.isSummaryRow()) {
            return rememberGroup(key, expanded, "core.UserGroupToggle")
        }
        return userArrowSingle(s, "core.UserGroupToggle")
    }

    private fun userArrowSingle(s: RowSnapshot?, source: String): CoreResult {
        if (s == null) return noop("no-snapshot", source, "")
        return if (s.expandedUngated) {
            result(
                CoreDecision.EXPAND,
                "user-arrow",
                source,
                "user arrow key=${s.key} expanded=true writes=none",
            )
        } else {
            noop("user-arrow", source, s.key)
        }
    }

    private fun rememberGroup(summaryKey: String, expanded: Boolean, source: String): CoreResult {
        val collapsed = !expanded
        state.setGroupCollapsedByUser(summaryKey, collapsed)
        val write = CoreWrite(
            surface = CoreSurface.STATE,
            key = summaryKey,
            property = "groupCollapsedByUser",
            value = collapsed,
            source = "core.state",
        )
        return result(
            CoreDecision.GROUP_MEMORY,
            "group-memory",
            source,
            "group memory key=$summaryKey collapsed=$collapsed",
            listOf(write),
        )
    }

    private fun onCancel(key: String): CoreResult {
        if (internalKey(key)) return internal(key, "core.Cancel")
        huds.remove(key)
        return result(
            CoreDecision.CANCELLED,
            "cancelled",
            "core.Cancel",
            "cancel key=$key hud=removed newest=kept",
        )
    }

    // ── snapshot helpers ───────────────────────────────────────────────────────────────

    private fun RowSnapshot.isSummaryRow(): Boolean = isGroupSummary || isSummaryWithChildren

    /** Raw key carries an app/system group marker (`|g:`, `g:`, `|c:`, `c:`). */
    private fun RowSnapshot.looksGroupKeyed(): Boolean {
        val raw = groupKey ?: return false
        return raw.contains("g:") || raw.contains("c:")
    }

    /**
     * Before [ExpandPolicy] sees the facts, make a `g:`/`c:` group key recognizable when the
     * package has a live summary. This covers the measured SystemUI re-parent window where
     * `pipelineGrouped` is momentarily false and the raw Telegram `c:` key has no `|g:`.
     */
    private fun RowSnapshot.policyGroupKey(): String? {
        val raw = groupKey ?: return null
        if (!pkgHasLiveSummary || !looksGroupKeyed()) return raw
        if (raw.contains("|g:")) return raw
        return "$raw|g:"
    }

    private fun RowSnapshot.toFacts(): RowFacts = RowFacts(
        key = key,
        pkg = pkg,
        groupKey = policyGroupKey(),
        onKeyguard = onKeyguard,
        isHeadsUp = isHeadsUp,
        isPinned = isPinned,
        isChildInGroup = isChildInGroup,
        isSummaryWithChildren = isSummaryWithChildren,
        isGroupSummary = isGroupSummary,
        expandedUngated = expandedUngated,
        hasUserChangedExpansion = hasUserChangedExpansion,
        userExpanded = userExpanded,
        groupExpanded = groupExpanded,
        groupUserCollapsed = state.isGroupCollapsedByUser(key),
        childCollapseDone = state.wasChildCollapsed(key),
        pipelineGrouped = pipelineGrouped,
        pkgHasLiveSummary = pkgHasLiveSummary,
    )

    /**
     * A real group child, not the group-forming transient: pipeline says grouped, or the package
     * has a live summary (the re-parent window), or the pipeline could not answer.
     */
    private fun RowSnapshot.isActualGroupChild(facts: RowFacts): Boolean =
        !isSummaryRow() && facts.isGroupChild && (pipelineGrouped != false || pkgHasLiveSummary)

    /**
     * The group key looks grouped but no live group exists yet (no summary, pipeline not
     * grouped). A cold trigger defers this row; the later shade render may expand it as an
     * ordinary single, which is the owner-measured behaviour for Instagram/Telegram lone keys.
     */
    private fun RowSnapshot.isGroupForming(): Boolean =
        !isSummaryRow() && looksGroupKeyed() && !pkgHasLiveSummary && pipelineGrouped != true

    private fun isFresh(whenMillis: Long): Boolean {
        if (whenMillis <= 0L) return false
        val age = ageOf(whenMillis)
        return age in -FRESH_BEFORE_MS..FRESH_AFTER_MS
    }

    private fun ageOf(whenMillis: Long): Long = world.wallNow() - whenMillis

    // ── result helpers ────────────────────────────────────────────────────────────────

    private fun internalKey(key: String): Boolean = key.startsWith(INTERNAL_KEY_PREFIX)

    private fun internal(key: String, source: String): CoreResult =
        skip("internal", source, key)

    private fun skip(reason: String, source: String, key: String): CoreResult = result(
        CoreDecision.SKIP,
        reason,
        source,
        "skip reason=$reason key=$key",
    )

    private fun defer(reason: String, source: String, key: String): CoreResult = result(
        CoreDecision.DEFER,
        reason,
        source,
        "defer $reason key=$key",
    )

    private fun noop(reason: String, source: String, key: String): CoreResult = result(
        CoreDecision.NOOP,
        reason,
        source,
        "noop reason=$reason key=$key writes=none",
    )

    private fun result(
        decision: CoreDecision,
        reason: String,
        source: String,
        logLine: String,
        writes: List<CoreWrite> = emptyList(),
    ): CoreResult = CoreResult(decision, reason, source, logLine, writes)

    private fun Decision.Reason.token(): String = name.lowercase()

    private companion object {
        const val INTERNAL_KEY_PREFIX = "-2|"
        const val FRESH_BEFORE_MS = 5_000L
        const val FRESH_AFTER_MS = 60_000L
    }
}
