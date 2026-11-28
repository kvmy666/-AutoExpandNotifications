package io.github.kvmy666.autoexpand.selftest

import android.app.KeyguardManager
import android.content.Context
import io.github.kvmy666.autoexpand.hook.notif.diag.DiagSnapshot
import io.github.kvmy666.autoexpand.report.DiagClient
import io.github.kvmy666.autoexpand.report.DiagParser
import io.github.kvmy666.autoexpand.report.DiagResult
import io.github.kvmy666.autoexpand.report.FeatureFacts
import io.github.kvmy666.autoexpand.report.SelfTestStatus

data class SelfTestReport(
    val results: List<SelfTestResult>,
    val dumpText: String,
    val dumpBeforeText: String,
    val dump: DiagSnapshot?,
    val dumpError: String?,
    val logcat: LogcatCapture,
    val startedAt: Long,
    val finishedAt: Long,
    val locked: Boolean,
)

/**
 * Runs every non-gesture scenario on the phone and turns the observed dump delta into verdicts.
 *
 * The runner is blocking; a controller calls it on the IO dispatcher. The notification sender and
 * the dump client are injected for tests; production uses the real ones. Logcat is captured once
 * after the posts and sliced by each scenario's wall-clock window.
 */
class SelfTestRunner(
    private val context: Context,
    private val features: FeatureFacts,
    private val notifier: SelfTestNotifier = SelfTestNotifier(context),
    private val dump: (Context) -> DiagResult = { DiagClient.request(it) },
    private val logCapture: () -> LogcatCapture = { ModuleLog.capture() },
    private val sleep: (Long) -> Unit = { Thread.sleep(it) },
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val onUpdate: (SelfTestResult, Int, Int) -> Unit = { _, _, _ -> },
) {

    private data class Observation(
        val id: SelfTestId,
        val posted: PostedNotification,
        val before: DiagSnapshot?,
        val after: DiagSnapshot?,
        val start: Long,
        val end: Long,
    )

    fun run(): SelfTestReport {
        val started = clock()
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        val locked = keyguard?.isKeyguardLocked == true
        val total = SelfTestId.entries.size
        val results = ArrayList<SelfTestResult>(total)

        if (!notifier.canPost()) {
            for ((index, id) in SelfTestId.entries.withIndex()) {
                val item = skipped(id, "notifications disabled — reason=POST_NOTIFICATIONS denied")
                results += item
                onUpdate(item, index + 1, total)
            }
            return SelfTestReport(results, "", "", null, "notifications-disabled", logCapture(),
                started, clock(), locked)
        }

        val initial = dump(context)
        val initialSnapshot = initial.text?.let { DiagParser.parse(it) }
        val initialParsed = initialSnapshot?.snapshot
        if (initial.text == null || initialParsed == null) {
            val reason = "diag dump unavailable — reason=" + (initial.error
                ?: initialSnapshot?.error ?: "unknown")
            for ((index, id) in SelfTestId.entries.withIndex()) {
                val item = failed(id, reason)
                results += item
                onUpdate(item, index + 1, total)
            }
            return SelfTestReport(results, "", "", null, reason, logCapture(),
                started, clock(), locked)
        }

        val observations = ArrayList<Observation>()
        val preSkipped = LinkedHashMap<SelfTestId, SelfTestResult>()
        var before: DiagSnapshot? = initialParsed
        var lastText: String = initial.text.orEmpty()

        try {
            for ((index, id) in SelfTestId.entries.withIndex()) {
                onUpdate(SelfTestResult(id, id.title, SelfTestStatus.RUNNING, ""), index, total)
                val precondition = precondition(id, locked)
                if (precondition != null) {
                    preSkipped[id] = skipped(id, precondition)
                    continue
                }
                val start = clock()
                val posted = notifier.post(id)
                sleep(id.waitMs)
                val end = clock()
                val captured = dump(context)
                val parsed = captured.text?.let { DiagParser.parse(it) }
                val afterSnapshot = parsed?.snapshot
                if (captured.text != null) lastText = captured.text
                observations += Observation(id, posted, before, afterSnapshot, start, end)
                if (afterSnapshot != null) before = afterSnapshot
                notifier.cancelAll()
                sleep(300)
            }
        } finally {
            notifier.cancelAll()
        }

        val logs = logCapture()
        var done = 0
        for (id in SelfTestId.entries) {
            val result = preSkipped[id] ?: run {
                val obs = observations.firstOrNull { it.id == id }
                    ?: return@run failed(id, "scenario did not run")
                val slice = if (logs.ok) {
                    ModuleLog.slice(logs.lines, obs.start, obs.end)
                } else {
                    ModuleLog.unavailable(logs.reason)
                }
                SelfTestVerdict.judge(id, obs.posted, obs.before, obs.after, slice, features)
            }
            results += result
            done += 1
            onUpdate(result, done, total)
        }

        val finalParsed = DiagParser.parse(lastText)
        return SelfTestReport(
            results = results,
            dumpText = lastText,
            dumpBeforeText = initial.text.orEmpty(),
            dump = finalParsed.snapshot ?: initialParsed,
            dumpError = finalParsed.error,
            logcat = logs,
            startedAt = started,
            finishedAt = clock(),
            locked = locked,
        )
    }

    private fun precondition(id: SelfTestId, locked: Boolean): String? = when {
        id.requiresLocked && !locked ->
            "unlocked — reason=lock-screen rows require a locked device"
        id.requiresUnlocked && locked ->
            "locked — reason=this scenario needs an unlocked device"
        else -> null
    }
}
