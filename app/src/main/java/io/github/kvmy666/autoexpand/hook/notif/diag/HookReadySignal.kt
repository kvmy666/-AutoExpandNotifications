package io.github.kvmy666.autoexpand.hook.notif.diag

import android.content.Context
import android.content.Intent
import io.github.kvmy666.autoexpand.BuildConfig
import io.github.kvmy666.autoexpand.hook.SafeHooks
import io.github.kvmy666.autoexpand.hook.notif.NotifLog

/**
 * One explicit SystemUI -> app event per SystemUI process.
 *
 * Sent from `NotifHooks.onPrefsReady`, after the app context is captured and the diagnostic
 * receiver is registered. It carries the pid/startedAt pair the app's liveness gate must find in
 * the dump, so the app can distinguish "the module is in this process" from "some old dump exists".
 * Engine installation may still fail; the signal is deliberately independent of that outcome so
 * the app can report the failure once the dump is live.
 */
object HookReadySignal {

    fun send(context: Context) {
        SafeHooks.install("HookReadySignal.send") {
            val app = context.applicationContext ?: context
            // `app` is SystemUI here; the target is this module's own app package.
            val intent = Intent(HOOK_READY_ACTION)
                .setPackage(BuildConfig.APPLICATION_ID)
                .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                .putExtra(HOOK_EXTRA_PID, DiagProcess.pid)
                .putExtra(HOOK_EXTRA_STARTED_AT, DiagProcess.startedAtMs)
            app.sendBroadcast(intent)
            NotifLog.i("hook ready signal pid=${DiagProcess.pid} startedAt=${DiagProcess.startedAtMs}")
        }
    }
}
