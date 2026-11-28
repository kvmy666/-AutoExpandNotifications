package io.github.kvmy666.autoexpand.report

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * Consent drives the schedule: one immediate pulse, then one every 24 h. Turning consent off
 * cancels both unique names at once. No foreground service, no alarm, no wakelock.
 */
object AutoReportScheduler {

    const val FIRST_PULSE = "ae-report-first"
    const val PERIODIC_PULSE = "ae-report-24h"
    private const val PREFS = "ae_report"
    private const val KEY_FIRST_DONE = "first_pulse_done"
    private const val PERIOD_HOURS = 24L

    fun apply(context: Context) {
        val app = context.applicationContext
        try {
            val state = PrefsReportStore(app).load()
            val wm = WorkManager.getInstance(app)
            if (!ConsentGate.enabled(state.consent)) {
                wm.cancelUniqueWork(FIRST_PULSE)
                wm.cancelUniqueWork(PERIODIC_PULSE)
                return
            }
            val constraints = Constraints.Builder()
                .setRequiresBatteryNotLow(true)
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            if (!firstPulseDone(app)) {
                wm.enqueueUniqueWork(
                    FIRST_PULSE,
                    ExistingWorkPolicy.KEEP,
                    OneTimeWorkRequestBuilder<AutoReportWorker>()
                        .setConstraints(constraints)
                        .build(),
                )
            }
            wm.enqueueUniquePeriodicWork(
                PERIODIC_PULSE,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<AutoReportWorker>(PERIOD_HOURS, TimeUnit.HOURS)
                    .setInitialDelay(PERIOD_HOURS, TimeUnit.HOURS)
                    .setConstraints(constraints)
                    .build(),
            )
        } catch (t: Throwable) {
            ReportCollector.noteRecoverable("scheduler.apply", t)
        }
    }

    fun answerConsent(context: Context, allow: Boolean) {
        val app = context.applicationContext
        val store = PrefsReportStore(app)
        val current = store.load()
        store.save(current.copy(consent = ConsentGate.answer(current.consent, allow)))
        if (!allow) {
            apply(app)
            return
        }
        markFirstPending(app)
        apply(app)
    }

    fun firstPulseDone(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_FIRST_DONE, false)

    fun markFirstPulseDone(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_FIRST_DONE, true).apply()
    }

    fun markFirstPending(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_FIRST_DONE, false).apply()
    }
}
