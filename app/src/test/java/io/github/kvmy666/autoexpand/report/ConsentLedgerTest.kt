package io.github.kvmy666.autoexpand.report

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConsentLedgerTest {

    @Test
    fun consentTransitionsAndCountdown() {
        assertEquals(ConsentState.YES, ConsentGate.answer(ConsentState.UNANSWERED, true))
        assertEquals(ConsentState.NO, ConsentGate.answer(ConsentState.UNANSWERED, false))
        assertEquals(ConsentState.YES, ConsentGate.answer(ConsentState.NO, true))
        assertTrue(ConsentGate.shouldShow(ConsentState.UNANSWERED))
        assertFalse(ConsentGate.shouldShow(ConsentState.YES))
        assertTrue(ConsentGate.enabled(ConsentState.YES))
        assertFalse(ConsentGate.enabled(ConsentState.NO))
        // Manual send is consent for one report and is never blocked by "No".
        assertTrue(ConsentGate.manualAllowed(ConsentState.NO))
        assertTrue(ConsentGate.manualAllowed(ConsentState.UNANSWERED))
    }

    @Test
    fun dialogButtonsAreLockedForFiveSeconds() {
        assertEquals(5, ConsentGate.remaining(0))
        assertEquals(1, ConsentGate.remaining(4))
        assertEquals(0, ConsentGate.remaining(5))
        assertEquals(0, ConsentGate.remaining(99))
        assertFalse(ConsentGate.buttonsEnabled(0))
        assertTrue(ConsentGate.buttonsEnabled(5))
    }

    @Test
    fun dedupCountsRepeatsInsteadOfQueueingAgain() {
        val fp = ReportLedger.fingerprint("selftest:hud-single", "4.0.0", "CPH2747")
        var state = ReportLedgerState()
        state = ReportLedger.sight(state, fp)
        assertEquals(1, state.pending.size)
        state = ReportLedger.sight(state, fp)
        assertEquals(1, state.pending.size)
        assertEquals(2, state.pending[0].count)

        state = ReportLedger.noteSent(state, listOf(fp))
        assertTrue(state.sent.contains(fp))
        assertTrue(state.pending.isEmpty())
        assertEquals(1, state.sendsToday)

        state = ReportLedger.sight(state, fp)
        assertEquals(1, state.counts[fp])
        assertTrue(state.pending.isEmpty())
    }

    @Test
    fun dailyCapIsThreeAndResetsOnANewDay() {
        var state = ReportLedgerState(day = ReportLedger.dayOf(10_000L))
        repeat(3) { state = ReportLedger.noteSent(state, listOf("fp$it")) }
        assertFalse(ReportLedger.canSendAuto(state))
        state = ReportLedger.rollDay(state, ReportLedger.dayOf(10_000L + ReportLedger.DAY_MS))
        assertTrue(ReportLedger.canSendAuto(state))
        assertEquals(0, state.sendsToday)
    }

    @Test
    fun queueIsBoundedAndOverflowIsCounted() {
        var state = ReportLedgerState()
        repeat(ReportLedger.MAX_QUEUE + 7) { state = ReportLedger.sight(state, "fp$it") }
        assertEquals(ReportLedger.MAX_QUEUE, state.pending.size)
        assertEquals(7, state.overflow)
    }

    @Test
    fun fingerprintIsStableAndDeviceSpecific() {
        val a = ReportLedger.fingerprint("selftest:hud-single", "4.0.0", "CPH2747")
        val b = ReportLedger.fingerprint("selftest:hud-single", "4.0.0", "CPH2747")
        val c = ReportLedger.fingerprint("selftest:hud-single", "4.0.0", "SM-S948B")
        assertEquals(a, b)
        assertFalse(a == c)
    }
}
