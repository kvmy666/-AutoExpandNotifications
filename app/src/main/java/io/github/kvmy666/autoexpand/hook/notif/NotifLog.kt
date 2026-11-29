package io.github.kvmy666.autoexpand.hook.notif

import android.util.Log
import io.github.kvmy666.autoexpand.hook.notif.diag.DiagLog

/**
 * Logging for the v2 engine, off by default.
 *
 * The message is a lambda so nothing is concatenated or allocated when logging is disabled —
 * this runs on paths that execute thousands of times per second. The enabled flag is a plain
 * `@Volatile` refreshed from cold events only, never a prefs read from a hot hook (the shipped
 * engine does a `Settings.Global` binder read from inside `onLayout`).
 *
 * `i`/`e` are low-volume install/error lines and also feed the bounded [DiagLog] ring, so a
 * report carries the engine's own log without root `logcat`. `d` never touches the ring.
 */
object NotifLog {

    const val TAG = "AENotif"

    @Volatile var enabled = false

    inline fun d(msg: () -> String) {
        if (enabled) Log.d(TAG, msg())
    }

    /** Always logged — install/capability lines are low-volume and needed for ROM triage. */
    fun i(msg: String) {
        DiagLog.add('I', msg)
        Log.d(TAG, msg)
    }

    fun e(msg: String, t: Throwable? = null) {
        DiagLog.add('E', if (t != null) "$msg: ${t.javaClass.name}" else msg)
        if (t != null) Log.e(TAG, msg, t) else Log.e(TAG, msg)
    }
}
