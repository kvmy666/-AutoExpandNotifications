package io.github.kvmy666.autoexpand.selftest

import io.github.kvmy666.autoexpand.hook.notif.diag.CapsRow
import io.github.kvmy666.autoexpand.hook.notif.diag.DecisionRow
import io.github.kvmy666.autoexpand.hook.notif.diag.DiagKey
import io.github.kvmy666.autoexpand.hook.notif.diag.DiagSnapshot
import io.github.kvmy666.autoexpand.report.FeatureFacts
import io.github.kvmy666.autoexpand.report.SelfTestStatus

/**
 * Pure verdict logic: no Android, no clock, no I/O.
 *
 * Input is exactly what a report stores — the dump before, the dump after, the module log slice and
 * the keys the runner posted. Replay fixtures under `src/test/resources/replay/` call this directly.
 */
object SelfTestVerdict {

    data class Delta(
        val newDecisions: List<DecisionRow>,
        val applied: Map<String, Int>,
        val skipped: Map<String, Map<String, Int>>,
        val failed: Map<String, Int>,
    )

    fun delta(before: DiagSnapshot?, after: DiagSnapshot): Delta {
        val beforeSeq = before?.decisions?.lastOrNull()?.seq ?: 0L
        val afterSeq = after.decisions.lastOrNull()?.seq ?: 0L
        val beforeCounters = before?.counters.orEmpty()
            .associateBy { key(it.surface, it.property) }
        // A SystemUI restart resets the seq and the counters; treat the after-dump as all new.
        val decisionsRestarted = before != null && afterSeq < beforeSeq
        val newDecisions = if (before == null || decisionsRestarted) after.decisions
        else after.decisions.filter { it.seq > beforeSeq }
        val applied = LinkedHashMap<String, Int>()
        val skipped = LinkedHashMap<String, Map<String, Int>>()
        val failed = LinkedHashMap<String, Int>()
        for (row in after.counters) {
            val id = key(row.surface, row.property)
            val old = beforeCounters[id]
            val restarted = old != null &&
                (row.applied < old.applied || row.skipped < old.skipped || row.failed < old.failed)
            val baseApplied = if (restarted) 0 else old?.applied ?: 0
            val baseSkipped = if (restarted) emptyMap() else old?.reasons.orEmpty()
            val baseFailed = if (restarted) 0 else old?.failed ?: 0
            if (row.applied - baseApplied > 0) applied[id] = row.applied - baseApplied
            if (row.failed - baseFailed > 0) failed[id] = row.failed - baseFailed
            val reasons = LinkedHashMap<String, Int>()
            for ((reason, count) in row.reasons) {
                val diff = count - (baseSkipped[reason] ?: 0)
                if (diff > 0) reasons[reason] = diff
            }
            if (reasons.isNotEmpty()) skipped[id] = reasons
        }
        return Delta(newDecisions, applied, skipped, failed)
    }

    fun judge(
        id: SelfTestId,
        posted: PostedNotification,
        before: DiagSnapshot?,
        after: DiagSnapshot?,
        logs: LogSlice,
        features: FeatureFacts = FeatureFacts(),
    ): SelfTestResult {
        val featureOff = featureOffReason(id, features)
        if (featureOff != null) return skipped(id, "feature-off: $featureOff")
        if (after == null) {
            return failed(id, "diag dump unavailable after post; cannot verify the engine")
        }
        // A UI that genuinely lacks a piece cannot pass the scenario, but it is not a failure of
        // the engine on that UI. Report SKIP with the missing capability name (TASK ENG1).
        val missing = missingCapability(id, after)
        if (missing != null) return skipped(id, "capability missing: $missing")
        val d = delta(before, after)
        return when (id) {
            SelfTestId.HUD_SINGLE, SelfTestId.HUD_MESSAGING, SelfTestId.HUD_ONGOING,
            SelfTestId.HUD_CUSTOM_VIEW, SelfTestId.HUD_WHEN_ZERO ->
                judgeHud(id, posted, d, after, logs)
            SelfTestId.HUD_UPDATE -> judgeHudUpdate(id, posted, d, after, logs)
            SelfTestId.HUD_CANCEL -> judgeHudCancel(id, posted, d, logs)
            SelfTestId.HUD_GROUP_SUMMARY_FIRST, SelfTestId.HUD_GROUP_CHILD_FIRST ->
                judgeHudGroup(id, posted, d, after, logs)
            SelfTestId.HUD_STALE_FRESH -> judgeStaleFresh(id, posted, d, after, logs)
            SelfTestId.SHADE_SINGLE -> judgeShadeSingle(id, posted, d, after, logs)
            SelfTestId.SHADE_GROUP -> judgeShadeGroup(id, posted, d, after, logs)
            SelfTestId.LOCKSCREEN_ROW -> judgeLockscreen(id, posted, d, after, logs)
        }
    }

    private fun judgeHud(
        id: SelfTestId,
        posted: PostedNotification,
        d: Delta,
        after: DiagSnapshot,
        logs: LogSlice,
    ): SelfTestResult {
        val hashes = hashes(posted.keys)
        val decisions = d.newDecisions.filter { it.hash in hashes }
        val arrow = d.applied["HUD.arrowExpand"] ?: 0
        val fallback = d.applied["HUD.arrowFallback"] ?: 0
        val failed = d.failed["HUD.arrowExpand"] ?: 0
        val expand = decisions.firstOrNull {
            it.decision == "EXPAND" && (it.reason == "hud-pinned-0ms" || it.reason.startsWith("headsup"))
        }
        val logHit = logHasHudExpand(logs, posted.keys)
        if (failed > 0) {
            return failed(id, "arrow write failed=${failed}; ${arrowCapability(after)}",
                evidence(decisions, logs))
        }
        if (expand != null || ((arrow > 0 || fallback > 0) && logHit)) {
            val primitive = when {
                arrow > 0 -> "arrow"
                fallback > 0 -> "height-fallback"
                else -> "recorded-decision"
            }
            return passed(id, "arrow applied=$primitive decision=${expand?.reason ?: "log"}",
                evidence(decisions, logs))
        }
        val skip = decisions.firstOrNull { it.decision == "SKIP" || it.decision == "VETO" }
        if (skip != null) {
            return failed(id,
                "arrow write skipped reason=${skip.reason}; ${arrowCapability(after)}",
                evidence(listOf(skip), logs))
        }
        if (arrow > 0 || fallback > 0) {
            return failed(id, "arrow applied but no HUD decision for the posted key",
                evidence(decisions, logs))
        }
        val skipReason = d.skipped["HUD.arrowExpand"]?.keys?.firstOrNull()
        if (skipReason != null) {
            return failed(id,
                "arrow write skipped reason=$skipReason; ${arrowCapability(after)}",
                evidence(decisions, logs))
        }
        return failed(id, "no HUD expansion decision observed for the posted key",
            evidence(decisions, logs))
    }

    private fun judgeHudUpdate(
        id: SelfTestId,
        posted: PostedNotification,
        d: Delta,
        after: DiagSnapshot,
        logs: LogSlice,
    ): SelfTestResult {
        val hashes = hashes(posted.keys)
        val decisions = d.newDecisions.filter { it.hash in hashes }
        // A live same-key update reaches the engine while the banner is still pinned; the engine
        // answers SKIP/headsup and does not write again. That is correct: the initial expansion
        // may predate the before-snapshot, so the module log line is valid pinned evidence.
        val updateSkip = decisions.lastOrNull {
            it.label == "onNotificationUpdated" && it.decision == "SKIP" && it.reason == "headsup"
        }
        if (updateSkip != null) {
            val failedWrites = (d.failed["HUD.arrowExpand"] ?: 0) +
                (d.failed["HUD.expandedWhenPinned"] ?: 0)
            if (failedWrites > 0) {
                return failed(id,
                    "arrow write failed=${failedWrites}; ${arrowCapability(after)}",
                    evidence(decisions, logs))
            }
            val pinnedEvidence = (d.applied["HUD.arrowExpand"] ?: 0) > 0 ||
                (d.applied["HUD.arrowFallback"] ?: 0) > 0 ||
                decisions.any {
                    it.decision == "EXPAND" &&
                        (it.reason == "hud-pinned-0ms" || it.reason == "already-pinned")
                } ||
                logHasHudExpand(logs, posted.keys)
            // The applied counter survives the 60-row decision ring: a collapse of our pinned
            // expansion writes HUD.expandedWhenPinned=false even when the UNPINNED row is gone.
            val collapseWrites = d.applied["HUD.expandedWhenPinned"] ?: 0
            val collapseAfter = decisions.any {
                it.seq > updateSkip.seq &&
                    it.decision in setOf("COLLAPSE", "UNPINNED", "CANCELLED")
            }
            if (!pinnedEvidence) {
                return failed(id,
                    "update skipped reason=headsup but no pinned-expand evidence; " +
                        arrowCapability(after),
                    evidence(decisions, logs))
            }
            if (collapseWrites > 0) {
                return failed(id,
                    "collapse write after the same-key update " +
                        "(HUD.expandedWhenPinned applied=$collapseWrites); " +
                        arrowCapability(after),
                    evidence(decisions, logs))
            }
            if (collapseAfter) {
                return failed(id,
                    "collapse write after the same-key update; ${arrowCapability(after)}",
                    evidence(decisions, logs))
            }
            return passed(id, "update kept the pinned-expanded banner; no collapse write",
                evidence(decisions, logs))
        }
        val updated = decisions.any { it.label == "onNotificationUpdated" || it.decision == "UPDATED" }
        val base = judgeHud(id, posted, d, after, logs)
        if (base.status == SelfTestStatus.FAIL) return base
        if (!updated) {
            return failed(id, "same-key update was not observed by the engine",
                evidence(decisions, logs))
        }
        return passed(id, "update observed and ${base.reason}", base.evidence)
    }

    private fun judgeHudCancel(
        id: SelfTestId,
        posted: PostedNotification,
        d: Delta,
        logs: LogSlice,
    ): SelfTestResult {
        val hashes = hashes(posted.keys)
        val decisions = d.newDecisions.filter { it.hash in hashes }
        val cancel = decisions.firstOrNull { it.decision == "CANCELLED" }
        if (cancel == null) {
            return failed(id, "cancel was not observed by the engine", evidence(decisions, logs))
        }
        val failedWrites = d.failed.entries.filter { it.key.startsWith("HUD.") || it.key.startsWith("SHADE.") }
        if (failedWrites.isNotEmpty()) {
            return failed(id,
                "writes failed after cancel: " +
                    failedWrites.joinToString(",") { "${it.key}=${it.value}" },
                evidence(decisions, logs))
        }
        return passed(id, "cancel observed; hud state released", evidence(decisions, logs))
    }

    private fun judgeHudGroup(
        id: SelfTestId,
        posted: PostedNotification,
        d: Delta,
        after: DiagSnapshot,
        logs: LogSlice,
    ): SelfTestResult {
        val hashes = hashes(posted.keys)
        val decisions = d.newDecisions.filter { it.hash in hashes }
        val arrow = d.applied["HUD.arrowExpand"] ?: 0
        val fallback = d.applied["HUD.arrowFallback"] ?: 0
        val replace = decisions.any { it.decision == "REPLACE" }
        val childExpanded = decisions.any {
            it.decision == "EXPAND" && it.hash !in hashesOf(posted.summaryKey)
        }
        if ((arrow > 0 || fallback > 0) && (childExpanded || replace)) {
            return passed(id,
                "group chat expanded; replace=$replace arrow=${arrow + fallback}",
                evidence(decisions, logs))
        }
        val veto = decisions.firstOrNull { it.decision == "VETO" }
        if (veto != null) {
            return failed(id, "HUD vetoed the group offer reason=${veto.reason}; ${arrowCapability(after)}",
                evidence(decisions, logs))
        }
        val allow = decisions.firstOrNull { it.decision == "ALLOW" }
        if (allow != null) {
            return failed(id,
                "group offer allowed but no child expanded reason=${allow.reason}; ${arrowCapability(after)}",
                evidence(decisions, logs))
        }
        return failed(id, "no group HUD decision observed; ${groupCapability(after)}",
            evidence(decisions, logs))
    }

    private fun judgeStaleFresh(
        id: SelfTestId,
        posted: PostedNotification,
        d: Delta,
        after: DiagSnapshot,
        logs: LogSlice,
    ): SelfTestResult {
        val allHashes = hashes(posted.keys)
        val decisions = d.newDecisions.filter { it.hash in allHashes }
        val replace = decisions.any { it.decision == "REPLACE" }
        val replaceApplied = (d.applied["HUD.replaceEntry"] ?: 0) > 0
        val arrow = (d.applied["HUD.arrowExpand"] ?: 0) + (d.applied["HUD.arrowFallback"] ?: 0)
        // The fresh child is primary; a summary expansion is not evidence of the fresh chat.
        val fresh = hashes(posted.primaryKeys)
        val summaryHashes = hashesOf(posted.summaryKey)
        val freshExpanded = decisions.any { it.decision == "EXPAND" && it.hash in fresh }
        val staleExpanded = decisions.any {
            it.decision == "EXPAND" && it.hash !in fresh && it.hash !in summaryHashes
        }
        if ((replace && replaceApplied && arrow > 0) || freshExpanded) {
            return passed(id,
                "fresh child shown; replace=${replace && replaceApplied} arrow=$arrow",
                evidence(decisions, logs))
        }
        if (staleExpanded) {
            return failed(id, "stale sibling was expanded instead of the fresh child; ${arrowCapability(after)}",
                evidence(decisions, logs))
        }
        val skip = decisions.firstOrNull { it.decision == "VETO" || it.decision == "SKIP" }
        if (skip != null) {
            return failed(id, "fresh chat not promoted reason=${skip.reason}; ${arrowCapability(after)}",
                evidence(decisions, logs))
        }
        return failed(id, "no replace/expand decision for the stale+fresh pair; ${arrowCapability(after)}",
            evidence(decisions, logs))
    }

    private fun judgeShadeSingle(
        id: SelfTestId,
        posted: PostedNotification,
        d: Delta,
        after: DiagSnapshot,
        logs: LogSlice,
    ): SelfTestResult {
        val hashes = hashes(posted.keys)
        val decisions = d.newDecisions.filter { it.hash in hashes }
        val expanded = (d.applied["SHADE.isSystemExpanded"] ?: 0) > 0
        val decision = decisions.firstOrNull {
            it.decision == "EXPAND" && it.reason.startsWith("shade")
        }
        if (expanded && (decision != null || logHas(logs, posted.keys, "expand single"))) {
            return passed(id, "shade isSystemExpanded applied; decision=${decision?.reason ?: "log"}",
                evidence(decisions, logs))
        }
        val skip = decisions.firstOrNull { it.decision == "SKIP" || it.decision == "DEFER" }
        if (skip != null) {
            return failed(id, "shade write skipped reason=${skip.reason}", evidence(decisions, logs))
        }
        if (expanded) {
            return passed(id, "shade isSystemExpanded applied", evidence(decisions, logs))
        }
        val skipReason = d.skipped["SHADE.isSystemExpanded"]?.keys?.firstOrNull()
        return failed(id,
            "no shade expansion applied" + if (skipReason != null) " reason=$skipReason" else "",
            evidence(decisions, logs))
    }

    private fun judgeShadeGroup(
        id: SelfTestId,
        posted: PostedNotification,
        d: Delta,
        after: DiagSnapshot,
        logs: LogSlice,
    ): SelfTestResult {
        val hashes = hashes(posted.keys)
        val decisions = d.newDecisions.filter { it.hash in hashes }
        val groupApplied = (d.applied["GROUP.groupExpanded"] ?: 0) > 0
        val shadeApplied = (d.applied["SHADE.isSystemExpanded"] ?: 0) > 0
        val open = decisions.firstOrNull {
            it.decision == "EXPAND_GROUP" || it.reason == "shade-rewrite"
        }
        if ((groupApplied || shadeApplied) && (open != null || logHas(logs, posted.keys, "open group"))) {
            return passed(id, "group opened via ${if (groupApplied) "setGroupExpanded" else "shade"}",
                evidence(decisions, logs))
        }
        val skip = decisions.firstOrNull { it.decision == "SKIP" || it.decision == "DEFER" }
        if (skip != null) {
            return failed(id, "group write skipped reason=${skip.reason}; ${groupCapability(after)}",
                evidence(decisions, logs))
        }
        if (groupApplied || shadeApplied) {
            return passed(id, "group state write applied", evidence(decisions, logs))
        }
        return failed(id, "no group expansion applied; ${groupCapability(after)}",
            evidence(decisions, logs))
    }

    private fun judgeLockscreen(
        id: SelfTestId,
        posted: PostedNotification,
        d: Delta,
        after: DiagSnapshot,
        logs: LogSlice,
    ): SelfTestResult {
        val hashes = hashes(posted.keys)
        val decisions = d.newDecisions.filter { it.hash in hashes }
        val applied = (d.applied["LS.allowOnKeyguard"] ?: 0) > 0
        val rewrite = decisions.firstOrNull { it.decision == "READ_REWRITTEN" }
        if (applied && (rewrite != null || logHas(logs, posted.keys, "ls gate flip"))) {
            return passed(id, "isExpanded(false) rewritten on the keyguard", evidence(decisions, logs))
        }
        val skip = decisions.firstOrNull { it.decision == "SKIP" }
        if (skip != null) {
            return failed(id, "lock-screen gate skipped reason=${skip.reason}", evidence(decisions, logs))
        }
        return failed(id, "no lock-screen rewrite observed", evidence(decisions, logs))
    }

    /**
     * The first piece this scenario needs that the runtime genuinely does not declare.
     *
     * This is deliberately a pure read of the dump's `caps` rows: the same capability table the
     * adapter resolved. It turns "the ROM has no setGroupExpanded" into SKIP, not a red FAIL.
     */
    private fun missingCapability(id: SelfTestId, after: DiagSnapshot): String? {
        // A row absent from the dump means "this dump predates the capability", not "the ROM
        // lacks it"; only an explicit status=0 is a genuine miss (older replay fixtures).
        fun absent(name: String): Boolean = after.cap(name)?.present == false
        fun requireAll(vararg names: String): String? =
            names.firstOrNull { absent(it) }
        fun requireAny(vararg names: String): Boolean =
            names.any { after.cap(it)?.present == true } ||
                names.all { after.cap(it) == null }

        // No row can be registered or snapshotted without a key/SBN in some shape.
        requireAll("entryKey", "entrySbn")?.let { return it }
        return when (id) {
            SelfTestId.HUD_SINGLE, SelfTestId.HUD_MESSAGING, SelfTestId.HUD_ONGOING,
            SelfTestId.HUD_CUSTOM_VIEW, SelfTestId.HUD_WHEN_ZERO, SelfTestId.HUD_UPDATE,
            SelfTestId.HUD_STALE_FRESH, SelfTestId.HUD_GROUP_SUMMARY_FIRST,
            SelfTestId.HUD_GROUP_CHILD_FIRST -> {
                if (!requireAny("showNotification", "onEntryAdded")) return "showNotification/onEntryAdded"
                // This scenario verifies the arrow write. A height-only UI is a legitimate
                // engine path, but not what this scenario measures; name the missing piece.
                requireAll("arrowField", "arrowOnClick")?.let { return it }
                if (!requireAny("presenterOnExpandClicked", "notifyHeightChanged")) {
                    return "presenterOnExpandClicked/notifyHeightChanged"
                }
                if (id == SelfTestId.HUD_GROUP_SUMMARY_FIRST ||
                    id == SelfTestId.HUD_GROUP_CHILD_FIRST
                ) {
                    requireAll("isSummaryWithChildren", "isGroupExpanded")?.let { return it }
                    if (absent("setGroupExpanded") && absent("expansionWrite")) return "setGroupExpanded"
                }
                null
            }
            SelfTestId.HUD_CANCEL ->
                if (absent("removeNotification")) "removeNotification" else null
            SelfTestId.SHADE_SINGLE -> requireAll("expansionWrite")
            SelfTestId.SHADE_GROUP -> {
                requireAll("isSummaryWithChildren")?.let { return it }
                if (absent("setGroupExpanded") && absent("expansionWrite")) {
                    return "setGroupExpanded/expansionWrite"
                }
                null
            }
            SelfTestId.LOCKSCREEN_ROW -> requireAll("expansionRead", "isPinned")
        }
    }

    private fun featureOffReason(id: SelfTestId, f: FeatureFacts): String? = when {
        id.wire.startsWith("hud-") && !f.headsupEnabled -> "headsup disabled"
        id == SelfTestId.SHADE_SINGLE && !f.shadeEnabled -> "shade disabled"
        id == SelfTestId.SHADE_GROUP && !f.shadeEnabled -> "shade disabled"
        id == SelfTestId.SHADE_GROUP && !f.groupParentsEnabled -> "group parents disabled"
        id == SelfTestId.LOCKSCREEN_ROW && !f.lockscreenEnabled -> "lockscreen disabled"
        else -> null
    }

    private fun key(surface: String, property: String): String = "$surface.$property"

    private fun hashes(keys: List<String>): Set<String> =
        keys.map { DiagKey.hashOf(it) }.toSet()

    private fun hashesOf(key: String?): Set<String> =
        if (key == null) emptySet() else setOf(DiagKey.hashOf(key))

    private fun evidence(decisions: List<DecisionRow>, logs: LogSlice): List<String> =
        decisions.take(3).map { "${it.decision}/${it.reason}@${it.pkg}#${it.hash}" } +
            logs.lines.take(2).map { it.tag + ": " + it.text.take(120) }

    private fun logHas(logs: LogSlice, keys: List<String>, needle: String): Boolean =
        logs.lines.any { line -> keys.any { line.text.contains(it) } && line.text.contains(needle) }

    private fun logHasHudExpand(logs: LogSlice, keys: List<String>): Boolean =
        logs.lines.any { line ->
            keys.any { line.text.contains(it) } &&
                (line.text.contains("hud expand pinned") || line.text.contains("hud arrow"))
        }

    fun arrowCapability(snapshot: DiagSnapshot): String = capText(snapshot, "arrowField")

    private fun groupCapability(snapshot: DiagSnapshot): String =
        capText(snapshot, "isSummaryWithChildren") + " " + capText(snapshot, "setGroupExpanded")

    private fun capText(snapshot: DiagSnapshot, name: String): String {
        val row: CapsRow? = snapshot.cap(name)
        return if (row == null) "$name=ABSENT" else
            "$name=${if (row.present) "OK" else "MISSING"} tried=[${row.tried.joinToString(",")}]"
    }
}
