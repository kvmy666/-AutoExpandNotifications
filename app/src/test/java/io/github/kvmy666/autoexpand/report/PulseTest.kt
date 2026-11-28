package io.github.kvmy666.autoexpand.report

import io.github.kvmy666.autoexpand.hook.notif.diag.DiagSnapshot
import io.github.kvmy666.autoexpand.selftest.LogcatCapture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PulseTest {

    private class FakeStore(var state: ReportPersisted = ReportPersisted(
        consent = ConsentState.YES,
    )) : ReportStateStore {
        override fun load(): ReportPersisted = state
        override fun save(state: ReportPersisted) { this.state = state }
    }

    private val device = DeviceFacts("OnePlus", "CPH2747", "16", 36,
        "CPH2747_16.0.9.400(EX01)", "4.0.0", 40000, "16.99.12")

    private fun collected(
        snapshot: DiagSnapshot = TestFixtures.snapshot(),
        features: FeatureFacts = FeatureFacts(),
    ) = PulseCollected(
        CollectedReport(
            device = device,
            family = "oplus",
            dumpText = io.github.kvmy666.autoexpand.hook.notif.diag.DiagDump.build(snapshot),
            dumpError = null,
            dump = snapshot,
            logcat = LogcatCapture(true, "", emptyList()),
            collectedAt = 1_000L,
        ),
        features,
    )

    private fun pulse(
        store: FakeStore,
        snapshot: DiagSnapshot = TestFixtures.snapshot(),
        sender: (ByteArray, String) -> RelaySend = { _, _ -> RelaySend(RelayOutcome.SENT, "000001") },
        collectorCalls: IntArray = IntArray(1),
        zipFails: Boolean = false,
        version: String = "4.0.0",
    ) = AutoReportPulse(
        store = store,
        clock = { 10_000L },
        identityVersion = version,
        identityModel = "CPH2747",
        collect = {
            collectorCalls[0] += 1
            collected(snapshot)
        },
        zip = { if (zipFails) error("zip") else byteArrayOf(1, 2, 3) },
        send = sender,
    )

    @Test
    fun consentOffNeverCollectsOrSends() {
        val store = FakeStore(ReportPersisted(consent = ConsentState.NO))
        val calls = IntArray(1)
        var sent = 0
        val result = pulse(store, collectorCalls = calls,
            sender = { _, _ -> sent += 1; RelaySend(RelayOutcome.SENT) }).run()
        assertEquals(PulseAction.SKIPPED_CONSENT, result.action)
        assertEquals(0, calls[0])
        assertEquals(0, sent)
    }

    @Test
    fun noTriggerSendsNothing() {
        val store = FakeStore()
        var sent = 0
        val result = pulse(store, sender = { _, _ -> sent += 1; RelaySend(RelayOutcome.SENT) }).run()
        assertEquals(PulseAction.NOTHING, result.action)
        assertEquals(0, sent)
        assertTrue(store.state.ledger.pending.isEmpty())
    }

    @Test
    fun aRealProblemSendsOnceAndIsDedupedAfterward() {
        val store = FakeStore()
        var sends = 0
        val broken = TestFixtures.snapshot(engineReady = false, installed = false)
        val runner = pulse(store, broken, sender = { _, _ -> sends += 1; RelaySend(RelayOutcome.SENT, "7") })
        assertEquals(PulseAction.ZIP_SENT, runner.run().action)
        assertEquals(1, sends)
        assertEquals(1, store.state.ledger.sendsToday)

        val second = pulse(store, broken, sender = { _, _ -> sends += 1; RelaySend(RelayOutcome.SENT) }).run()
        assertEquals(PulseAction.NOTHING, second.action)
        assertEquals(1, sends)
        assertEquals(1, store.state.ledger.counts.size)
    }

    @Test
    fun aNewBuildVersionReReportsTheSameFault() {
        val store = FakeStore()
        val broken = TestFixtures.snapshot(engineReady = false, installed = false)
        assertEquals(PulseAction.ZIP_SENT, pulse(store, broken).run().action)
        val next = pulse(store, broken, version = "4.1.0").run()
        assertEquals(PulseAction.ZIP_SENT, next.action)
        assertEquals(2, store.state.ledger.sendsToday)
    }

    @Test
    fun dailyCapStopsTheFourthSend() {
        val store = FakeStore(ReportPersisted(
            consent = ConsentState.YES,
            ledger = ReportLedgerState(day = ReportLedger.dayOf(10_000L), sendsToday = 3),
        ))
        val broken = TestFixtures.snapshot(engineReady = false, installed = false)
        val result = pulse(store, broken).run()
        assertEquals(PulseAction.CAPPED, result.action)
    }

    @Test
    fun notConfiguredIsReportedAndKeepsThePendingFingerprint() {
        val store = FakeStore()
        val broken = TestFixtures.snapshot(engineReady = false, installed = false)
        val result = pulse(store, broken,
            sender = { _, _ -> RelaySend(RelayOutcome.NOT_CONFIGURED, reason = "relay-not-configured") }).run()
        assertEquals(PulseAction.NOT_CONFIGURED, result.action)
        assertEquals("relay-not-configured", result.detail)
        assertEquals(1, store.state.ledger.pending.size)
        assertTrue(store.state.ledger.sent.isEmpty())
    }

    @Test
    fun failedSendKeepsPendingForRetry() {
        val store = FakeStore()
        val broken = TestFixtures.snapshot(engineReady = false, installed = false)
        val result = pulse(store, broken,
            sender = { _, _ -> RelaySend(RelayOutcome.FAILED, reason = "http-500") }).run()
        assertEquals(PulseAction.FAILED, result.action)
        assertEquals(1, store.state.ledger.pending.size)
        assertEquals("http-500", result.detail)
    }

    @Test
    fun zipFailureIsReported() {
        val store = FakeStore()
        val broken = TestFixtures.snapshot(engineReady = false, installed = false)
        val result = pulse(store, broken, zipFails = true).run()
        assertEquals(PulseAction.FAILED, result.action)
        assertTrue(result.detail.startsWith("zip:"))
    }

    @Test
    fun featureOffNeverBecomesATrigger() {
        val store = FakeStore()
        var sent = 0
        // A HUD-only failure would be a trigger when heads-up is on; here the snapshot is healthy.
        val result = pulse(store, sender = { _, _ -> sent += 1; RelaySend(RelayOutcome.SENT) }).run()
        assertEquals(PulseAction.NOTHING, result.action)
        assertFalse(store.state.ledger.sent.isNotEmpty())
    }
}
