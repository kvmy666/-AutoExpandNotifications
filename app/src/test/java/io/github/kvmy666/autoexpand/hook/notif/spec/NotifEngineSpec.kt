package io.github.kvmy666.autoexpand.hook.notif.spec

import io.github.kvmy666.autoexpand.hook.notif.PrefsFacts
import io.github.kvmy666.autoexpand.hook.notif.fake.FakeClock
import io.github.kvmy666.autoexpand.hook.notif.fake.FakeEntry
import io.github.kvmy666.autoexpand.hook.notif.fake.FakeGroupManager
import io.github.kvmy666.autoexpand.hook.notif.fake.FakeHeadsUpManager
import io.github.kvmy666.autoexpand.hook.notif.fake.FakePresenter
import io.github.kvmy666.autoexpand.hook.notif.fake.FakeRow

/**
 * The engine contract: one typed event in, one [Outcome] plus a [Write] list out.
 *
 * This file is the JVM surface of the R2 harness (lane R2 / item B2). It is deliberately pure
 * Kotlin — no `android.*` beyond the value types [PrefsFacts] already exposes — so that the
 * current Engine 2 can be replayed over the live-quoted fakes without a device.
 *
 * The three guarantees the contract encodes:
 *  1. **No silent failure** (owner item 8, CT-X10): every event returns an [Outcome] whose
 *     `reason`, `source` and `logLine` are non-blank. [Outcome] enforces this in its `init`.
 *  2. **One writer per property** (owner item 3, CT-X10): every mutation is a [Write] carrying
 *     the surface, key and property. [propertyId] is the identity a test groups by.
 *  3. **Surface ownership** (owner items 1/7, REV1 §2.1): HUD, SHADE, GROUP and LS never write
 *     each other's property. [Surface.STATE] is the engine's own bookkeeping (token, HUD slot,
 *     collapse memory), not a user-visible surface.
 */
enum class Surface(val label: String) {
    /** `mExpandedWhenPinned`, the heads-up manager's expanded flag, the HUD lifecycle slot. */
    HUD("hud"),

    /** `mIsSystemExpanded` / row user expansion when the shade is the surface. */
    SHADE("shade"),

    /** The `isExpanded(allowOnKeyguard)` argument — never the row's expansion state. */
    LS("ls"),

    /** `GroupExpansionManagerImpl.mExpandedGroups`. */
    GROUP("group"),

    /** Engine bookkeeping: `aeV2LsAllow`, the newest/collapse slots, HUD membership. */
    STATE("state"),
}

/** One property write. `value` is `Any?` so a boolean, a key or a timestamp share one record. */
data class Write(
    val surface: Surface,
    val key: String,
    val property: String,
    val value: Any?,
    val source: String,
) {
    /** The identity used for the one-writer assertion. */
    val propertyId: String get() = "${surface.name}/$key/$property"

    override fun toString(): String =
        "${surface.label}:$key:$property=${value ?: "null"} ($source)"
}

/** The event's primary outcome. `reason` is always a short stable token. */
enum class SpecDecision {
    REGISTERED,
    ATTACHED,
    UPDATED,
    EXPAND,
    ALREADY_EXPANDED,
    EXPAND_GROUP,
    COLLAPSE,
    SKIP,
    DEFER,
    ALLOW,
    VETO,
    REPLACE,
    SCHEDULED,
    PIN_SETTER_ABSENT,
    CANCELLED,
    SWIPED,
    READ_REWRITTEN,
    GROUP_MEMORY,
    TICK,
    INSTALLED,
    PREFS_APPLIED,
    NOOP,
}

/**
 * The non-silent result of handling one event.
 *
 * `init` rejects a blank reason/source/log line: a model (or a future engine) cannot return an
 * unspecified outcome, which is CT-X10's structural half.
 */
data class Outcome(
    val decision: SpecDecision,
    val reason: String,
    val source: String,
    val logLine: String,
) {
    init {
        require(reason.isNotBlank()) { "Outcome.reason must not be blank" }
        require(source.isNotBlank()) { "Outcome.source must not be blank" }
        require(logLine.isNotBlank()) { "Outcome.logLine must not be blank" }
    }
}

/**
 * Every event the current engine observes or is driven by.
 *
 * The first block is the harness's own vocabulary (owner/SystemUI actions); the second block is
 * the SystemUI method calls Engine 2 hooks. They are separate because a hooked call and a user
 * gesture have different owners even when they touch the same property.
 */
sealed interface EngineEvent {

    // ── harness / lifecycle ─────────────────────────────────────────────────
    /** A notification was posted. Registers it; the cold trigger is [Attach]. */
    data class Post(val entry: FakeEntry) : EngineEvent

    /** `onNotificationUpdated` — new content for an existing row. */
    data class Update(val entry: FakeEntry) : EngineEvent

    /** `onAttachedToWindow` — the row entered the list. */
    data class Attach(val entry: FakeEntry) : EngineEvent

    /** `setOnKeyguard` — the keyguard state changed for every row. */
    data class Keyguard(val on: Boolean) : EngineEvent

    /** The debug/user preference snapshot (`refreshPrefs`). */
    data class Prefs(val facts: PrefsFacts) : EngineEvent

    /** Fake time advance; runs everything `postDelayed` scheduled up to the new time. */
    data class Tick(val ms: Long) : EngineEvent

    /** Owner swipe-down gesture on a banner. */
    data class Swipe(val entry: FakeEntry) : EngineEvent

    /** The user tapped a row's real arrow. */
    data class UserArrow(val entry: FakeEntry) : EngineEvent

    /** The user tapped a summary's arrow (the group-memory observer). */
    data class UserGroupToggle(val entry: FakeEntry, val expanded: Boolean) : EngineEvent

    /** The banner was removed (timeout, cancel, app withdrawal). */
    data class Cancel(val entry: FakeEntry) : EngineEvent

    // ── SystemUI calls Engine 2 hooks ───────────────────────────────────────
    /** `ExpandableNotificationRow.setSystemExpanded(boolean)` as SystemUI called it. */
    data class ShadeSystemExpanded(val entry: FakeEntry, val requested: Boolean) : EngineEvent

    /** `ExpandableNotificationRow.setHeadsUp(boolean)`. */
    data class HeadsUp(val entry: FakeEntry, val up: Boolean) : EngineEvent

    /** `ExpandableNotificationRow.setPinnedStatus(PinnedStatus)`. */
    data class Pinned(val entry: FakeEntry, val pinned: Boolean) : EngineEvent

    /** `ExpandableNotificationRow.resetUserExpansion()`. */
    data class ResetUserExpansion(val entry: FakeEntry) : EngineEvent

    /** `HeadsUpManagerImpl.showNotification(NotificationEntry, boolean)` offer. */
    data class HudOffer(val entry: FakeEntry) : EngineEvent

    /** The heads-up window ended (`setHeadsUp(false)` reached the row). */
    data class HudEnd(val entry: FakeEntry) : EngineEvent

    /** `ExpandableNotificationRow.isExpanded(boolean allowOnKeyguard)` read. */
    data class SystemIsExpanded(val entry: FakeEntry, val allowOnKeyguard: Boolean) : EngineEvent

    /** `GroupExpansionManagerImpl.setGroupExpanded(entry, expanded)` as SystemUI called it. */
    data class SystemGroupSetExpanded(
        val entry: FakeEntry,
        val expanded: Boolean,
        val userInitiated: Boolean,
    ) : EngineEvent

    /** Install request. The answer records what the process actually installed. */
    data class Install(
        val engine1: Boolean = true,
        val engine2: Boolean = true,
    ) : EngineEvent
}

/** One engine's install contribution, as `MainHook.kt:94,125` performs it today. */
data class EngineInstall(
    val name: String,
    /** Which hook families this engine binds. */
    val hooks: String,
    /** True when the engine's write bodies early-return under Engine 2 (`v2OwnsHud`). */
    val gatedUnderV2: Boolean,
)

/**
 * Install census used by CT-X9.
 *
 * `activeWriter` is the *effective* writer per surface, not the install count: the live process
 * installs both engines but Engine 1's notification bodies are gated under V2, so exactly one
 * engine may write each surface.
 */
data class InstallPlan(
    val installed: List<EngineInstall>,
    val activeWriter: Map<Surface, String>,
)

/**
 * The world the engine is parameterised by: a row registry, the group manager, the heads-up
 * manager, the presenter and the fake clock. Nothing here sleeps; scheduled work runs on [Tick].
 */
class FakeWorld {
    val clock = FakeClock()
    val groups = FakeGroupManager()
    val headsUp = FakeHeadsUpManager()
    val presenter = FakePresenter(headsUp)

    /** The activity-starter block's counter: a swipe must never increment it (H16). */
    var appLaunches: Int = 0

    private val entries = LinkedHashMap<String, FakeEntry>()
    private val rows = LinkedHashMap<String, FakeRow>()
    private val pipelineOverrides = HashMap<String, Boolean?>()
    private val tasks = ArrayList<Scheduled>()

    class Scheduled(val dueMs: Long, val block: () -> Unit)

    /** Registers the notification and creates its row with the live flag defaults. */
    fun register(entry: FakeEntry): FakeRow {
        entries[entry.key] = entry
        if (entry.isSummary) groups.registerSummary(entry)
        return rows.getOrPut(entry.key) {
            FakeRow(
                key = entry.key,
                pkg = entry.pkg,
                groupKey = entry.groupKey,
                entry = entry,
                groupManager = groups,
                presenter = presenter,
            ).also { row ->
                // `isSummaryWithChildren` becomes true when the summary adopts its children;
                // notification shapes are the header may still be false on the first pass (D6).
                if (entry.isSummary) {
                    row.isSummaryWithChildren = true
                    row.isGroupSummary = true
                }
                if (entry.summaryKey != null && entry.summaryKey != entry.key) {
                    row.childInGroup = true
                }
            }
        }
    }

    fun row(key: String): FakeRow? = rows[key]

    fun rowOf(entry: FakeEntry): FakeRow = register(entry)

    fun entry(key: String): FakeEntry? = entries[key]

    fun allEntries(): List<FakeEntry> = entries.values.toList()

    /** Children registered for a summary, in registration order. */
    fun childrenOf(summaryKey: String): List<FakeEntry> =
        entries.values.filter { it.summaryKey == summaryKey && it.key != summaryKey }

    /** Override the pipeline's group verdict (the re-parent window, D18). */
    fun setPipelineGrouped(key: String, grouped: Boolean?) {
        pipelineOverrides[key] = grouped
    }

    /**
     * `RowApi.pipelineGroupedOf`: true when the row's parent holds a live summary, false when it
     * is parented to the root (a standalone, or a promoted lone child), null when unknown.
     */
    fun pipelineGrouped(key: String): Boolean? {
        if (pipelineOverrides.containsKey(key)) return pipelineOverrides[key]
        val entry = entries[key] ?: return null
        val summaryKey = entry.summaryKey ?: return false
        return groups.summaryOf(entry) != null && summaryKey.isNotEmpty()
    }

    fun postDelayed(delayMs: Long, block: () -> Unit) {
        tasks += Scheduled(clock.uptimeMs + delayMs, block)
    }

    /** Runs every task due at the current uptime, including tasks those tasks schedule. */
    fun runDue(): Int {
        var ran = 0
        while (ran < MAX_TASKS_PER_TICK) {
            val next = tasks.filter { it.dueMs <= clock.uptimeMs }.minByOrNull { it.dueMs } ?: break
            tasks.remove(next)
            next.block()
            ran++
        }
        return ran
    }

    fun pendingTasks(): Int = tasks.size

    private companion object {
        const val MAX_TASKS_PER_TICK = 512
    }
}

/**
 * What the new engine must expose to be contract-tested. The current Engine 2 is replayed by
 * [LegacyEngineModel]; a future engine implements the same interface and inherits the contract.
 */
interface NotifEngineSpec {
    /** The fake world this engine mutates. */
    val world: FakeWorld

    /** What this process installs and which engine actually writes each surface. */
    val installPlan: InstallPlan

    /** Writes performed by the most recent [handle] call (including timers it ran). */
    val writes: List<Write>

    /** Handles one event. Must never return a blank [Outcome]. */
    fun handle(event: EngineEvent): Outcome
}

typealias EngineFactory = () -> NotifEngineSpec

// ── small event helpers, so a scenario reads like the live trigger ──────────

fun NotifEngineSpec.post(entry: FakeEntry): Outcome = handle(EngineEvent.Post(entry))
fun NotifEngineSpec.attach(entry: FakeEntry): Outcome = handle(EngineEvent.Attach(entry))
fun NotifEngineSpec.update(entry: FakeEntry): Outcome = handle(EngineEvent.Update(entry))
fun NotifEngineSpec.keyguard(on: Boolean): Outcome = handle(EngineEvent.Keyguard(on))
fun NotifEngineSpec.prefs(facts: PrefsFacts): Outcome = handle(EngineEvent.Prefs(facts))
fun NotifEngineSpec.tick(ms: Long): Outcome = handle(EngineEvent.Tick(ms))
fun NotifEngineSpec.swipe(entry: FakeEntry): Outcome = handle(EngineEvent.Swipe(entry))
fun NotifEngineSpec.userArrow(entry: FakeEntry): Outcome = handle(EngineEvent.UserArrow(entry))
fun NotifEngineSpec.userGroupToggle(entry: FakeEntry, expanded: Boolean): Outcome =
    handle(EngineEvent.UserGroupToggle(entry, expanded))
fun NotifEngineSpec.cancel(entry: FakeEntry): Outcome = handle(EngineEvent.Cancel(entry))
fun NotifEngineSpec.shadeSystemExpanded(entry: FakeEntry, requested: Boolean): Outcome =
    handle(EngineEvent.ShadeSystemExpanded(entry, requested))
fun NotifEngineSpec.headsUp(entry: FakeEntry, up: Boolean): Outcome =
    handle(EngineEvent.HeadsUp(entry, up))
fun NotifEngineSpec.pinned(entry: FakeEntry, pinned: Boolean): Outcome =
    handle(EngineEvent.Pinned(entry, pinned))
fun NotifEngineSpec.resetUserExpansion(entry: FakeEntry): Outcome =
    handle(EngineEvent.ResetUserExpansion(entry))
fun NotifEngineSpec.hudOffer(entry: FakeEntry): Outcome = handle(EngineEvent.HudOffer(entry))
fun NotifEngineSpec.hudEnd(entry: FakeEntry): Outcome = handle(EngineEvent.HudEnd(entry))
fun NotifEngineSpec.systemIsExpanded(entry: FakeEntry, allowOnKeyguard: Boolean): Outcome =
    handle(EngineEvent.SystemIsExpanded(entry, allowOnKeyguard))
fun NotifEngineSpec.systemGroupSetExpanded(
    entry: FakeEntry,
    expanded: Boolean,
    userInitiated: Boolean,
): Outcome = handle(EngineEvent.SystemGroupSetExpanded(entry, expanded, userInitiated))
fun NotifEngineSpec.install(engine1: Boolean = true, engine2: Boolean = true): Outcome =
    handle(EngineEvent.Install(engine1, engine2))

/** Post then attach — the two-step arrival every shade scenario starts with. */
fun NotifEngineSpec.postAndAttach(entry: FakeEntry): Outcome {
    post(entry)
    return attach(entry)
}
