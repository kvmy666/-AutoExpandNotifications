package io.github.kvmy666.autoexpand.hook.notif.diag

import android.os.SystemClock

/**
 * Bounded in-process copy of the module log, owned by SystemUI.
 *
 * The report no longer depends on root `logcat` to explain what the engine said: every
 * [io.github.kvmy666.autoexpand.hook.notif.NotifLog] `i`/`e` line and every caught SafeHooks failure is
 * appended here and served in the diag dump. The ring is touched only by those low-volume calls;
 * `NotifLog.d` stays the allocation-free gate it was, and no per-frame path writes here.
 *
 * The first [pinned] lines of the process (the install/caps/hook phase) are pinned; the remaining
 * [capacity] - [pinned] slots roll. One rule, chosen at construction, no per-message classification:
 * a recurring line (the shade-session budget line runs on every shade close) can only evict older
 * rolling lines, so the install lines a report exists for survive any number of closes. Pinning all
 * [capacity] slots would reproduce the old bug; pinning none would let the 200th close evict them.
 */
class DiagLogRing(
    val capacity: Int = CAPACITY,
    /** Slots reserved for the first lines of the process; the rest of [capacity] rolls. */
    val pinned: Int = minOf(PINNED, capacity),
) {

    private val lock = Any()
    private val pinnedRows = ArrayDeque<DiagLogRow>()
    private val rollingRows = ArrayDeque<DiagLogRow>()
    private val pinnedCount = pinned.coerceIn(0, capacity)
    private val rollingCapacity = capacity - pinnedCount

    fun add(level: Char, text: String) = synchronized(lock) {
        val row = DiagLogRow(
            atMs = SystemClock.elapsedRealtime(),
            level = level,
            text = if (text.length > MAX_TEXT) text.substring(0, MAX_TEXT) else text,
        )
        if (pinnedRows.size < pinnedCount) {
            pinnedRows.addLast(row)
            return@synchronized
        }
        rollingRows.addLast(row)
        while (rollingRows.size > rollingCapacity) rollingRows.removeFirst()
    }

    fun snapshot(): List<DiagLogRow> = synchronized(lock) {
        pinnedRows.toList() + rollingRows.toList()
    }

    fun reset() = synchronized(lock) {
        pinnedRows.clear()
        rollingRows.clear()
    }

    companion object {
        /** One dump section must stay small; 200 lines is enough for one SystemUI boot. */
        const val CAPACITY = 200

        /** Install/caps/hook lines seen at boot are ~25; 50 leaves headroom and 150 rolling. */
        const val PINNED = 50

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
