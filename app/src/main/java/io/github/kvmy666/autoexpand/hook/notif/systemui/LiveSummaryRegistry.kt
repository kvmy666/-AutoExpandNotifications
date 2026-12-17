package io.github.kvmy666.autoexpand.hook.notif.systemui

import java.util.concurrent.ConcurrentHashMap

/**
 * Package -> group-summary keys whose notification is still alive.
 *
 * A summary is live from the moment it is seen until its notification is cancelled, or until the
 * caller's [hasLive] check can no longer resolve it as a summary. Whether its row view is
 * attached to a window is deliberately NOT part of the fact: SystemUI detaches the summary row
 * while the shade is closed or while the app regroups, and reading that as "no group" made every
 * child of a live group look standalone, so a re-posted old chat skipped the stale-HUD rule (GRP2).
 */
internal class LiveSummaryRegistry {

    private val byPkg = ConcurrentHashMap<String, MutableSet<String>>()

    fun note(pkg: String?, key: String) {
        if (pkg == null) return
        byPkg.computeIfAbsent(pkg) { ConcurrentHashMap.newKeySet() }.add(key)
    }

    fun isEmpty(pkg: String): Boolean = byPkg[pkg].isNullOrEmpty()

    /** The notification [key] was cancelled: it is no longer a live summary of any package. */
    fun forget(key: String) {
        for (set in byPkg.values) set.remove(key)
    }

    /**
     * True while [pkg] has a registered summary that [stillSummary] confirms. Keys that fail the
     * check (row collected, or no longer a summary) are pruned.
     */
    fun hasLive(pkg: String, stillSummary: (String) -> Boolean): Boolean {
        val set = byPkg[pkg] ?: return false
        val it = set.iterator()
        while (it.hasNext()) {
            if (stillSummary(it.next())) return true
            it.remove()
        }
        return false
    }
}
