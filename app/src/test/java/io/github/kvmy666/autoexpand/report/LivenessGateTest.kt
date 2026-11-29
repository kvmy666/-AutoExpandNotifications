package io.github.kvmy666.autoexpand.report

import io.github.kvmy666.autoexpand.hook.notif.diag.BuildFields
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LivenessGateTest {

    @Test
    fun aReadyDumpFromTheSignaledProcessIsLive() {
        val snapshot = TestFixtures.snapshot()
        val result = LivenessGate.evaluate(
            snapshot = snapshot,
            dumpError = null,
            signal = HookSignal(snapshot.build.pid, snapshot.build.startedAtMs),
        )
        assertTrue(result.live)
        assertEquals(LivenessState.LIVE, result.state)
    }

    @Test
    fun noAnswerIsNeverLive() {
        val result = LivenessGate.evaluate(null, "empty-result", signal = HookSignal(1, 1))
        assertFalse(result.live)
        assertEquals(LivenessState.NO_ANSWER, result.state)
        assertTrue(result.detail.contains("empty-result"))
    }

    @Test
    fun anUnreadyEngineIsStillALiveAnswerBecauseItCarriesTheError() {
        val snapshot = TestFixtures.snapshot(engineReady = false)
        val result = LivenessGate.evaluate(snapshot, null, signal = null)
        assertEquals(LivenessState.LIVE, result.state)
        assertTrue(result.live)
        assertTrue(result.detail.contains("engineReady=false"))
    }

    @Test
    fun aMissingProcessIdentityIsNotLive() {
        val snapshot = TestFixtures.snapshot().copy(
            build = BuildFields(
                appVersion = "4.0.0", appCode = 40000, androidRelease = "16", sdk = 36,
                display = "X", systemUiVersion = "16.99.12", pid = 0, startedAtMs = 0L,
            ),
        )
        assertEquals(LivenessState.NO_PROCESS,
            LivenessGate.evaluate(snapshot, null, signal = null).state)
    }

    @Test
    fun aDumpFromThePreviousSystemUiProcessIsRejected() {
        val snapshot = TestFixtures.snapshot()
        val result = LivenessGate.evaluate(
            snapshot,
            dumpError = null,
            signal = HookSignal(pid = snapshot.build.pid + 1, startedAtMs = 1L),
        )
        assertEquals(LivenessState.PROCESS_CHANGED, result.state)
        assertFalse(result.live)
    }

    @Test
    fun dumpUnavailableCannotBecomeAnAutomaticSend() {
        // The manual report keeps this diagnosis; the automatic path returns WAITING_LIVE instead.
        val result = LivenessGate.evaluate(null, "timeout-8000ms", HookSignal(1, 1))
        assertEquals(LivenessState.NO_ANSWER, result.state)
        assertFalse(result.live)
    }
}
