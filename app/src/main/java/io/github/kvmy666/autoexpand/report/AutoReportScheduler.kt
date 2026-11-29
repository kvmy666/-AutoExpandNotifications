package io.github.kvmy666.autoexpand.report

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

/**
 * Consent drives the schedule: one event-driven pulse after SystemUI reports its hook side ready,
 * then one every 24 h. Turning consent off cancels both unique names at once. No foreground
 * service, no alarm, no wakelock.
 *
 * The first pulse is never queued at consent time just because consent is on: it is queued by
 * [onHookReady], after the module actually lives in SystemUI. It waits [SETTLE_WINDOW_MS] so the
 * dump carries at least one engine decision when the user has a real notification, or the fixed
 * window when none arrives.
 */
object AutoReportScheduler {

    const val FIRST_PULSE = "ae-report-first"
    const val PERIODIC_PULSE = "ae-report-24h"

    /** Input flag: this run is the first pulse and must wait [SETTLE_WINDOW_MS] before collecting. */
    const val FIRST_PULSE_INPUT = "first_pulse"

    /**
     * One settle window for the first pulse. Long enough for a real notification to reach the
     * engine after a SystemUI restart; short enough to fail fast on a broken setup.
     */
    const val SETTLE_WINDOW_MS = 60_000L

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
            val constraints = constraints()
            val identity = identityOf(app)
            if (state.hookSignal != null &&
                !state.firstPulseIdentities.contains(identity.key)
            ) {
                enqueueFirst(app, firstPulseConstraints(), ExistingWorkPolicy.KEEP)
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

    /**
     * SystemUI finished its install attempt and has a live diag receiver. Store the process
     * identity so the liveness gate can reject an old dump, then queue the first pulse for this
     * identity (a newer SystemUI signal replaces a pending first pulse).
     */
    fun onHookReady(context: Context, signal: HookSignal) {
        val app = context.applicationContext
        try {
            val store = PrefsReportStore(app)
            val state = store.load()
            store.save(state.copy(hookSignal = signal))
            if (!ConsentGate.enabled(state.consent)) return
            val identity = identityOf(app)
            if (state.firstPulseIdentities.contains(identity.key)) return
            enqueueFirst(app, firstPulseConstraints(), ExistingWorkPolicy.REPLACE)
        } catch (t: Throwable) {
            ReportCollector.noteRecoverable("scheduler.hookReady", t)
        }
    }

    fun answerConsent(context: Context, allow: Boolean) {
        val app = context.applicationContext
        val store = PrefsReportStore(app)
        val current = store.load()
        store.save(current.copy(consent = ConsentGate.answer(current.consent, allow)))
        apply(app)
    }

    /**
     * The first pulse is expedited so JobScheduler can run it while the phone is dozing and hand
     * it the network it runs on; [AutoReportWorker] opens the HTTP connection on that network.
     * Expedition accepts only network/storage constraints, so [firstPulseConstraints] deliberately
     * omits `setRequiresBatteryNotLow` (the old enqueue threw and never scheduled); the periodic
     * pulse keeps the battery guard in [constraints]. Expedition cannot carry an initial delay, so
     * [SETTLE_WINDOW_MS] moves into the worker ([FIRST_PULSE_INPUT]); collection timing is
     * unchanged. RUN_AS_NON_EXPEDITED keeps a quota-exhausted pulse a normal job.
     */
    private fun enqueueFirst(
        app: Context,
        constraints: Constraints,
        policy: ExistingWorkPolicy,
    ) {
        WorkManager.getInstance(app).enqueueUniqueWork(
            FIRST_PULSE,
            policy,
            OneTimeWorkRequestBuilder<AutoReportWorker>()
                .setInputData(workDataOf(FIRST_PULSE_INPUT to true))
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .setConstraints(constraints)
                .build(),
        )
    }

    /** Expedition only supports network/storage constraints; see [enqueueFirst]. */
    private fun firstPulseConstraints(): Constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    private fun constraints(): Constraints = Constraints.Builder()
        .setRequiresBatteryNotLow(true)
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    private fun identityOf(context: Context): ReportIdentity =
        ReportIdentity.of(ReportCollector.deviceFacts(context))
}
