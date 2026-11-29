package io.github.kvmy666.autoexpand.report

import io.github.kvmy666.autoexpand.hook.notif.diag.DiagDump
import io.github.kvmy666.autoexpand.hook.notif.diag.DiagLogRow
import io.github.kvmy666.autoexpand.hook.notif.diag.DiagSnapshot
import io.github.kvmy666.autoexpand.hook.notif.diag.HookStatRow
import io.github.kvmy666.autoexpand.selftest.LogcatCapture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

    private fun identity(version: String = "4.0.0", systemUi: String = "16.99.12") =
        ReportIdentity(version, "CPH2747", systemUi)

    /** A live process with a real HIGH fault (hook failure), not an unready engine. */
    private fun brokenLive() = TestFixtures.snapshot(
        hooks = listOf(
            HookStatRow("Test.hook", "after", 1, 2, 1, 2, "java.lang.IllegalStateException"),
        ),
    )

    private fun collected(
        snapshot: DiagSnapshot? = TestFixtures.snapshot(),
        features: FeatureFacts = FeatureFacts(),
        dumpError: String? = null,
    ) = PulseCollected(
        CollectedReport(
            device = device,
            family = "oplus",
            dumpText = snapshot?.let { DiagDump.build(it) }.orEmpty(),
            dumpError = dumpError,
            dump = snapshot,
            logcat = LogcatCapture(true, "", emptyList()),
            collectedAt = 1_000L,
            ring = snapshot?.logs.orEmpty(),
        ),
        features,
    )

    private fun pulse(
        store: FakeStore,
        snapshot: DiagSnapshot? = TestFixtures.snapshot(),
        ident: ReportIdentity = identity(),
        sender: (ByteArray, String) -> RelaySend = { _, _ -> RelaySend(RelayOutcome.SENT, "000001") },
        collectorCalls: IntArray = IntArray(1),
        zipFails: Boolean = false,
        zipCapture: ((ReportInput) -> Unit)? = null,
    ) = AutoReportPulse(
        store = store,
        clock = { 10_000L },
        identity = ident,
        collect = {
            collectorCalls[0] += 1
            collected(snapshot)
        },
        zip = { input ->
            zipCapture?.invoke(input)
            if (zipFails) error("zip") else byteArrayOf(1, 2, 3)
        },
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
    fun anUnreadyEngineStillSendsTheIssueReport() {
        val store = FakeStore()
        var sent = 0
        val captions = ArrayList<String>()
        val result = pulse(
            store,
            snapshot = TestFixtures.snapshot(engineReady = false, installed = false),
            sender = { _, caption ->
                sent += 1
                captions += caption
                RelaySend(RelayOutcome.SENT)
            },
        ).run()
        assertEquals(PulseAction.ZIP_SENT, result.action)
        assertEquals(1, sent)
        assertTrue(captions.single().contains("[auto issue]"))
        assertEquals(listOf(identity().key), store.state.firstPulseIdentities)
    }

    @Test
    fun missingDumpIsWaitingNotASend() {
        val store = FakeStore()
        var sent = 0
        val runner = AutoReportPulse(
            store = store,
            clock = { 10_000L },
            identity = identity(),
            collect = { collected(snapshot = null, dumpError = "empty-result") },
            zip = { byteArrayOf(1) },
            send = { _, _ -> sent += 1; RelaySend(RelayOutcome.SENT) },
        )
        val result = runner.run()
        assertEquals(PulseAction.WAITING_LIVE, result.action)
        assertEquals(0, sent)
        assertTrue(store.state.firstPulseIdentities.isEmpty())
    }

    @Test
    fun staleSystemUiProcessIsNotLive() {
        val store = FakeStore(ReportPersisted(
            consent = ConsentState.YES,
            hookSignal = HookSignal(pid = 999, startedAtMs = 1L),
        ))
        var sent = 0
        val result = pulse(
            store,
            sender = { _, _ -> sent += 1; RelaySend(RelayOutcome.SENT) },
        ).run()
        assertEquals(PulseAction.WAITING_LIVE, result.action)
        assertEquals(0, sent)
    }

    @Test
    fun firstHealthyPulseSendsOkOnce() {
        val store = FakeStore()
        var sends = 0
        val captions = ArrayList<String>()
        val runner = pulse(store, sender = { _, caption ->
            sends += 1
            captions += caption
            RelaySend(RelayOutcome.SENT, "7")
        })
        val first = runner.run()
        assertEquals(PulseAction.ZIP_SENT, first.action)
        assertEquals(1, sends)
        assertTrue(captions.single().contains("[auto ok]"))
        assertEquals(listOf(identity().key), store.state.firstPulseIdentities)
        assertEquals(1, store.state.ledger.sendsToday)

        val second = pulse(store, sender = { _, caption ->
            sends += 1
            captions += caption
            RelaySend(RelayOutcome.SENT)
        }).run()
        assertEquals(PulseAction.NOTHING, second.action)
        assertEquals(1, sends)
    }

    @Test
    fun newSystemUiVersionIsANewOkIdentity() {
        val store = FakeStore()
        var sends = 0
        assertEquals(PulseAction.ZIP_SENT,
            pulse(store, sender = { _, _ -> sends += 1; RelaySend(RelayOutcome.SENT) }).run().action)
        val next = pulse(
            store,
            ident = identity(systemUi = "17.0.0"),
            sender = { _, _ -> sends += 1; RelaySend(RelayOutcome.SENT) },
        ).run()
        assertEquals(PulseAction.ZIP_SENT, next.action)
        assertEquals(2, sends)
        assertEquals(2, store.state.firstPulseIdentities.size)
    }

    @Test
    fun firstIssueSendsAndIsDedupedAfterward() {
        val store = FakeStore()
        var sends = 0
        val captions = ArrayList<String>()
        val broken = brokenLive()
        val runner = pulse(store, broken, sender = { _, caption ->
            sends += 1
            captions += caption
            RelaySend(RelayOutcome.SENT, "7")
        })
        assertEquals(PulseAction.ZIP_SENT, runner.run().action)
        assertEquals(1, sends)
        assertTrue(captions.single().contains("[auto issue]"))
        assertEquals(1, store.state.ledger.sendsToday)

        val second = pulse(store, broken, sender = { _, _ ->
            sends += 1
            RelaySend(RelayOutcome.SENT)
        }).run()
        assertEquals(PulseAction.NOTHING, second.action)
        assertEquals(1, sends)
        assertEquals(1, store.state.ledger.counts.size)
    }

    @Test
    fun aNewBuildVersionReReportsTheSameFault() {
        val store = FakeStore()
        val broken = brokenLive()
        assertEquals(PulseAction.ZIP_SENT, pulse(store, broken).run().action)
        val next = pulse(store, broken, ident = identity(version = "4.1.0")).run()
        assertEquals(PulseAction.ZIP_SENT, next.action)
        assertEquals(2, store.state.ledger.sendsToday)
    }

    @Test
    fun firstPulseBypassesDailyCapButLaterDoesNot() {
        val store = FakeStore(ReportPersisted(
            consent = ConsentState.YES,
            ledger = ReportLedgerState(day = ReportLedger.dayOf(10_000L), sendsToday = 3),
        ))
        val broken = brokenLive()
        assertEquals(PulseAction.ZIP_SENT, pulse(store, broken).run().action)

        val different = TestFixtures.snapshot(
            hooks = listOf(HookStatRow("Another.hook", "install", 0, 1, 1, 1, "E")),
        )
        val later = pulse(store, different).run()
        assertEquals(PulseAction.CAPPED, later.action)
    }

    @Test
    fun notConfiguredIsReportedAndKeepsTheFirstPending() {
        val store = FakeStore()
        val broken = brokenLive()
        val result = pulse(store, broken,
            sender = { _, _ -> RelaySend(RelayOutcome.NOT_CONFIGURED, reason = "relay-not-configured") }).run()
        assertEquals(PulseAction.NOT_CONFIGURED, result.action)
        assertEquals("relay-not-configured", result.detail)
        assertEquals(1, store.state.ledger.pending.size)
        assertTrue(store.state.ledger.sent.isEmpty())
        assertTrue(store.state.firstPulseIdentities.isEmpty())
    }

    @Test
    fun failedSendKeepsPendingForRetry() {
        val store = FakeStore()
        val broken = brokenLive()
        val result = pulse(store, broken,
            sender = { _, _ -> RelaySend(RelayOutcome.FAILED, reason = "http-500") }).run()
        assertEquals(PulseAction.FAILED, result.action)
        assertEquals(1, store.state.ledger.pending.size)
        assertEquals("http-500", result.detail)
        assertTrue(store.state.firstPulseIdentities.isEmpty())
    }

    @Test
    fun zipFailureIsReported() {
        val store = FakeStore()
        val result = pulse(store, zipFails = true).run()
        assertEquals(PulseAction.FAILED, result.action)
        assertTrue(result.detail.startsWith("zip:"))
        assertTrue(store.state.firstPulseIdentities.isEmpty())
    }

    @Test
    fun featureOffNeverBecomesATriggerOnLaterPulses() {
        val store = FakeStore(ReportPersisted(
            consent = ConsentState.YES,
            firstPulseIdentities = listOf(identity().key),
        ))
        var sent = 0
        val result = pulse(store, sender = { _, _ ->
            sent += 1
            RelaySend(RelayOutcome.SENT)
        }).run()
        assertEquals(PulseAction.NOTHING, result.action)
        assertEquals(0, sent)
        assertTrue(store.state.ledger.sent.isEmpty())
    }

    @Test
    fun okReportCarriesVerdictAndRing() {
        val store = FakeStore()
        val snapshot = TestFixtures.snapshot(
            logs = listOf(DiagLogRow(1L, 'I', "notif engine installed family=oplus")),
        )
        var input: ReportInput? = null
        val result = pulse(store, snapshot, zipCapture = { input = it }).run()
        assertEquals(PulseAction.ZIP_SENT, result.action)
        assertNotNull(input)
        val verdict = input!!.verdict
        assertNotNull(verdict)
        assertTrue(verdict!!.live)
        assertEquals("oplus", verdict.family)
        assertTrue(verdict.capsOk > 0)
        assertTrue(verdict.hooksBound > 0)
        assertEquals(1, input!!.ring.size)
        assertTrue(input!!.ring.first().text.isNotEmpty())
    }

    @Test
    fun okDoesNotRecordAnErrorFingerprint() {
        val store = FakeStore()
        val result = pulse(store).run()
        assertEquals(PulseAction.ZIP_SENT, result.action)
        assertTrue(store.state.ledger.sent.isEmpty())
        assertEquals(1, store.state.ledger.sendsToday)
        assertFalse(store.state.ledger.pending.isNotEmpty())
    }
}
