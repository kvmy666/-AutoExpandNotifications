package io.github.kvmy666.autoexpand.report

import io.github.kvmy666.autoexpand.hook.notif.diag.DiagLogRow
import io.github.kvmy666.autoexpand.selftest.LogLine
import io.github.kvmy666.autoexpand.selftest.SelfTestId
import io.github.kvmy666.autoexpand.selftest.SelfTestResult
import io.github.kvmy666.autoexpand.report.SelfTestStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

class ReportZipTest {

    private fun input(
        dump: String = "schema=ae-diag/1\nend\n",
        dumpError: String? = null,
        tests: List<SelfTestResult> = listOf(
            SelfTestResult(SelfTestId.HUD_SINGLE, "HUD single", SelfTestStatus.PASS, "arrow applied"),
        ),
        diagnosis: List<Diagnosis> = emptyList(),
        logcat: List<LogLine> = listOf(LogLine(1_000L, "AENotif", "caps family=oplus")),
        ring: List<DiagLogRow> = emptyList(),
        verdict: ReportVerdict? = null,
    ) = ReportInput(
        device = DeviceFacts("OnePlus", "CPH2747", "16", 36,
            "CPH2747_16.0.9.400(EX01)", "4.0.0", 40000, "16.99.12"),
        family = "oplus",
        diagnosis = diagnosis,
        tests = tests,
        dump = dump,
        dumpError = dumpError,
        moduleLog = logcat.filter { it.tag == "AENotif" },
        logcat = logcat,
        generatedAt = 1_000L,
        ring = ring,
        verdict = verdict,
    )

    private fun entries(data: ByteArray): LinkedHashMap<String, String> {
        val out = LinkedHashMap<String, String>()
        ZipInputStream(ByteArrayInputStream(data)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                out[entry.name] = zip.readBytes().toString(Charsets.UTF_8)
                entry = zip.nextEntry
            }
        }
        return out
    }

    @Test
    fun manifestIsTheFirstEntryAndNamesEverySection() {
        val data = ReportZip.bytes(input())
        val names = entries(data).keys.toList()
        assertEquals("manifest.txt", names.first())
        val manifest = entries(data)["manifest.txt"]!!
        assertTrue(manifest.contains("schema=ae-report/1"))
        assertTrue(manifest.contains("completeness:"))
        assertTrue(manifest.contains("section=manifest.txt status=OK"))
        assertTrue(manifest.contains("section=dump status=OK"))
        assertTrue(manifest.contains("section=logcat status=OK"))
        assertTrue(manifest.contains("redaction="))
    }

    @Test
    fun failedSectionsCarryAReason() {
        val data = ReportZip.bytes(input(
            dump = "", dumpError = "timeout-8000ms",
            logcat = emptyList(),
        ))
        val manifest = entries(data)["manifest.txt"]!!
        assertTrue(manifest.contains("section=dump status=FAILED reason=timeout-8000ms"))
        assertTrue(manifest.contains("section=module-log status=FAILED"))
        assertTrue(manifest.contains("section=logcat status=FAILED"))
    }

    @Test
    fun everySectionIsRedacted() {
        val key = "0|com.whatsapp|1|private-tag|10385"
        val data = ReportZip.bytes(input(
            dump = "decision key=$key\n",
            logcat = listOf(LogLine(1_000L, "AENotif", "key=$key phone +966 55 123 4567")),
        ))
        val all = entries(data).values.joinToString("\n")
        assertFalse(all.contains(key))
        assertFalse(all.contains("+966 55 123"))
        assertFalse(all.contains("private-tag"))
        assertTrue(all.contains("com.whatsapp#"))
    }

    @Test
    fun diagnosisAndTestRowsArePresent() {
        val diagnosis = listOf(
            Diagnosis(Severity.HIGH, "selftest:hud-single", "HUD single failed",
                "arrowField missing", "cap arrowField=MISSING"),
        )
        val data = ReportZip.bytes(input(diagnosis = diagnosis))
        val files = entries(data)
        assertTrue(files.containsKey("selftest.txt"))
        assertTrue(files.containsKey("diagnosis.txt"))
        val all = files.values.joinToString("\n")
        assertTrue(all.contains("hud-single PASS"))
        assertTrue(all.contains("1. [HIGH] HUD_single_failed"))
        assertTrue(all.contains("code=selftest:hud-single"))
    }

    @Test
    fun theRingIsTheRequiredModuleLogAndRootLogcatIsOptional() {
        val data = ReportZip.bytes(input(
            logcat = emptyList(),
            ring = listOf(DiagLogRow(5L, 'I', "notif engine installed family=oplus")),
        ))
        val files = entries(data)
        val manifest = files["manifest.txt"]!!
        assertTrue(manifest.contains("section=module-log status=OK"))
        assertTrue(manifest.contains("section=logcat status=OPTIONAL"))
        assertTrue(files["module-log.txt"]!!.contains("engine installed"))
    }

    @Test
    fun verdictFactsAreInTheManifest() {
        val verdict = ReportVerdict(
            live = true, family = "oplus", capsOk = 38, capsTotal = 40,
            capsMissingRequired = 0, hooksBound = 24, hooksFailed = 1,
            applied = 3, skipped = 2, failed = 0, pid = 1234, startedAtMs = 99L,
        )
        val manifest = entries(ReportZip.bytes(input(verdict = verdict)))["manifest.txt"]!!
        assertTrue(manifest.contains("verdict=live=1 family=oplus"))
        assertTrue(manifest.contains("caps=ok=38/40"))
        assertTrue(manifest.contains("hooks=bound=24 failed=1"))
        assertTrue(manifest.contains("counters=applied=3 skipped=2 failed=0"))
        assertTrue(manifest.contains("pid=1234 startedAt=99"))
    }

    @Test
    fun ringTextIsRedactedLikeEveryOtherSection() {
        val key = "0|com.whatsapp|1|private-tag|10385"
        val data = ReportZip.bytes(input(
            logcat = emptyList(),
            ring = listOf(DiagLogRow(5L, 'I', "hud pinned key=$key")),
        ))
        val ringText = entries(data)["module-log.txt"]!!
        assertFalse(ringText.contains(key))
        assertFalse(ringText.contains("private-tag"))
        assertTrue(ringText.contains("com.whatsapp#"))
    }

    @Test
    fun completenessHasNoDuplicateSectionNames() {
        val sections = ReportZip.completeness(input())
        assertEquals(sections.size, sections.map { it.name }.distinct().size)
    }
}
