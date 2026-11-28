package io.github.kvmy666.autoexpand.report

import io.github.kvmy666.autoexpand.selftest.ModuleLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModuleLogTest {

    @Test
    fun parsesEpochThreadtimeLinesAndIgnoresNoise() {
        val text = """
            --------- beginning of main
            1795830000.123  25458 25458 D AENotif : notif pinned(true) EXPAND reason=hud-pinned-0ms key=0|org.telegram.messenger|1|null|10384
            1795830000.456  25458 25458 D AENotifProbe: T:setHeadsUp(true) key=0|org.telegram.messenger|1|null|10384
            random noise
        """.trimIndent()
        val lines = ModuleLog.parse(text)
        assertEquals(2, lines.size)
        assertEquals(1_795_830_000_123L, lines[0].epochMs)
        assertEquals("AENotif", lines[0].tag)
        assertTrue(lines[0].text.contains("hud-pinned-0ms"))
    }

    @Test
    fun sliceIsBoundedAndWindowed() {
        val text = (1..100).joinToString("\n") {
            "17958300${it.toString().padStart(2, '0')}.000  1 1 D AENotif : line$it"
        }
        val lines = ModuleLog.parse(text)
        assertEquals(100, lines.size)
        val slice = ModuleLog.slice(lines, lines[10].epochMs, lines[20].epochMs, maxLines = 5)
        assertEquals(5, slice.lines.size)
        assertEquals("line17", slice.lines.first().text)
    }

    @Test
    fun unavailableCarriesAReason() {
        val slice = ModuleLog.unavailable("no-root")
        assertTrue(!slice.available)
        assertEquals("no-root", slice.reason)
    }
}
