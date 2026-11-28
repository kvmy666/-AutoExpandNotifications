package io.github.kvmy666.autoexpand.hook.notif.fake

/**
 * Deterministic replacement for the two clocks SystemUI reads.
 *
 * The production engine mixes `SystemClock.uptimeMillis()` (back-off windows, "pending HUD"
 * gates) with `System.currentTimeMillis()` (HUD freshness against `Notification.when`). A fake
 * has to expose both so a test can move one without silently moving the other.
 *
 * Pure Kotlin: no `android.os.SystemClock`, no Robolectric.
 */
class FakeClock(
    /** `android.os.SystemClock.uptimeMillis()`. */
    var uptimeMs: Long = 0L,
    /** `java.lang.System.currentTimeMillis()`. */
    var wallClockMs: Long = 1_700_000_000_000L,
) {

    fun advanceUptime(deltaMs: Long) {
        uptimeMs += deltaMs
    }

    fun advanceWallClock(deltaMs: Long) {
        wallClockMs += deltaMs
    }

    /** Advances both clocks by the same amount — what a real sleep does. */
    fun advance(deltaMs: Long) {
        advanceUptime(deltaMs)
        advanceWallClock(deltaMs)
    }
}
