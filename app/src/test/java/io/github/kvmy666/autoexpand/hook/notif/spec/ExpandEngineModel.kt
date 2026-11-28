package io.github.kvmy666.autoexpand.hook.notif.spec

import io.github.kvmy666.autoexpand.hook.notif.core.CoreDecision
import io.github.kvmy666.autoexpand.hook.notif.core.CoreEvent
import io.github.kvmy666.autoexpand.hook.notif.core.CoreResult
import io.github.kvmy666.autoexpand.hook.notif.core.CoreSurface
import io.github.kvmy666.autoexpand.hook.notif.core.CoreWorld
import io.github.kvmy666.autoexpand.hook.notif.core.CoreWrite
import io.github.kvmy666.autoexpand.hook.notif.core.ExpandEngine
import io.github.kvmy666.autoexpand.hook.notif.core.RowSnapshot
import io.github.kvmy666.autoexpand.hook.notif.fake.FakeEntry
import io.github.kvmy666.autoexpand.hook.notif.fake.FakePinnedStatus

/**
 * The R2 contract backed by the pure [ExpandEngine] core.
 *
 * This is the adapter the production `NotifEngineV2` would become: it owns every reflective read
 * and write, while the core owns the decision. The fakes are the "process": [FakeRow] is
 * `ExpandableNotificationRow`, [FakeWorld.headsUp] is `HeadsUpManagerImpl`, and
 * [FakeWorld.groups] is `GroupExpansionManagerImpl`.
 *
 * Surface ownership is enforced by construction: each [CoreWrite] is executed by the surface it
 * names, and nothing else. [CoreSurface.STATE] and [CoreSurface.LS] write no row field — the LS
 * write is only the `isExpanded(boolean)` argument, which the fake does not model.
 *
 * Ordering is the live hook ordering, not a convenience:
 *  - `setPinnedStatus(Pinned)` runs before the core sees the pin, and the returned writes run
 *    inside the pin callback (the owner's 0 ms expansion);
 *  - the unpin runs the core first, applies its `mExpandedWhenPinned` clear, and only then
 *    unpins — otherwise the unpin would convert our expansion into `mUserExpanded` (bug 1);
 *  - `setHeadsUp(true)` shows the entry before the core (the manager created it), and the HUD
 *    offer shows the entry for ALLOW/REPLACE because the original `showNotification` would.
 */
class ExpandEngineModel(
    override val world: FakeWorld = FakeWorld(),
) : NotifEngineSpec {

    private val coreWorld = FakeCoreWorld(world)
    private val core = ExpandEngine(coreWorld)

    private val out = ArrayList<Write>()
    override val writes: List<Write> get() = out.toList()

    /** Child keys that received `reselectLayout` in the last [handle] call. */
    val reselects = mutableListOf<String>()

    /**
     * Model SystemUI's shade-close bulk reset (`GroupExpansionManagerImpl.collapseGroups()`):
     * forward a [CoreEvent.SessionEnd] so the next summary trigger starts a new session.
     */
    fun endGroupSession(reason: String = "test-collapseGroups"): Outcome =
        outcome(core.handle(CoreEvent.SessionEnd(reason)))

    /**
     * Model the adapter's session-start hook (`NotificationStackScrollLayout.setIsExpanded(true)`)
     * on a plain shade re-open: it reaches the core without any row callback.
     */
    fun shadeOpen(reason: String = "test-shade-open"): Outcome {
        out.clear()
        reselects.clear()
        val result = core.handle(CoreEvent.SessionStart(reason))
        execute(result.writes)
        return outcome(result)
    }

    /** One adaptive engine; the same writer owns every surface. */
    override val installPlan: InstallPlan = InstallPlan(
        installed = listOf(
            EngineInstall("autoexpand", "one adaptive engine", gatedUnderV2 = false),
        ),
        activeWriter = Surface.entries.associateWith { "autoexpand" },
    )

    override fun handle(event: EngineEvent): Outcome {
        out.clear()
        reselects.clear()
        return when (event) {
            is EngineEvent.Post -> handleCore(event.entry, CoreEvent.Post(event.entry.key))
            is EngineEvent.Update -> handleCore(event.entry, CoreEvent.Update(event.entry.key))
            is EngineEvent.Attach -> handleCore(event.entry, CoreEvent.Attach(event.entry.key))

            is EngineEvent.Keyguard -> {
                for (entry in world.allEntries()) world.register(entry).onKeyguard = event.on
                outcome(core.handle(CoreEvent.Keyguard(event.on)))
            }
            is EngineEvent.Prefs -> outcome(core.handle(CoreEvent.Prefs(event.facts)))
            is EngineEvent.Tick -> tick(event)

            is EngineEvent.Swipe -> handleCore(event.entry, CoreEvent.Swipe(event.entry.key))
            is EngineEvent.UserArrow -> userArrow(event)
            is EngineEvent.UserGroupToggle -> userGroupToggle(event)
            is EngineEvent.Cancel -> handleCore(event.entry, CoreEvent.Cancel(event.entry.key))
            is EngineEvent.ShadeSystemExpanded -> handleCore(
                event.entry,
                CoreEvent.ShadeSystemExpanded(event.entry.key, event.requested),
            )
            is EngineEvent.HeadsUp -> headsUp(event)
            is EngineEvent.Pinned -> pinned(event)
            is EngineEvent.ResetUserExpansion ->
                handleCore(event.entry, CoreEvent.ResetUserExpansion(event.entry.key))
            is EngineEvent.HudOffer -> hudOffer(event)
            is EngineEvent.HudEnd -> handleCore(event.entry, CoreEvent.HudEnd(event.entry.key))
            is EngineEvent.SystemIsExpanded -> handleCore(
                event.entry,
                CoreEvent.SystemIsExpanded(event.entry.key, event.allowOnKeyguard),
            )
            is EngineEvent.SystemGroupSetExpanded -> systemGroupSetExpanded(event)
            is EngineEvent.Install -> outcome(core.handle(CoreEvent.Install(engineCount = 1)))
        }
    }

    // ── events with hook-ordering requirements ───────────────────────────────

    /** `setHeadsUp(true)`: the manager created the entry before the hook ran (`HUD:863-874`). */
    private fun headsUp(event: EngineEvent.HeadsUp): Outcome {
        world.register(event.entry)
        if (event.up) world.headsUp.showNotification(event.entry)
        val result = core.handle(CoreEvent.HeadsUp(event.entry.key, event.up))
        execute(result.writes)
        return outcome(result)
    }

    /**
     * `HeadsUpManagerImpl.showNotification(entry, boolean)`.
     *
     * ALLOW keeps the entry the ROM offered; REPLACE's `replaceEntry` write shows the fresh one.
     * VETO never shows anything (`NotifEngineV2.kt:947-962`).
     */
    private fun hudOffer(event: EngineEvent.HudOffer): Outcome {
        world.register(event.entry)
        val result = core.handle(CoreEvent.HudOffer(event.entry.key))
        execute(result.writes)
        if (result.decision == CoreDecision.ALLOW) {
            world.headsUp.showNotification(event.entry)
        }
        return outcome(result)
    }

    /** `setPinnedStatus(Pinned)`: see the class note on ordering. */
    private fun pinned(event: EngineEvent.Pinned): Outcome {
        val row = world.register(event.entry)
        if (event.pinned) {
            row.setPinnedStatus(FakePinnedStatus.PinnedByUser)
            val result = core.handle(CoreEvent.Pinned(event.entry.key, true))
            execute(result.writes)
            return outcome(result)
        }
        val result = core.handle(CoreEvent.Pinned(event.entry.key, false))
        execute(result.writes)
        row.setPinnedStatus(FakePinnedStatus.NotPinned)
        return outcome(result)
    }

    /** The real arrow runs first, then the core observes the post-click group state. */
    private fun userArrow(event: EngineEvent.UserArrow): Outcome {
        val row = world.register(event.entry)
        row.arrowClick(suppressPresenter = false)
        val result = core.handle(
            CoreEvent.UserArrow(event.entry.key, row.isGroupExpanded()),
        )
        execute(result.writes)
        return outcome(result)
    }

    private fun userGroupToggle(event: EngineEvent.UserGroupToggle): Outcome {
        world.register(event.entry)
        world.groups.setGroupExpanded(event.entry, event.expanded)
        val result = core.handle(CoreEvent.UserGroupToggle(event.entry.key, event.expanded))
        execute(result.writes)
        return outcome(result)
    }

    /** The `GroupExpansionManagerImpl` hook observes the group state the system just wrote. */
    private fun systemGroupSetExpanded(event: EngineEvent.SystemGroupSetExpanded): Outcome {
        world.register(event.entry)
        world.groups.setGroupExpanded(event.entry, event.expanded)
        val result = core.handle(CoreEvent.UserGroupToggle(event.entry.key, event.expanded))
        execute(result.writes)
        return outcome(result)
    }

    /** There are no timers in the core; a tick only advances the fake clock. */
    private fun tick(event: EngineEvent.Tick): Outcome {
        world.clock.advance(event.ms)
        val ran = world.runDue()
        return Outcome(
            SpecDecision.TICK,
            "ran-$ran",
            "ExpandEngineModel.Tick",
            "tick +${event.ms}ms ran=$ran pending=${world.pendingTasks()}",
        )
    }

    // ── write execution ──────────────────────────────────────────────────────

    private fun handleCore(entry: FakeEntry, event: CoreEvent): Outcome {
        world.register(entry)
        val result = core.handle(event)
        execute(result.writes)
        return outcome(result)
    }

    private fun execute(writes: List<CoreWrite>) {
        for (write in writes) {
            out += Write(
                surface = Surface.valueOf(write.surface.name),
                key = write.key,
                property = write.property,
                value = write.value,
                source = write.source,
            )
            apply(write)
        }
    }

    private fun apply(write: CoreWrite) {
        when (write.surface) {
            CoreSurface.HUD -> when (write.property) {
                "arrowExpand" -> world.row(write.key)?.arrowClick(suppressPresenter = false)
                "arrowToggle" -> world.row(write.key)?.arrowClick(suppressPresenter = false)
                "expandedWhenPinned" -> if (write.value == false) {
                    world.row(write.key)?.expandedWhenPinned = false
                }
                "replaceEntry" -> {
                    val fresh = world.entry(write.value as String) ?: return
                    world.headsUp.showNotification(fresh)
                }
            }
            CoreSurface.SHADE -> when (write.property) {
                "isSystemExpanded" -> world.row(write.key)?.setSystemExpanded(true)
                "userExpansion" -> if (write.value == false) {
                    world.row(write.key)?.setUserExpanded(false, false)
                }
                "reselectLayout" -> reselects += write.key
            }
            CoreSurface.GROUP -> if (write.property == "groupExpanded") {
                val entry = world.entry(write.key) ?: return
                world.groups.setGroupExpanded(entry, write.value as Boolean)
            }
            CoreSurface.LS, CoreSurface.STATE -> Unit
        }
    }

    private fun outcome(result: CoreResult): Outcome = Outcome(
        decision = result.decision.toSpec(),
        reason = result.reason,
        source = result.source,
        logLine = result.logLine,
    )

    private fun CoreDecision.toSpec(): SpecDecision = when (this) {
        CoreDecision.REGISTERED -> SpecDecision.REGISTERED
        CoreDecision.ATTACHED -> SpecDecision.ATTACHED
        CoreDecision.UPDATED -> SpecDecision.UPDATED
        CoreDecision.EXPAND -> SpecDecision.EXPAND
        CoreDecision.ALREADY_EXPANDED -> SpecDecision.ALREADY_EXPANDED
        CoreDecision.EXPAND_GROUP -> SpecDecision.EXPAND_GROUP
        CoreDecision.COLLAPSE -> SpecDecision.COLLAPSE
        CoreDecision.SKIP -> SpecDecision.SKIP
        CoreDecision.DEFER -> SpecDecision.DEFER
        CoreDecision.ALLOW -> SpecDecision.ALLOW
        CoreDecision.VETO -> SpecDecision.VETO
        CoreDecision.REPLACE -> SpecDecision.REPLACE
        // The core answers an unpin with UNPINNED; PINNED has no SpecDecision twin.
        CoreDecision.PINNED -> SpecDecision.NOOP
        CoreDecision.UNPINNED -> SpecDecision.NOOP
        CoreDecision.CANCELLED -> SpecDecision.CANCELLED
        CoreDecision.SWIPED -> SpecDecision.SWIPED
        CoreDecision.READ_REWRITTEN -> SpecDecision.READ_REWRITTEN
        CoreDecision.GROUP_MEMORY -> SpecDecision.GROUP_MEMORY
        CoreDecision.TICK -> SpecDecision.TICK
        CoreDecision.INSTALLED -> SpecDecision.INSTALLED
        CoreDecision.PREFS_APPLIED -> SpecDecision.PREFS_APPLIED
        CoreDecision.NOOP -> SpecDecision.NOOP
    }

    /** [CoreWorld] over [FakeWorld]: the same reads the production adapter would perform. */
    private class FakeCoreWorld(private val world: FakeWorld) : CoreWorld {

        override fun snapshot(key: String): RowSnapshot? {
            val entry = world.entry(key) ?: return null
            val row = world.row(key) ?: return null
            return RowSnapshot(
                key = key,
                pkg = entry.pkg,
                groupKey = entry.groupKey,
                onKeyguard = row.onKeyguard,
                isHeadsUp = row.isHeadsUp,
                isPinned = row.isPinned,
                isChildInGroup = row.isChildInGroup(),
                isSummaryWithChildren = row.isSummaryWithChildren,
                isGroupSummary = entry.isSummary,
                expandedUngated = row.isExpanded(true),
                hasUserChangedExpansion = row.hasUserChangedExpansion,
                userExpanded = row.userExpanded,
                groupExpanded = row.isGroupExpanded(),
                pipelineGrouped = world.pipelineGrouped(key),
                pkgHasLiveSummary = world.allEntries().any { it.pkg == entry.pkg && it.isSummary },
                whenMillis = entry.whenMillis,
                postTime = entry.postTime,
                expandedWhenPinned = row.expandedWhenPinned,
                arrowPresent = row.arrowPresent,
                childCount = 0,
                isDozing = false,
            )
        }

        override fun childrenOf(summaryKey: String): List<RowSnapshot> =
            world.childrenOf(summaryKey).mapNotNull { snapshot(it.key) }

        override fun summaries(): List<RowSnapshot> =
            world.allEntries().filter { it.isSummary }.mapNotNull { snapshot(it.key) }

        override fun summaryKeyOf(key: String): String? = world.entry(key)?.summaryKey

        override fun wallNow(): Long = world.clock.wallClockMs

        override fun uptimeNow(): Long = world.clock.uptimeMs
    }
}
