package io.github.kvmy666.autoexpand.report

import io.github.kvmy666.autoexpand.hook.notif.diag.DIAG_SCHEMA
import io.github.kvmy666.autoexpand.hook.notif.diag.DiagDump
import io.github.kvmy666.autoexpand.hook.notif.diag.DiagKey
import io.github.kvmy666.autoexpand.hook.notif.diag.DiagLogRow
import io.github.kvmy666.autoexpand.hook.notif.diag.DiagSnapshot
import io.github.kvmy666.autoexpand.hook.notif.diag.HookStatRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagTest {

    @Test
    fun dumpRoundTripsThroughParser() {
        val snapshot = TestFixtures.snapshot(
            counters = listOf(TestFixtures.counter("HUD", "arrowExpand", applied = 2,
                skipped = 1, reasons = mapOf("arrow-unavailable" to 1))),
            decisions = listOf(TestFixtures.decision(1, "EXPAND", "hud-pinned-0ms",
                TestFixtures.HUD_KEY)),
            hooks = listOf(
                HookStatRow("NotifHooks.setPinnedStatus", "bound", 1, 0, 0, 0, null),
                HookStatRow("NotifHooks.setHeadsUp", "after", 0, 2, 10, 20,
                    "java.lang.IllegalStateException"),
            ),
            logs = listOf(
                DiagLogRow(10_000L, 'I', "notif engine installed family=oplus"),
                DiagLogRow(10_001L, 'E', "hook NotifHooks.setHeadsUp after failed"),
            ),
        )
        val text = DiagDump.build(snapshot)
        assertTrue(text.contains("schema=$DIAG_SCHEMA"))
        assertTrue(text.contains("section caps"))
        assertTrue(text.contains("section hooks"))
        assertTrue(text.contains("section counters"))
        assertTrue(text.contains("section decisions"))
        assertTrue(text.contains("section log"))
        assertTrue(text.endsWith("end\n"))

        val parsed = DiagParser.parse(text)
        assertNull(parsed.error)
        val out = parsed.snapshot!!
        assertEquals("oplus", out.runtime.family)
        assertEquals(2, out.counter("HUD", "arrowExpand")?.applied)
        assertEquals(1, out.counter("HUD", "arrowExpand")?.reasons?.get("arrow-unavailable"))
        assertEquals(1, out.decisions.size)
        assertEquals(DiagKey.hashOf(TestFixtures.HUD_KEY), out.decisions[0].hash)
        assertEquals(2, out.hookFailures().single().failures)
        assertEquals(1, out.cap("arrowField")?.present.let { if (it == true) 1 else 0 })
        assertEquals(2, out.logs.size)
        assertEquals('I', out.logs[0].level)
        assertTrue(out.logs[1].text.contains("setHeadsUp"))
    }

    @Test
    fun dumpNeverContainsRawKey() {
        val text = DiagDump.build(TestFixtures.snapshot(
            decisions = listOf(TestFixtures.decision(1, "EXPAND", "hud-pinned-0ms",
                TestFixtures.HUD_KEY)),
        ))
        assertFalse(text.contains(TestFixtures.HUD_KEY))
        assertTrue(text.contains("pkg=io.github.kvmy666.autoexpand"))
        assertTrue(text.contains("hash=" + DiagKey.hashOf(TestFixtures.HUD_KEY)))
    }

    @Test
    fun emptyOrForeignDumpIsRejected() {
        assertEquals("empty", DiagParser.parse("").error)
        assertEquals("missing-schema", DiagParser.parse("section build\nend\n").error)
        assertTrue(DiagParser.parse("schema=ae-diag/3\nend\n").error
            ?.startsWith("schema-mismatch") == true)
    }

    @Test
    fun theOldSchemaStillParsesWithAnEmptyLogSection() {
        val old = """
            schema=ae-diag/1
            generated=1
            truncated=0
            section runtime
            family=oplus
            engineReady=1
            runtimeReady=1
            end
        """.trimIndent()
        val parsed = DiagParser.parse(old)
        assertNull(parsed.error)
        assertTrue(parsed.snapshot!!.runtime.engineReady)
        assertTrue(parsed.snapshot!!.logs.isEmpty())
    }

    @Test
    fun truncationKeepsTheEnvelopeAndFlagsItself() {
        val decisions = (1L..200L).map {
            TestFixtures.decision(it, "EXPAND", "hud-pinned-0ms", TestFixtures.HUD_KEY)
        }
        val text = DiagDump.build(TestFixtures.snapshot(decisions = decisions), maxChars = 2_500)
        assertTrue(text.length <= 2_500)
        assertTrue(text.contains("truncated=1"))
        assertTrue(text.endsWith("end\n"))
        val parsed = DiagParser.parse(text)
        assertNotNull(parsed.snapshot)
        assertTrue(parsed.snapshot!!.truncated)
    }

    @Test
    fun keyHashIsStableAndKeyShaped() {
        val key = "0|org.telegram.messenger|1|null|10384"
        assertEquals("org.telegram.messenger", DiagKey.pkgOf(key))
        assertEquals(8, DiagKey.hashOf(key).length)
        assertEquals(DiagKey.hashOf(key), DiagKey.hashOf(key))
        assertEquals("org.telegram.messenger#" + DiagKey.hashOf(key), DiagKey.redact(key))
        assertEquals("unknown", DiagKey.pkgOf("garbage"))
    }

    @Test
    fun baselineOnlyFiresOnTheMeasuredDevice() {
        val measured = TestFixtures.snapshot(
            caps = TestFixtures.caps(arrow = false),
        )
        val diffs = OwnerBaseline.compare(measured)
        assertTrue(diffs.any { it.piece == "arrowField" && it.actual == "MISSING" })

        val otherFamily = TestFixtures.snapshot(
            caps = TestFixtures.caps(arrow = false), family = "aosp", display = "X",
        )
        assertTrue(OwnerBaseline.compare(otherFamily).single().piece == "device")
        assertFalse(OwnerBaseline.applicable(otherFamily))
    }

    @Test
    fun missingRequiredIsReported() {
        val snapshot: DiagSnapshot = TestFixtures.snapshot(
            caps = TestFixtures.caps(requiredPresent = false),
        )
        assertEquals(3, snapshot.missingRequired().size)
    }
}
