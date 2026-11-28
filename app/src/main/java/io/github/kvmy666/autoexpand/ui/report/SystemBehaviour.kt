package io.github.kvmy666.autoexpand.ui.report

import io.github.kvmy666.autoexpand.hook.notif.diag.CounterRow
import io.github.kvmy666.autoexpand.hook.notif.diag.DecisionRow
import io.github.kvmy666.autoexpand.hook.notif.diag.DiagSnapshot
import io.github.kvmy666.autoexpand.hook.notif.diag.HookStatRow

/** One read-only row in the Notifications › System behaviour section. */
data class SystemBehaviourRow(
    val title: String,
    val description: String,
    val status: String,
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
        title = "Heads-up",
        surface = "HUD",
        caps = listOf(
            "showNotification", "onEntryAdded", "presenterOnExpandClicked", "notifyHeightChanged",
        ),
        hookTokens = listOf(
            "setPinnedStatus", "setHeadsUp", "onExpandClicked", "showNotification", "onEntryAdded",
        ),
        labelTokens = listOf("pinned", "headsup"),
        decisionTokens = listOf("ALLOW", "REPLACE", "VETO", "PINNED", "UNPINNED", "CANCELLED"),
        staticDescription = "Expands the banner to the full body. Group children wait for the " +
            "banner to end before collapsing.",
    ),
    SurfaceSpec(
        title = "Shade",
        surface = "SHADE",
        caps = listOf("expansionWrite", "selectLayout", "calculateVisibleType"),
        hookTokens = listOf(
            "setSystemExpanded", "onNotificationUpdated", "onAttachedToWindow", "selectLayout",
        ),
        labelTokens = listOf("shade", "onNotificationUpdated", "onAttachedToWindow"),
        decisionTokens = emptyList(),
        staticDescription = "Expands notifications on arrival. Group summaries open in place.",
    ),
    SurfaceSpec(
        title = "Lock screen",
        surface = "LS",
        caps = listOf("expansionRead", "isPinned"),
        hookTokens = listOf("isExpanded", "setOnKeyguard"),
        labelTokens = listOf("isExpanded", "keyguard"),
        decisionTokens = listOf("READ_REWRITTEN"),
        staticDescription = "Expands in place. Group expansion is skipped so neighbouring rows " +
            "keep their space.",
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
        staticDescription = "The summary shows the newest message; children stay one line unless " +
            "enabled above.",
    ),
)

/**
 * Builds the System behaviour section from a live dump.
 *
 * When [snapshot] is null the exact R6 static text is returned and [note] says why the live
 * dump is unavailable, so a missing SystemUI receiver is visible instead of silent.
 */
fun systemBehaviourUi(
    snapshot: DiagSnapshot?,
    unavailableReason: String? = null,
    staleReason: String? = null,
): SystemBehaviourUi {
    if (snapshot == null) {
        val reason = unavailableReason?.takeIf { it.isNotBlank() } ?: "no dump received"
        return SystemBehaviourUi(
            headline = "Static description",
            note = "Live dump unavailable ($reason); showing the static description.",
            rows = SURFACES.map { SystemBehaviourRow(it.title, it.staticDescription, "—") },
        )
    }

    val requiredMissing = snapshot.missingRequired()
    val engine = when {
        !snapshot.runtime.engineReady -> "engine not ready"
        requiredMissing.isNotEmpty() -> "engine ready, missing " +
            requiredMissing.joinToString(",") { it.name }
        else -> "engine ready"
    }
    val family = snapshot.runtime.family.ifBlank { "unknown" }
    val note = when {
        staleReason != null -> "Live refresh unavailable ($staleReason); showing the last saved dump."
        snapshot.truncated -> "Dump truncated; counts cover the retained rows only."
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
        SystemBehaviourRow(
            title = spec.title,
            description = description(counters, decisions),
            status = status(snapshot, spec, hooks),
        )
    }
    return SystemBehaviourUi(
        headline = "Live from SystemUI · $engine · family=$family",
        note = note,
        rows = rows,
    )
}

private fun status(
    snapshot: DiagSnapshot,
    spec: SurfaceSpec,
    hooks: List<HookStatRow>,
): String {
    if (!snapshot.runtime.engineReady) return "engine off"
    val requiredMissing = snapshot.missingRequired()
    if (requiredMissing.isNotEmpty()) {
        return "missing " + requiredMissing.joinToString(",") { it.name }
    }
    val failed = hooks.filter { it.failures > 0 }
    if (failed.isNotEmpty()) {
        return "hook FAIL " + failed.take(2).joinToString(",") { it.name }
    }
    if (hooks.none { it.bound > 0 }) return "not bound"
    val optionalMissing = spec.caps.mapNotNull { name ->
        snapshot.cap(name)?.takeIf { !it.present }?.name
    }
    return if (optionalMissing.isEmpty()) "OK" else "partial " + optionalMissing.joinToString(",")
}

private fun description(counters: List<CounterRow>, decisions: List<DecisionRow>): String {
    val applied = counters.sumOf { it.applied }
    val skipped = counters.sumOf { it.skipped }
    val failed = counters.sumOf { it.failed }
    val writes = if (counters.isEmpty()) {
        "no writes yet"
    } else {
        "$applied applied / $skipped skipped / $failed failed"
    }
    val last = decisions.lastOrNull()
    val decision = if (last == null) {
        "no decisions yet"
    } else {
        "last ${last.decision} (${last.reason})"
    }
    return "$writes · $decision"
}
