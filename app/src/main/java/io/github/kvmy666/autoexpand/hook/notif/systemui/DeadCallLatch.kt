package io.github.kvmy666.autoexpand.hook.notif.systemui

import java.util.concurrent.ConcurrentHashMap

/**
 * Remembers reflected calls that this SystemUI process can never answer.
 *
 * A16 and A17 ship both identity paths (`getEntry` and `getEntryAdapter`), but each build
 * asserts that only one "mode" is live: the other getter throws an `IllegalStateException` on
 * every call. A throw costs a full stack walk, so asking the dead getter for every row on every
 * shade frame took ~43 % of the SystemUI main thread on OxygenOS 16 (frame p90 > 100 ms).
 *
 * The rule: a call that has thrown [threshold] times and never once returned is dead for the
 * life of the process. One success marks it alive for good, so a getter that answers even once
 * (for any row) is never latched off.
 */
class DeadCallLatch(private val threshold: Int = 3) {

    private val failures = ConcurrentHashMap<Any, Int>()
    private val alive = ConcurrentHashMap.newKeySet<Any>()

    /** True when [key] should not be called again. */
    fun isDead(key: Any): Boolean = (failures[key] ?: 0) >= threshold && key !in alive

    fun onSuccess(key: Any) {
        if (alive.add(key)) failures.remove(key)
    }

    /** Returns true the moment [key] becomes dead (once), so the caller can log it. */
    fun onFailure(key: Any): Boolean {
        if (key in alive) return false
        return failures.merge(key, 1, Int::plus) == threshold
    }
}
