package io.github.kvmy666.autoexpand.report

import io.github.kvmy666.autoexpand.hook.notif.diag.DiagLog
import io.github.kvmy666.autoexpand.hook.notif.diag.DiagLogRing
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagLogRingTest {

    @After
    fun tearDown() {
        DiagLog.resetForTest()
    }

    @Test
    fun rollingPartKeepsOnlyTheNewestLines() {
        val ring = DiagLogRing(capacity = 200, pinned = 0)
        for (i in 1..250) ring.add('I', "line$i")
        val lines = ring.snapshot()
        assertEquals(200, lines.size)
        assertEquals("line51", lines.first().text)
        assertEquals("line250", lines.last().text)
    }

    @Test
    fun installPhaseLinesSurviveAFullRollingWindow() {
        val ring = DiagLogRing()
        for (i in 0 until DiagLogRing.PINNED) ring.add('I', "install$i")
        for (i in 1..300) ring.add('I', "shade open session events=100 scans=1")
        val lines = ring.snapshot()
        assertEquals(200, lines.size)
        assertEquals(
            "the first install line is the one the report exists for",
            "install0", lines.first().text,
        )
        assertEquals(
            "all pinned install lines stay in order",
            (0 until DiagLogRing.PINNED).map { "install$it" },
            lines.take(DiagLogRing.PINNED).map { it.text },
        )
        assertEquals(
            "the rolling part is the newest 150 lines",
            150, lines.count { it.text.startsWith("shade open session") },
        )
    }

    @Test
    fun aSingleLineIsCappedAtTheDumpTokenLimit() {
        val ring = DiagLogRing(capacity = 2, pinned = 0)
        ring.add('E', "x".repeat(1_000))
        ring.add('I', "short")
        assertEquals(300, ring.snapshot().first().text.length)
        assertEquals("short", ring.snapshot().last().text)
    }

    @Test
    fun notifLogGoesThroughTheProcessRing() {
        io.github.kvmy666.autoexpand.hook.notif.NotifLog.i("caps family=oplus")
        val lines = DiagLog.snapshot()
        assertEquals(1, lines.size)
        assertEquals('I', lines.single().level)
        assertTrue(lines.single().text.contains("caps family=oplus"))
    }
}
