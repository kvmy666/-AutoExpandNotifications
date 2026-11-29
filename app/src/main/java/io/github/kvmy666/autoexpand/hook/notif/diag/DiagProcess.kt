package io.github.kvmy666.autoexpand.hook.notif.diag

import android.os.Process
import android.os.SystemClock

/**
 * Stable identity of the SystemUI process that owns the dump.
 *
 * `startedAtMs` is computed once: two calls a millisecond apart would otherwise differ and a
 * pid+startedAt match against the hook-ready signal would never succeed. The pair is what the
 * app's liveness gate compares, so a dump from the previous SystemUI process is never accepted.
 */
object DiagProcess {

    val pid: Int = Process.myPid()

    val startedAtMs: Long by lazy {
        try {
            System.currentTimeMillis() -
                (SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime())
        } catch (_: Throwable) {
            0L
        }
    }
}
