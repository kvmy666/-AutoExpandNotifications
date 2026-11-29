package io.github.kvmy666.autoexpand.report

import io.github.kvmy666.autoexpand.hook.notif.diag.DiagLogRow
import io.github.kvmy666.autoexpand.hook.notif.diag.DiagSnapshot
import io.github.kvmy666.autoexpand.selftest.LogLine
import io.github.kvmy666.autoexpand.selftest.SelfTestResult
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class ReportSection(val name: String, val status: String, val reason: String = "")

data class ReportInput(
    val device: DeviceFacts,
    val family: String,
    val diagnosis: List<Diagnosis>,
    val tests: List<SelfTestResult>,
    val dump: String,
    val dumpError: String?,
    val moduleLog: List<LogLine>,
    val logcat: List<LogLine>,
    val generatedAt: Long,
    val note: String = "",
    val selftestError: String? = null,
    val logcatError: String? = null,
    /** Bounded SystemUI log ring from the same live dump; this is the required module log. */
    val ring: List<DiagLogRow> = emptyList(),
    /** Short derived facts for an automatic OK/issue report. */
    val verdict: ReportVerdict? = null,
)

/** The five facts an owner needs to tell "works" from "errors" without reading the full dump. */
data class ReportVerdict(
    val live: Boolean,
    val family: String,
    val capsOk: Int,
    val capsTotal: Int,
    val capsMissingRequired: Int,
    val hooksBound: Int,
    val hooksFailed: Int,
    val applied: Int,
    val skipped: Int,
    val failed: Int,
    val pid: Int,
    val startedAtMs: Long,
) {
    companion object {
        fun from(snapshot: DiagSnapshot, live: Boolean): ReportVerdict = ReportVerdict(
            live = live,
            family = snapshot.runtime.family,
            capsOk = snapshot.caps.count { it.present },
            capsTotal = snapshot.caps.size,
            capsMissingRequired = snapshot.missingRequired().size,
            hooksBound = snapshot.hooks.filter { it.phase == "bound" }.sumOf { it.bound },
            hooksFailed = snapshot.hooks.sumOf { it.failures },
            applied = snapshot.counters.sumOf { it.applied },
            skipped = snapshot.counters.sumOf { it.skipped },
            failed = snapshot.counters.sumOf { it.failed },
            pid = snapshot.build.pid,
            startedAtMs = snapshot.build.startedAtMs,
        )
    }
}

data class ReportFile(val file: File, val bytes: Long, val manifest: String)

/**
 * Manifest-first ZIP, one section per evidence source.
 *
 * Every section is redacted with [Redact] and declares its own completeness. An empty section is
 * never silent: it says `EMPTY reason=...` or `FAILED reason=...`. The manifest lists the
 * completeness records so a reader can trust what is present before opening the rest.
 */
object ReportZip {

    const val SCHEMA = "ae-report/1"
    private const val MANIFEST = "manifest.txt"

    fun bytes(input: ReportInput): ByteArray = bytes(input, completeness(input))

    private fun bytes(input: ReportInput, sections: List<ReportSection>): ByteArray {
        val entries = LinkedHashMap<String, String>()
        entries[MANIFEST] = manifest(input, sections)
        entries["device.txt"] = deviceText(input)
        entries["dump.txt"] = dumpText(input)
        entries["selftest.txt"] = selfTestText(input)
        entries["diagnosis.txt"] = diagnosisText(input)
        entries["module-log.txt"] = if (input.ring.isNotEmpty()) {
            ringText(input.ring)
        } else {
            logText(input.moduleLog, "module-log")
        }
        entries["logcat.txt"] = logText(input.logcat, "logcat")

        val out = ByteArrayOutputStream(64 * 1024)
        ZipOutputStream(out).use { zip ->
            for ((name, text) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    fun write(context: android.content.Context, input: ReportInput): ReportFile {
        val sections = completeness(input)
        val data = bytes(input, sections)
        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        val file = File(dir, "ae-report-${input.generatedAt}.zip")
        file.writeBytes(data)
        return ReportFile(file, data.size.toLong(), manifest(input, sections))
    }

    fun completeness(input: ReportInput): List<ReportSection> = listOf(
        ReportSection(MANIFEST, "OK"),
        ReportSection("device", "OK"),
        section("dump", input.dump.isNotBlank(),
            input.dumpError ?: "dump empty"),
        section("selftest", input.tests.isNotEmpty(),
            input.selftestError ?: "no test results"),
        ReportSection("diagnosis", "OK",
            if (input.diagnosis.isEmpty()) "no problem detected" else "no reason"),
        section("module-log", input.ring.isNotEmpty() || input.moduleLog.isNotEmpty(),
            input.logcatError ?: "no module log lines"),
        when {
            input.logcat.isNotEmpty() -> ReportSection("logcat", "OK")
            // The ring is the required log; root logcat is an optional extra.
            input.ring.isNotEmpty() -> ReportSection(
                "logcat",
                "OPTIONAL",
                input.logcatError ?: "root logcat not available",
            )
            else -> section("logcat", false, input.logcatError ?: "no module-tag lines")
        },
    )

    fun manifest(input: ReportInput, sections: List<ReportSection>): String {
        val pass = input.tests.count { it.status == io.github.kvmy666.autoexpand.report.SelfTestStatus.PASS }
        val fail = input.tests.count { it.status == io.github.kvmy666.autoexpand.report.SelfTestStatus.FAIL }
        val skip = input.tests.count { it.status == io.github.kvmy666.autoexpand.report.SelfTestStatus.SKIPPED }
        val triggers = input.diagnosis.filter { it.severity != Severity.INFO }
        return buildString {
            appendLine("schema=$SCHEMA")
            appendLine("generated=${input.generatedAt}")
            appendLine("app=${input.device.appVersion} (${input.device.appCode})")
            appendLine("device=${input.device.manufacturer} ${input.device.model}")
            appendLine("android=${input.device.androidRelease} sdk=${input.device.sdk}")
            appendLine("display=${token(input.device.display)}")
            appendLine("systemui=${token(input.device.systemUiVersion)}")
            appendLine("family=${token(input.family)}")
            input.verdict?.let { verdict ->
                appendLine(
                    "verdict=live=${if (verdict.live) 1 else 0} family=${token(verdict.family)} " +
                        "caps=ok=${verdict.capsOk}/${verdict.capsTotal} " +
                        "missingRequired=${verdict.capsMissingRequired} " +
                        "hooks=bound=${verdict.hooksBound} failed=${verdict.hooksFailed} " +
                        "counters=applied=${verdict.applied} skipped=${verdict.skipped} " +
                        "failed=${verdict.failed} pid=${verdict.pid} " +
                        "startedAt=${verdict.startedAtMs}",
                )
            }
            appendLine("triggers=${triggers.size}")
            appendLine("diagnosis=${token(Diagnoser.summary(input.diagnosis))}")
            appendLine("selftest=PASS=$pass FAIL=$fail SKIPPED=$skip")
            if (input.note.isNotBlank()) appendLine("note=${token(Redact.apply(input.note))}")
            appendLine("completeness:")
            for (section in sections) {
                append("  section=").append(section.name)
                    .append(" status=").append(section.status)
                if (section.reason.isNotBlank()) {
                    append(" reason=").append(token(section.reason))
                }
                appendLine()
            }
            appendLine("redaction=keys->package#hash; email/phone/serial/ssid/account/text removed")
        }
    }

    private fun deviceText(input: ReportInput): String = Redact.apply(buildString {
        appendLine("manufacturer=${input.device.manufacturer}")
        appendLine("model=${input.device.model}")
        appendLine("android=${input.device.androidRelease}")
        appendLine("sdk=${input.device.sdk}")
        appendLine("display=${input.device.display}")
        appendLine("systemui=${input.device.systemUiVersion}")
        appendLine("app=${input.device.appVersion} (${input.device.appCode})")
        appendLine("family=${input.family}")
    })

    private fun dumpText(input: ReportInput): String =
        Redact.apply(input.dump).ifBlank { "unavailable reason=${input.dumpError ?: "empty"}\n" }

    private fun selfTestText(input: ReportInput): String = buildString {
        if (input.tests.isEmpty()) {
            appendLine("unavailable reason=${input.selftestError ?: "no test results"}")
            return@buildString
        }
        for (test in input.tests) {
            append(test.id.wire).append(' ').append(test.status.name)
                .append(" reason=").append(token(Redact.apply(test.reason)))
                .appendLine()
            for (line in test.evidence.take(3)) {
                appendLine("  evidence=" + token(Redact.apply(line)))
            }
        }
    }

    private fun diagnosisText(input: ReportInput): String = buildString {
        if (input.diagnosis.isEmpty()) {
            appendLine("no problem detected")
            return@buildString
        }
        for ((index, item) in input.diagnosis.withIndex()) {
            append(index + 1).append(". [").append(item.severity).append("] ")
                .appendLine(token(Redact.apply(item.title)))
            appendLine("   code=${token(item.code)}")
            appendLine("   cause=${token(Redact.apply(item.cause))}")
            appendLine("   evidence=${token(Redact.apply(item.evidence))}")
        }
    }

    private fun logText(lines: List<LogLine>, label: String): String {
        if (lines.isEmpty()) return "unavailable reason=$label-empty\n"
        return Redact.bounded(buildString {
            for (line in lines) {
                append(line.epochMs).append(' ').append(line.tag).append(": ")
                    .appendLine(Redact.apply(line.text))
            }
        })
    }

    private fun ringText(rows: List<DiagLogRow>): String = Redact.bounded(buildString {
        for (row in rows) {
            append(row.atMs).append(' ').append(row.level).append(": ")
                .appendLine(Redact.apply(row.text))
        }
    })

    private fun section(name: String, ok: Boolean, reason: String): ReportSection =
        if (ok) ReportSection(name, "OK") else ReportSection(name, "FAILED", reason)

    private fun token(value: String): String =
        io.github.kvmy666.autoexpand.hook.notif.diag.DiagDump.token(Redact.apply(value))
}
