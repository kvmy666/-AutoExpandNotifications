package io.github.kvmy666.autoexpand.report

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * One automatic-report pulse.
 *
 * Consent is re-read here, so a revoked consent cannot send even if work was already queued.
 * A failed collect/zip/upload retries through WorkManager's backoff and does not stamp the first
 * pulse done. `relay-not-configured` is permanent until the build changes, so it succeeds without
 * retrying but still leaves the first-pulse flag pending.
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
        return when (result.action) {
            PulseAction.FAILED -> Result.retry()
            PulseAction.NOT_CONFIGURED -> Result.success()
            else -> {
                AutoReportScheduler.markFirstPulseDone(app)
                Result.success()
            }
        }
    }
}

/** Production wiring for one pulse. Kept out of the pure planner so tests inject fakes. */
object AutoReportFactory {

    fun create(context: Context): AutoReportPulse {
        val app = context.applicationContext
        val store = PrefsReportStore(app)
        return AutoReportPulse(
            store = store,
            clock = { System.currentTimeMillis() },
            identityVersion = ReportCollector.deviceFacts(app).appVersion,
            identityModel = ReportCollector.deviceFacts(app).model,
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
            RelaySender.send(file, caption)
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
