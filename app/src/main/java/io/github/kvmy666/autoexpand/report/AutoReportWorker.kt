package io.github.kvmy666.autoexpand.report

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * One automatic-report pulse.
 *
 * Consent is re-read here, so a revoked consent cannot send even if work was already queued.
 * A failed collect/zip/upload or a missing live diag answer retries through WorkManager's backoff
 * and does not stamp the first pulse. `relay-not-configured` is permanent until the build changes,
 * so it succeeds without retrying but still leaves the first-pulse identity pending. Only a
 * delivered report marks the identity done, inside [AutoReportPulse].
 */
class AutoReportWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext
        val consent = PrefsReportStore(app).load().consent
        if (!ConsentGate.enabled(consent)) return Result.success()

        val result = withContext(Dispatchers.IO) { AutoReportFactory.create(app).run() }
        Log.d("AutoExpand", result.logLine())
        return when (result.action) {
            PulseAction.FAILED -> Result.retry()
            PulseAction.WAITING_LIVE -> Result.retry()
            PulseAction.NOT_CONFIGURED -> Result.success()
            else -> Result.success()
        }
    }
}

/** Production wiring for one pulse. Kept out of the pure planner so tests inject fakes. */
object AutoReportFactory {

    fun create(context: Context): AutoReportPulse {
        val app = context.applicationContext
        val store = PrefsReportStore(app)
        val device = ReportCollector.deviceFacts(app)
        return AutoReportPulse(
            store = store,
            clock = { System.currentTimeMillis() },
            identity = ReportIdentity.of(device),
            collect = {
                val features = ReportCollector.features(app)
                PulseCollected(ReportCollector.collect(app, features), features)
            },
            zip = { input -> ReportZip.bytes(input) },
            send = { bytes, caption -> sendBytes(app, bytes, caption) },
        )
    }

    private fun sendBytes(context: Context, bytes: ByteArray, caption: String): RelaySend {
        if (!RelaySender.configured()) {
            return RelaySend(RelayOutcome.NOT_CONFIGURED, reason = "relay-not-configured")
        }
        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        val file = File(dir, "ae-auto-${System.currentTimeMillis()}.zip")
        return try {
            file.writeBytes(bytes)
            Log.d("AutoExpand", "auto report send caption=$caption")
            RelaySender.send(file, caption).also { sent ->
                Log.d("AutoExpand", "auto report send outcome=${sent.outcome} ticket=${sent.ticket}")
            }
        } catch (t: Throwable) {
            ReportCollector.noteRecoverable("worker.send", t)
            RelaySend(RelayOutcome.FAILED, reason = t.javaClass.simpleName)
        } finally {
            if (file.exists() && !file.delete()) {
                ReportCollector.noteRecoverable("worker.delete", IllegalStateException("kept ${file.name}"))
            }
        }
    }
}
