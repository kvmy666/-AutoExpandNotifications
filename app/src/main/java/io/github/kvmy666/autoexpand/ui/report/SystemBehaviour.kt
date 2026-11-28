package io.github.kvmy666.autoexpand.ui.report

import io.github.kvmy666.autoexpand.hook.notif.diag.CounterRow
import io.github.kvmy666.autoexpand.hook.notif.diag.DecisionRow
import io.github.kvmy666.autoexpand.hook.notif.diag.DiagSnapshot
import io.github.kvmy666.autoexpand.hook.notif.diag.HookStatRow

/** How a surface is doing, in the same three colours used everywhere. */
enum class SystemHealth { WORKING, PARTIAL, OFF, UNKNOWN }

/** One read-only row in the Notifications › How it works now section. */
data class SystemBehaviourRow(
    val title: String,
    val description: String,
    val status: String,
    val health: SystemHealth,
)

data class SystemBehaviourUi(
    val headline: String,
    val note: String?,
    val rows: List<SystemBehaviourRow>,
)

private data class SurfaceSpec(
    val title: String,
    val surface: String,
    val caps: List<String>,
    val hookTokens: List<String>,
    val labelTokens: List<String>,
    val decisionTokens: List<String>,
    val staticDescription: String,
)

private val SURFACES = listOf(
    SurfaceSpec(
        title = "Pop-up notifications",
        surface = "HUD",
        caps = listOf(
            "showNotification", "onEntryAdded", "presenterOnExpandClicked", "notifyHeightChanged",
        ),
        hookTokens = listOf(
            "setPinnedStatus", "setHeadsUp", "onExpandClicked", "showNotification", "onEntryAdded",
        ),
        labelTokens = listOf("pinned", "headsup"),
        decisionTokens = listOf("ALLOW", "REPLACE", "VETO", "PINNED", "UNPINNED", "CANCELLED"),
        staticDescription = "Opens a pop-up to the full message.",
    ),
    SurfaceSpec(
        title = "Notification shade",
        surface = "SHADE",
        caps = listOf("expansionWrite", "selectLayout", "calculateVisibleType"),
        hookTokens = listOf(
            "setSystemExpanded", "onNotificationUpdated", "onAttachedToWindow", "selectLayout",
        ),
        labelTokens = listOf("shade", "onNotificationUpdated", "onAttachedToWindow"),
        decisionTokens = emptyList(),
        staticDescription = "Opens notifications when they arrive.",
    ),
    SurfaceSpec(
        title = "Lock screen",
        surface = "LS",
        caps = listOf("expansionRead", "isPinned"),
        hookTokens = listOf("isExpanded", "setOnKeyguard"),
        labelTokens = listOf("isExpanded", "keyguard"),
        decisionTokens = listOf("READ_REWRITTEN"),
        staticDescription = "Opens notifications on the lock screen.",
    ),
    SurfaceSpec(
        title = "Groups",
        surface = "GROUP",
        caps = listOf(
            "setGroupExpanded", "collapseGroups", "childrenContainer", "addNotification",
        ),
        hookTokens = listOf("setGroupExpanded", "collapseGroups", "addNotification"),
        labelTokens = listOf("swipe"),
        decisionTokens = listOf("EXPAND_GROUP", "GROUP_MEMORY"),
        staticDescription = "Opens a group when you open it.",
    ),
)

/**
 * Builds the How it works now section from a live dump.
 *
 * When [snapshot] is null the static text is returned and [note] says why the live check is
 * unavailable, so a missing answer is visible instead of silent.
 */
fun systemBehaviourUi(
    snapshot: DiagSnapshot?,
    unavailableReason: String? = null,
    staleReason: String? = null,
): SystemBehaviourUi {
    if (snapshot == null) {
        return SystemBehaviourUi(
            headline = "Not checked yet",
            note = "The live check is unavailable. Showing what usually happens.",
            rows = SURFACES.map {
                SystemBehaviourRow(
                    title = it.title,
                    description = it.staticDescription,
                    status = "Not checked",
                    health = SystemHealth.UNKNOWN,
                )
            },
        )
    }

    val requiredMissing = snapshot.missingRequired()
    val note = when {
        staleReason != null -> "Showing the last saved check."
        snapshot.truncated -> "Some rows could not be read."
        else -> null
    }
    val rows = SURFACES.map { spec ->
        val hooks = snapshot.hooks.filter { hook ->
            spec.hookTokens.any { hook.name.contains(it, ignoreCase = true) }
        }
        val counters = snapshot.counters.filter { it.surface.equals(spec.surface, ignoreCase = true) }
        val decisions = snapshot.decisions.filter { decision ->
            spec.labelTokens.any { decision.label.contains(it, ignoreCase = true) } ||
                spec.decisionTokens.any { decision.decision.equals(it, ignoreCase = true) }
        }
        val health = health(snapshot, spec, hooks)
        SystemBehaviourRow(
            title = spec.title,
            description = description(counters, decisions),
            status = healthText(health),
            health = health,
        )
    }
    return SystemBehaviourUi(
        headline = if (requiredMissing.isEmpty()) "Checked just now" else "Needs attention",
        note = note,
        rows = rows,
    )
}

private fun health(
    snapshot: DiagSnapshot,
    spec: SurfaceSpec,
    hooks: List<HookStatRow>,
): SystemHealth {
    if (!snapshot.runtime.engineReady) return SystemHealth.OFF
    if (snapshot.missingRequired().isNotEmpty()) return SystemHealth.OFF
    if (hooks.any { it.failures > 0 }) return SystemHealth.OFF
    if (hooks.none { it.bound > 0 }) return SystemHealth.OFF
    val optionalMissing = spec.caps.mapNotNull { name ->
        snapshot.cap(name)?.takeIf { !it.present }?.name
    }
    return if (optionalMissing.isEmpty()) SystemHealth.WORKING else SystemHealth.PARTIAL
}

private fun healthText(health: SystemHealth): String = when (health) {
    SystemHealth.WORKING -> "Working"
    SystemHealth.PARTIAL -> "Some parts off"
    SystemHealth.OFF -> "Not working"
    SystemHealth.UNKNOWN -> "Not checked"
}

private fun description(counters: List<CounterRow>, decisions: List<DecisionRow>): String {
    if (counters.isEmpty() && decisions.isEmpty()) return "No activity yet."
    val applied = counters.sumOf { it.applied }
    val skipped = counters.sumOf { it.skipped }
    val failed = counters.sumOf { it.failed }
    return buildString {
        append(applied).append(" opened, ").append(skipped).append(" skipped")
        if (failed > 0) append(", ").append(failed).append(" failed")
        append('.')
    }
}
