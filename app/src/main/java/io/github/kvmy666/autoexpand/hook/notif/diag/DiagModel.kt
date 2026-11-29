package io.github.kvmy666.autoexpand.hook.notif.diag

/**
 * The frozen dump shape.
 *
 * A dump is line-oriented so a new field can be added without breaking an old reader. Sections are
 * identified by a `section <name>` line and end at the next section or `end`. Values are single
 * tokens (whitespace replaced with `_`), which keeps the parser trivial and the size bounded.
 *
 * Documented in `docs/notifications/DIAG-SCHEMA.md`.
 */
/** One bounded [DiagLogRing] line: boot-relative time, level, and the already-sanitized text. */
data class DiagLogRow(
    val atMs: Long,
    val level: Char,
    val text: String,
)

data class CapsRow(
    val name: String,
    val required: Boolean,
    val present: Boolean,
    val resolved: String?,
    val tried: List<String>,
    val fallback: String?,
)

data class HookStatRow(
    val name: String,
    val phase: String,
    val bound: Int,
    val failures: Int,
    val firstAt: Long,
    val lastAt: Long,
    val exception: String?,
)

data class BuildFields(
    val appVersion: String,
    val appCode: Int,
    val androidRelease: String,
    val sdk: Int,
    val display: String,
    val systemUiVersion: String,
    val pid: Int,
    val startedAtMs: Long,
)

data class RuntimeFields(
    val family: String,
    val familyVia: String,
    val engineReady: Boolean,
    val runtimeReady: Boolean,
    val engineInstalled: Boolean,
    val logEnabled: Boolean,
    val rootEntry: String,
)

data class DiagSnapshot(
    val build: BuildFields,
    val runtime: RuntimeFields,
    val caps: List<CapsRow>,
    val hooks: List<HookStatRow>,
    val counters: List<CounterRow>,
    val decisions: List<DecisionRow>,
    val generatedAtMs: Long,
    val truncated: Boolean = false,
    /** `ae-diag/2`: bounded module log ring. Empty for an `ae-diag/1` dump. */
    val logs: List<DiagLogRow> = emptyList(),
) {
    fun cap(name: String): CapsRow? = caps.firstOrNull { it.name == name }

    fun counter(surface: String, property: String): CounterRow? =
        counters.firstOrNull { it.surface == surface && it.property == property }

    fun missingRequired(): List<CapsRow> = caps.filter { it.required && !it.present }

    fun hookFailures(): List<HookStatRow> = hooks.filter { it.failures > 0 }
}

/**
 * Serializes [DiagSnapshot] with a hard character cap. When the cap is exceeded the decision ring
 * is shortened first (the most compressible section), then the module-log ring, then hooks and
 * counters; `truncated=1` records that trimming happened. The reader can never see a half-line.
 */
object DiagDump {

    fun build(snapshot: DiagSnapshot, maxChars: Int = DIAG_MAX_CHARS): String {
        // Decisions are the most compressible section, then the module log, then hooks/counters.
        val decisionLimits = linkedSetOf(snapshot.decisions.size, 30, 10, 0)
        val logLimits = linkedSetOf(snapshot.logs.size, 60, 20, 0)
        for (decisionLimit in decisionLimits) {
            for (logLimit in logLimits) {
                val text = render(
                    snapshot.copy(
                        decisions = snapshot.decisions.takeLast(decisionLimit),
                        logs = snapshot.logs.takeLast(logLimit),
                    ),
                    truncated = decisionLimit < snapshot.decisions.size ||
                        logLimit < snapshot.logs.size,
                )
                if (text.length <= maxChars) return text
            }
        }
        val text = render(snapshot.copy(decisions = emptyList(), logs = emptyList(),
            hooks = emptyList(), counters = emptyList()), truncated = true)
        if (text.length <= maxChars) return text
        val cut = text.take((maxChars - 8).coerceAtLeast(0))
        val lastNewline = cut.lastIndexOf('\n')
        val wholeLines = if (lastNewline >= 0) cut.substring(0, lastNewline + 1) else cut
        return if (wholeLines.length + 4 <= maxChars) wholeLines + "end\n" else "end\n"
    }

    private fun render(snapshot: DiagSnapshot, truncated: Boolean): String {
        val sb = StringBuilder(8 * 1024)
        line(sb, "schema", DIAG_SCHEMA)
        line(sb, "generated", snapshot.generatedAtMs.toString())
        line(sb, "truncated", if (truncated || snapshot.truncated) "1" else "0")

        section(sb, "build")
        line(sb, "app", snapshot.build.appVersion)
        line(sb, "appCode", snapshot.build.appCode.toString())
        line(sb, "android", snapshot.build.androidRelease)
        line(sb, "sdk", snapshot.build.sdk.toString())
        line(sb, "display", snapshot.build.display)
        line(sb, "systemui", snapshot.build.systemUiVersion)
        line(sb, "pid", snapshot.build.pid.toString())
        line(sb, "startedAt", snapshot.build.startedAtMs.toString())

        section(sb, "runtime")
        line(sb, "family", snapshot.runtime.family)
        line(sb, "familyVia", snapshot.runtime.familyVia)
        line(sb, "engineReady", bit(snapshot.runtime.engineReady))
        line(sb, "runtimeReady", bit(snapshot.runtime.runtimeReady))
        line(sb, "engineInstalled", bit(snapshot.runtime.engineInstalled))
        line(sb, "logEnabled", bit(snapshot.runtime.logEnabled))
        line(sb, "rootEntry", snapshot.runtime.rootEntry)

        section(sb, "caps")
        for (c in snapshot.caps) {
            sb.append("cap name=").append(token(c.name))
                .append(" required=").append(bit(c.required))
                .append(" status=").append(if (c.present) "OK" else "MISSING")
                .append(" resolved=").append(token(c.resolved ?: ""))
                .append(" tried=").append(token(c.tried.joinToString(",")))
                .append(" fallback=").append(token(c.fallback ?: ""))
                .append('\n')
        }

        section(sb, "hooks")
        for (h in snapshot.hooks) {
            sb.append("hook name=").append(token(h.name))
                .append(" phase=").append(token(h.phase))
                .append(" bound=").append(h.bound)
                .append(" failures=").append(h.failures)
                .append(" first=").append(h.firstAt)
                .append(" last=").append(h.lastAt)
                .append(" exception=").append(token(h.exception ?: ""))
                .append('\n')
        }

        section(sb, "counters")
        for (c in snapshot.counters) {
            sb.append("counter surface=").append(token(c.surface))
                .append(" property=").append(token(c.property))
                .append(" applied=").append(c.applied)
                .append(" skipped=").append(c.skipped)
                .append(" failed=").append(c.failed)
                .append(" reasons=")
                .append(token(c.reasons.entries.joinToString(",") { "${it.key}=${it.value}" }))
                .append('\n')
        }

        section(sb, "decisions")
        for (d in snapshot.decisions) {
            sb.append("decision seq=").append(d.seq)
                .append(" at=").append(d.atMs)
                .append(" label=").append(token(d.label))
                .append(" decision=").append(token(d.decision))
                .append(" reason=").append(token(d.reason))
                .append(" pkg=").append(token(d.pkg))
                .append(" hash=").append(d.hash)
                .append('\n')
        }

        section(sb, "log")
        for (l in snapshot.logs) {
            sb.append("log at=").append(l.atMs)
                .append(" level=").append(l.level)
                .append(" msg=").append(token(l.text))
                .append('\n')
        }

        sb.append("end\n")
        return sb.toString()
    }

    private fun section(sb: StringBuilder, name: String) {
        sb.append("section ").append(name).append('\n')
    }

    private fun line(sb: StringBuilder, key: String, value: String) {
        sb.append(key).append('=').append(token(value)).append('\n')
    }

    private fun bit(value: Boolean): String = if (value) "1" else "0"

    /** Values are single tokens: no whitespace, no newline, bounded length. */
    fun token(value: String): String =
        value.replace(Regex("\\s+"), "_").replace('\n', '_').take(300)
}
