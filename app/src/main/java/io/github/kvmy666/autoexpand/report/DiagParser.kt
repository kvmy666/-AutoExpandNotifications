package io.github.kvmy666.autoexpand.report

import io.github.kvmy666.autoexpand.hook.notif.diag.BuildFields
import io.github.kvmy666.autoexpand.hook.notif.diag.CapsRow
import io.github.kvmy666.autoexpand.hook.notif.diag.CounterRow
import io.github.kvmy666.autoexpand.hook.notif.diag.DecisionRow
import io.github.kvmy666.autoexpand.hook.notif.diag.DIAG_SCHEMA
import io.github.kvmy666.autoexpand.hook.notif.diag.DIAG_SCHEMA_V1
import io.github.kvmy666.autoexpand.hook.notif.diag.DiagLogRow
import io.github.kvmy666.autoexpand.hook.notif.diag.DiagSnapshot
import io.github.kvmy666.autoexpand.hook.notif.diag.HookStatRow
import io.github.kvmy666.autoexpand.hook.notif.diag.RuntimeFields

/**
 * Reads the frozen dump written by `DiagDump`.
 *
 * The reader is deliberately additive: an unknown line is ignored, an unknown section is skipped,
 * and a missing optional field falls back to a default. A dump from a newer module therefore still
 * yields a usable diagnosis instead of "unparseable".
 */
data class DiagParseResult(val snapshot: DiagSnapshot?, val error: String?)

object DiagParser {

    fun parse(text: String): DiagParseResult {
        if (text.isBlank()) return DiagParseResult(null, "empty")
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val schema = lines.firstOrNull { it.startsWith("schema=") }?.substringAfter("schema=")
            ?: return DiagParseResult(null, "missing-schema")
        if (schema != DIAG_SCHEMA && schema != DIAG_SCHEMA_V1) {
            return DiagParseResult(null, "schema-mismatch:$schema")
        }

        var section = ""
        val build = LinkedHashMap<String, String>()
        val runtime = LinkedHashMap<String, String>()
        val caps = ArrayList<CapsRow>()
        val hooks = ArrayList<HookStatRow>()
        val counters = ArrayList<CounterRow>()
        val decisions = ArrayList<DecisionRow>()
        val logs = ArrayList<DiagLogRow>()
        var generated = 0L
        var truncated = false
        var ended = false

        for (line in lines) {
            if (line == "end") {
                ended = true
                break
            }
            if (line.startsWith("section ")) {
                section = line.substringAfter("section ").trim()
                continue
            }
            when (section) {
                "" -> when {
                    line.startsWith("generated=") -> generated = long(line)
                    line.startsWith("truncated=") -> truncated = line.substringAfter('=') == "1"
                }
                "build" -> putKeyValue(build, line)
                "runtime" -> putKeyValue(runtime, line)
                "caps" -> parseCaps(line)?.let { caps += it }
                "hooks" -> parseHook(line)?.let { hooks += it }
                "counters" -> parseCounter(line)?.let { counters += it }
                "decisions" -> parseDecision(line)?.let { decisions += it }
                "log" -> parseLog(line)?.let { logs += it }
            }
        }
        if (!ended) return DiagParseResult(null, "truncated-without-end")

        val snapshot = DiagSnapshot(
            build = BuildFields(
                appVersion = build["app"].orEmpty(),
                appCode = build["appCode"]?.toIntOrNull() ?: 0,
                androidRelease = build["android"].orEmpty(),
                sdk = build["sdk"]?.toIntOrNull() ?: 0,
                display = build["display"].orEmpty(),
                systemUiVersion = build["systemui"].orEmpty(),
                pid = build["pid"]?.toIntOrNull() ?: 0,
                startedAtMs = build["startedAt"]?.toLongOrNull() ?: 0L,
            ),
            runtime = RuntimeFields(
                family = runtime["family"].orEmpty(),
                familyVia = runtime["familyVia"].orEmpty(),
                engineReady = runtime["engineReady"] == "1",
                runtimeReady = runtime["runtimeReady"] == "1",
                engineInstalled = runtime["engineInstalled"] == "1",
                logEnabled = runtime["logEnabled"] == "1",
                rootEntry = runtime["rootEntry"].orEmpty(),
            ),
            caps = caps,
            hooks = hooks,
            counters = counters,
            decisions = decisions.sortedBy { it.seq },
            generatedAtMs = generated,
            truncated = truncated,
            logs = logs,
        )
        return DiagParseResult(snapshot, null)
    }

    private fun parseCaps(line: String): CapsRow? {
        if (!line.startsWith("cap ")) return null
        val map = tokens(line.substringAfter("cap "))
        val name = map["name"] ?: return null
        return CapsRow(
            name = name,
            required = map["required"] == "1",
            present = map["status"] == "OK",
            resolved = map["resolved"]?.takeIf { it.isNotEmpty() },
            tried = map["tried"]?.split(',')?.filter { it.isNotEmpty() }.orEmpty(),
            fallback = map["fallback"]?.takeIf { it.isNotEmpty() },
        )
    }

    private fun parseHook(line: String): HookStatRow? {
        if (!line.startsWith("hook ")) return null
        val map = tokens(line.substringAfter("hook "))
        val name = map["name"] ?: return null
        return HookStatRow(
            name = name,
            phase = map["phase"].orEmpty(),
            bound = map["bound"]?.toIntOrNull() ?: 0,
            failures = map["failures"]?.toIntOrNull() ?: 0,
            firstAt = map["first"]?.toLongOrNull() ?: 0L,
            lastAt = map["last"]?.toLongOrNull() ?: 0L,
            exception = map["exception"]?.takeIf { it.isNotEmpty() },
        )
    }

    private fun parseCounter(line: String): CounterRow? {
        if (!line.startsWith("counter ")) return null
        val map = tokens(line.substringAfter("counter "))
        val surface = map["surface"] ?: return null
        val property = map["property"] ?: return null
        val reasons = LinkedHashMap<String, Int>()
        map["reasons"]?.split(',')?.forEach { part ->
            val at = part.lastIndexOf('=')
            if (at <= 0) return@forEach
            val count = part.substring(at + 1).toIntOrNull() ?: return@forEach
            reasons[part.substring(0, at)] = count
        }
        return CounterRow(
            surface = surface,
            property = property,
            applied = map["applied"]?.toIntOrNull() ?: 0,
            skipped = map["skipped"]?.toIntOrNull() ?: 0,
            failed = map["failed"]?.toIntOrNull() ?: 0,
            reasons = reasons,
        )
    }

    private fun parseDecision(line: String): DecisionRow? {
        if (!line.startsWith("decision ")) return null
        val map = tokens(line.substringAfter("decision "))
        return DecisionRow(
            seq = map["seq"]?.toLongOrNull() ?: return null,
            atMs = map["at"]?.toLongOrNull() ?: 0L,
            label = map["label"].orEmpty(),
            decision = map["decision"].orEmpty(),
            reason = map["reason"].orEmpty(),
            pkg = map["pkg"].orEmpty(),
            hash = map["hash"].orEmpty(),
        )
    }

    private fun parseLog(line: String): DiagLogRow? {
        if (!line.startsWith("log ")) return null
        val map = tokens(line.substringAfter("log "))
        return DiagLogRow(
            atMs = map["at"]?.toLongOrNull() ?: 0L,
            level = map["level"]?.firstOrNull() ?: '?',
            text = map["msg"].orEmpty(),
        )
    }

    private fun putKeyValue(map: MutableMap<String, String>, line: String) {
        val at = line.indexOf('=')
        if (at <= 0) return
        map[line.substring(0, at)] = line.substring(at + 1)
    }

    private fun tokens(text: String): Map<String, String> {
        val map = HashMap<String, String>()
        for (part in text.split(' ')) {
            val at = part.indexOf('=')
            if (at <= 0) continue
            map[part.substring(0, at)] = part.substring(at + 1)
        }
        return map
    }

    private fun long(line: String): Long = line.substringAfter('=').toLongOrNull() ?: 0L
}
