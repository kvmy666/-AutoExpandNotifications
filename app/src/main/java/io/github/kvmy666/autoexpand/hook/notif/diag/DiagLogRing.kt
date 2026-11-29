package io.github.kvmy666.autoexpand.hook.notif.diag

import android.os.SystemClock

/**
 * Bounded in-process copy of the module log, owned by SystemUI.
 *
 * The report no longer depends on root `logcat` to explain what the engine said: every
 * [io.github.kvmy666.autoexpand.hook.notif.NotifLog] `i`/`e` line and every caught SafeHooks failure is
 * appended here and served in the diag dump. The ring is touched only by those low-volume calls;
 * `NotifLog.d` stays the allocation-free gate it was, and no per-frame path writes here.
 */
class DiagLogRing(val capacity: Int = CAPACITY) {

    private val lock = Any()
    private val rows = ArrayDeque<DiagLogRow>()

    fun add(level: Char, text: String) = synchronized(lock) {
        rows.addLast(
            DiagLogRow(
                atMs = SystemClock.elapsedRealtime(),
                level = level,
                text = if (text.length > MAX_TEXT) text.substring(0, MAX_TEXT) else text,
            ),
        )
        while (rows.size > capacity) rows.removeFirst()
    }

    fun snapshot(): List<DiagLogRow> = synchronized(lock) { rows.toList() }

    fun reset() = synchronized(lock) { rows.clear() }

    companion object {
        /** One dump section must stay small; 200 lines is enough for one SystemUI boot. */
        const val CAPACITY = 200

        /** Same per-token cap as [DiagDump.token], so a dump line can never be oversized. */
        const val MAX_TEXT = 300
    }
}

/** Process-wide ring used by [io.github.kvmy666.autoexpand.hook.notif.NotifLog]. */
object DiagLog {

    private val ring = DiagLogRing()

    fun add(level: Char, text: String) = ring.add(level, text)

    fun snapshot(): List<DiagLogRow> = ring.snapshot()

    fun resetForTest() = ring.reset()
}
