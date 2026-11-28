package io.github.kvmy666.autoexpand.report

import io.github.kvmy666.autoexpand.hook.notif.diag.HookStatRow
import io.github.kvmy666.autoexpand.selftest.SelfTestId
import io.github.kvmy666.autoexpand.selftest.failed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnoserTest {

    private fun diagnose(
        snapshot: io.github.kvmy666.autoexpand.hook.notif.diag.DiagSnapshot?,
        tests: List<io.github.kvmy666.autoexpand.selftest.SelfTestResult> = emptyList(),
        features: FeatureFacts = FeatureFacts(),
        error: String? = null,
    ) = Diagnoser.diagnose(DiagnoseInput(snapshot, error, tests, features))

    @Test
    fun missingDumpIsTheFirstHighProblem() {
        val items = diagnose(null, error = "timeout-8000ms")
        assertEquals(1, items.size)
        assertEquals(Severity.HIGH, items[0].severity)
        assertEquals("dump-unavailable", items[0].code)
        assertTrue(items[0].cause.contains("timeout-8000ms"))
    }

    @Test
    fun engineNotInstalledIsHighAndMissingRequiredIsNamed() {
        val items = diagnose(TestFixtures.snapshot(
            caps = TestFixtures.caps(requiredPresent = false),
            engineReady = false,
            installed = false,
        ))
        assertTrue(items.any { it.code == "engine-not-installed" })
        assertEquals(3, items.count { it.code.startsWith("cap-missing:") })
        assertEquals(Severity.HIGH, items.first().severity)
    }

    @Test
    fun hookFailureCarriesNamePhaseExceptionAndCount() {
        val hook = HookStatRow("NotifHooks.setHeadsUp", "after", 1, 4, 100L, 200L,
            "java.lang.IllegalStateException")
        val items = diagnose(TestFixtures.snapshot(hooks = listOf(hook)))
        val failure = items.first { it.code.startsWith("hook-failed:") }
        assertTrue(failure.code.contains("NotifHooks.setHeadsUp"))
        assertTrue(failure.code.contains("java.lang.IllegalStateException"))
        assertTrue(failure.cause.contains("count=4"))
    }

    @Test
    fun expectedFallbackIsInfoNotAFailure() {
        val items = diagnose(TestFixtures.snapshot(
            caps = TestFixtures.caps().map {
                if (it.name == "showNotification") it.copy(present = false) else it
            },
        ))
        assertTrue(items.any { it.code == "fallback:hud-entry" && it.severity == Severity.INFO })
        assertFalse(items.any { it.severity == Severity.HIGH })
    }

    @Test
    fun featureOffSuppressesItsFailedTest() {
        val test = failed(SelfTestId.HUD_SINGLE, "no arrow", listOf("skip=no-arrow"))
        val items = diagnose(TestFixtures.snapshot(), listOf(test),
            FeatureFacts(headsupEnabled = false))
        assertFalse(items.any { it.severity == Severity.HIGH })
        assertTrue(items.any { it.code == "test-feature-off:hud-single" })
    }

    @Test
    fun failedTestBecomesHighWhenTheFeatureIsOn() {
        val test = failed(SelfTestId.HUD_SINGLE, "arrowField missing", listOf("cap=MISSING"))
        val items = diagnose(TestFixtures.snapshot(), listOf(test))
        val item = items.first { it.code == "selftest:hud-single" }
        assertEquals(Severity.HIGH, item.severity)
        assertTrue(item.cause.isNotEmpty())
    }

    @Test
    fun boundCountsAloneNeverTrigger() {
        val hooks = listOf(
            HookStatRow("a", "bound", 3, 0, 0, 0, null),
            HookStatRow("b", "bound", 2, 0, 0, 0, null),
        )
        val items = diagnose(TestFixtures.snapshot(hooks = hooks))
        assertFalse(items.any { it.severity == Severity.HIGH })
        assertTrue(items.any { it.code == "hooks-bound" })
    }

    @Test
    fun oldCrashHistoryIsNotInvented() {
        val text = io.github.kvmy666.autoexpand.hook.notif.diag.DiagDump.build(
            TestFixtures.snapshot()
        ) + "crash=3\n"
        val parsed = DiagParser.parse(text)
        val items = Diagnoser.diagnose(DiagnoseInput(parsed.snapshot))
        assertFalse(items.any { it.severity == Severity.HIGH })
    }

    @Test
    fun baselineMismatchIsHighOnlyOnTheMeasuredDevice() {
        val measured = diagnose(TestFixtures.snapshot(caps = TestFixtures.caps(arrow = false)))
        assertTrue(measured.any { it.code == "baseline:arrowField" && it.severity == Severity.HIGH })

        val other = diagnose(TestFixtures.snapshot(
            caps = TestFixtures.caps(arrow = false), family = "aosp", display = "OTHER",
        ))
        assertFalse(other.any { it.code == "baseline:arrowField" })
        assertTrue(other.any { it.code == "baseline:not-applicable" })
    }

    @Test
    fun rankedHighBeforeMediumBeforeInfoAndFingerprintIsStable() {
        val hook = HookStatRow("x", "after", 1, 1, 1, 2, "E")
        val items = diagnose(TestFixtures.snapshot(
            hooks = listOf(hook),
            counters = listOf(TestFixtures.counter("HUD", "arrowExpand", failed = 1,
                reasons = mapOf("IllegalStateException" to 1))),
        ))
        val severities = items.map { it.severity.ordinal }
        assertEquals(severities.sorted(), severities)
        assertEquals(Diagnoser.fingerprint(items), Diagnoser.fingerprint(items))
    }

    @Test
    fun summaryIsShortAndCountsSeverities() {
        val items = diagnose(TestFixtures.snapshot(
            hooks = listOf(HookStatRow("x", "after", 1, 2, 1, 2, "E")),
        ))
        val summary = Diagnoser.summary(items)
        assertTrue(summary.contains("high"))
        assertTrue(summary.length < 300)
    }
}
