package io.github.kvmy666.autoexpand.report

import io.github.kvmy666.autoexpand.hook.notif.diag.DiagKey
import io.github.kvmy666.autoexpand.hook.notif.diag.DiagSnapshot
import io.github.kvmy666.autoexpand.selftest.SelfTestId
import io.github.kvmy666.autoexpand.selftest.SelfTestResult

enum class Severity { HIGH, MEDIUM, INFO }

data class Diagnosis(
    val severity: Severity,
    val code: String,
    val title: String,
    val cause: String,
    val evidence: String,
)

data class DiagnoseInput(
    val snapshot: DiagSnapshot?,
    val dumpError: String? = null,
    val tests: List<SelfTestResult> = emptyList(),
    val features: FeatureFacts = FeatureFacts(),
    val includeBaseline: Boolean = true,
)

/**
 * Turns a dump plus self-test results into a short ranked list of "what is broken and why".
 *
 * Guards copied from field-logging.md:
 *  - a feature the user turned off never becomes a trigger;
 *  - a fallback the adapter declares is healthy, not a failure;
 *  - retries are not failures (bound counts alone never trigger);
 *  - old crashes are history (the dump is the current process; there is no crash counter here).
 */
object Diagnoser {

    private const val ORDER_DUMP = 0
    private const val ORDER_ENGINE = 1
    private const val ORDER_CAP = 2
    private const val ORDER_HOOK = 3
    private const val ORDER_TEST = 4
    private const val ORDER_WRITE = 5
    private const val ORDER_RUNTIME = 6
    private const val ORDER_BASELINE = 7
    private const val ORDER_INFO = 8

    fun diagnose(input: DiagnoseInput): List<Diagnosis> {
        val out = ArrayList<Ranked>()
        val snapshot = input.snapshot
        if (snapshot == null) {
            out += Ranked(ORDER_DUMP, Diagnosis(
                Severity.HIGH, "dump-unavailable", "SystemUI did not answer the diagnostic request",
                "reason=${input.dumpError ?: "empty"}", "dump=<none>",
            ))
            return ranked(out, input)
        }

        val runtime = snapshot.runtime
        if (!runtime.engineInstalled || !runtime.engineReady) {
            out += Ranked(ORDER_ENGINE, Diagnosis(
                Severity.HIGH, "engine-not-installed", "The notification engine is not ready",
                "engineInstalled=${runtime.engineInstalled} engineReady=${runtime.engineReady}",
                "runtime family=${runtime.family} rootEntry=${runtime.rootEntry}",
            ))
        }
        if (!runtime.runtimeReady) {
            out += Ranked(ORDER_RUNTIME, Diagnosis(
                Severity.MEDIUM, "runtime-not-ready", "SystemUI runtime context was never captured",
                "runtimeReady=0", "runtime family=${runtime.family}",
            ))
        }

        for (cap in snapshot.missingRequired()) {
            out += Ranked(ORDER_CAP, Diagnosis(
                Severity.HIGH, "cap-missing:${cap.name}", "Required capability ${cap.name} is missing",
                "tried=${cap.tried.joinToString("|")}",
                "cap ${cap.name}=MISSING required=1",
            ))
        }

        for (hook in snapshot.hookFailures()) {
            out += Ranked(ORDER_HOOK, Diagnosis(
                Severity.HIGH, "hook-failed:${hook.name}:${hook.phase}:${hook.exception ?: "?"}",
                "Hook ${hook.name} ${hook.phase} failed",
                "count=${hook.failures} first=${hook.firstAt} last=${hook.lastAt} " +
                    "exception=${hook.exception ?: "?"}",
                "hook ${hook.name} bound=${hook.bound}",
            ))
        }

        for (test in input.tests) {
            if (test.status != SelfTestStatus.FAIL) continue
            val suppressed = suppressedFeature(test.id, input.features)
            if (suppressed != null) {
                out += Ranked(ORDER_INFO, Diagnosis(
                    Severity.INFO, "test-feature-off:${test.id.wire}",
                    "${test.title} failed but its feature is off",
                    "reason=${test.reason}", "feature=$suppressed",
                ))
                continue
            }
            out += Ranked(ORDER_TEST, Diagnosis(
                Severity.HIGH, "selftest:${test.id.wire}", "${test.title} failed",
                test.reason, test.evidence.take(3).joinToString("; ").ifBlank { "no evidence line" },
            ))
        }

        for (counter in snapshot.counters) {
            if (counter.failed <= 0) continue
            val reasons = counter.reasons.entries
                .filter { it.key != "unspecified" }
                .joinToString(",") { "${it.key}=${it.value}" }
            out += Ranked(ORDER_WRITE, Diagnosis(
                Severity.MEDIUM, "write-failed:${counter.surface}.${counter.property}",
                "Writes to ${counter.surface}.${counter.property} threw",
                "failed=${counter.failed} reasons=$reasons",
                "counter applied=${counter.applied} skipped=${counter.skipped}",
            ))
        }

        addExpectedFallbacks(snapshot, out)
        addBenignFallbackInfo(snapshot, out)
        if (input.includeBaseline) addBaseline(snapshot, out)

        return ranked(out, input)
    }

    fun summary(items: List<Diagnosis>): String {
        if (items.isEmpty()) return "No known problem: engine ready and every runnable test passed."
        val highs = items.count { it.severity == Severity.HIGH }
        val med = items.count { it.severity == Severity.MEDIUM }
        val titles = items.take(3).joinToString("; ") { it.title }
        return buildString {
            append(highs).append(" high, ").append(med).append(" medium: ").append(titles)
            if (items.size > 3) append(" (+").append(items.size - 3).append(" more)")
        }
    }

    fun fingerprint(items: List<Diagnosis>): String {
        if (items.isEmpty()) return "ok"
        val codes = items.filter { it.severity != Severity.INFO }
            .map { it.code }.sorted().joinToString("|")
        return DiagKey.hashOf(codes) + "-" + items.first().severity.name.lowercase()
    }

    private fun addExpectedFallbacks(snapshot: DiagSnapshot, out: MutableList<Ranked>) {
        fun present(name: String) = snapshot.cap(name)?.present == true
        if (!present("showNotification") && present("onEntryAdded")) {
            out += Ranked(ORDER_INFO, Diagnosis(
                Severity.INFO, "fallback:hud-entry", "HUD entry uses the onEntryAdded fallback",
                "showNotification missing; onEntryAdded resolved", "expected fallback, not a failure",
            ))
        }
        if (!present("setPinnedStatus") && present("setHeadsUp")) {
            out += Ranked(ORDER_INFO, Diagnosis(
                Severity.INFO, "fallback:pinned", "Pinned status uses the setHeadsUp fallback",
                "setPinnedStatus missing; setHeadsUp resolved", "expected fallback, not a failure",
            ))
        }
        if (!present("addNotification") && present("addChildNotification")) {
            out += Ranked(ORDER_INFO, Diagnosis(
                Severity.INFO, "fallback:child-hook", "Group child hook uses addChildNotification",
                "addNotification missing; addChildNotification resolved",
                "expected fallback, not a failure",
            ))
        }
        if (!present("setUserExpanded2") && present("setUserExpanded1")) {
            out += Ranked(ORDER_INFO, Diagnosis(
                Severity.INFO, "fallback:user-expanded", "User expansion uses the one-argument setter",
                "setUserExpanded(boolean,boolean) missing", "expected fallback, not a failure",
            ))
        }
        for (cap in snapshot.caps) {
            if (cap.present && cap.fallback != null) {
                out += Ranked(ORDER_INFO, Diagnosis(
                    Severity.INFO, "fallback:${cap.name}", "${cap.name} resolved through a fallback",
                    "resolved=${cap.resolved ?: "?"}", "fallback=${cap.fallback}",
                ))
            }
        }
    }

    private fun addBenignFallbackInfo(snapshot: DiagSnapshot, out: MutableList<Ranked>) {
        val rootEntry = snapshot.runtime.rootEntry
        if (rootEntry == "UNAVAILABLE" || rootEntry == "MISSING") {
            out += Ranked(ORDER_RUNTIME, Diagnosis(
                Severity.MEDIUM, "root-entry:$rootEntry", "GroupEntry.ROOT_ENTRY is not usable",
                "state=$rootEntry", "group re-parent classification degrades to pkgHasLiveSummary",
            ))
        }
        // Bound counts are evidence of coverage, never a failure by themselves: retries are not
        // failures. This row exists so a reader sees coverage without a false trigger.
        val bound = snapshot.hooks.filter { it.phase == "bound" && it.bound > 0 }.size
        if (bound > 0) {
            out += Ranked(ORDER_INFO, Diagnosis(
                Severity.INFO, "hooks-bound", "${bound} hook target(s) bound",
                "hook failures=${snapshot.hookFailures().size}", "retries are not counted as failures",
            ))
        }
    }

    private fun addBaseline(snapshot: DiagSnapshot, out: MutableList<Ranked>) {
        if (!OwnerBaseline.applicable(snapshot)) {
            out += Ranked(ORDER_BASELINE, Diagnosis(
                Severity.INFO, "baseline:not-applicable",
                "Baseline not applicable to this device/ROM",
                "expected ${OwnerBaseline.NAME}",
                "family=${snapshot.runtime.family} sdk=${snapshot.build.sdk}",
            ))
            return
        }
        val diffs = OwnerBaseline.compare(snapshot)
        if (diffs.isEmpty()) {
            out += Ranked(ORDER_BASELINE, Diagnosis(
                Severity.INFO, "baseline:match", "Capability table matches the measured baseline",
                "device=${OwnerBaseline.NAME}", "display=${snapshot.build.display}",
            ))
            return
        }
        val measured = OwnerBaseline.onMeasuredDevice(snapshot)
        for (diff in diffs) {
            val already = out.any { it.d.code == "cap-missing:${diff.piece}" }
            if (already) continue
            // A declared fallback is expected, not a baseline failure (field-logging guard).
            if (expectedFallbackPresent(diff.piece, snapshot)) continue
            out += Ranked(if (measured) ORDER_BASELINE else ORDER_INFO, Diagnosis(
                if (measured) Severity.HIGH else Severity.INFO,
                "baseline:${diff.piece}",
                "Baseline mismatch: ${diff.piece}",
                "expected=${diff.expected} actual=${diff.actual}",
                "device=${snapshot.build.display}",
            ))
        }
    }

    private fun expectedFallbackPresent(name: String, snapshot: DiagSnapshot): Boolean = when (name) {
        "showNotification" -> snapshot.cap("onEntryAdded")?.present == true
        "setPinnedStatus" -> snapshot.cap("setHeadsUp")?.present == true
        "addNotification" -> snapshot.cap("addChildNotification")?.present == true
        "setUserExpanded2" -> snapshot.cap("setUserExpanded1")?.present == true
        else -> false
    }

    private fun suppressedFeature(id: SelfTestId, features: FeatureFacts): String? = when {
        id.wire.startsWith("hud") && !features.headsupEnabled -> "headsup"
        id == SelfTestId.SHADE_SINGLE && !features.shadeEnabled -> "shade"
        id == SelfTestId.SHADE_GROUP &&
            (!features.shadeEnabled || !features.groupParentsEnabled) -> "shade/groupParents"
        id == SelfTestId.LOCKSCREEN_ROW && !features.lockscreenEnabled -> "lockscreen"
        else -> null
    }

    private fun ranked(items: List<Ranked>, input: DiagnoseInput): List<Diagnosis> {
        // Feature-off suppression is applied once more at this boundary: a trigger from a disabled
        // feature must never reach a report even if a caller forgot the guard.
        return items.sortedWith(compareBy({ it.d.severity.ordinal }, { it.order }, { it.d.code }))
            .map { it.d }
            .filterNot { d ->
                d.severity == Severity.HIGH && featureOffCode(d.code, input.features)
            }
    }

    private fun featureOffCode(code: String, features: FeatureFacts): Boolean = when {
        code.startsWith("selftest:hud-") && !features.headsupEnabled -> true
        code == "selftest:shade-single" && !features.shadeEnabled -> true
        code == "selftest:shade-group" &&
            (!features.shadeEnabled || !features.groupParentsEnabled) -> true
        code == "selftest:lockscreen-row" && !features.lockscreenEnabled -> true
        else -> false
    }

    private data class Ranked(val order: Int, val d: Diagnosis) {
        val severity: Severity get() = d.severity
    }
}
