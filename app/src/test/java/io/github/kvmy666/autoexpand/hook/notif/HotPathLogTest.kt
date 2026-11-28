package io.github.kvmy666.autoexpand.hook.notif

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HotPathLogTest {

    @Test
    fun firstStateLogsWithNoSuppressed() {
        val log = HotPathLog()
        val first = log.shouldLog("onNotificationUpdated", "k1", "SKIP|headsup")
        assertTrue(first.log)
        assertEquals(0, first.suppressed)
    }

    @Test
    fun repeatedSameStateIsSuppressed() {
        val log = HotPathLog(maxEntries = 8)
        assertTrue(log.shouldLog("onNotificationUpdated", "k1", "SKIP|headsup").log)
        assertFalse(log.shouldLog("onNotificationUpdated", "k1", "SKIP|headsup").log)
        assertFalse(log.shouldLog("onNotificationUpdated", "k1", "SKIP|headsup").log)
        // A different key has its own state and still logs.
        assertTrue(log.shouldLog("onNotificationUpdated", "k2", "SKIP|headsup").log)
    }

    @Test
    fun stateChangeLogsWithPreviousSuppressedCount() {
        val log = HotPathLog()
        log.shouldLog("onNotificationUpdated", "k1", "SKIP|headsup")
        log.shouldLog("onNotificationUpdated", "k1", "SKIP|headsup")
        log.shouldLog("onNotificationUpdated", "k1", "SKIP|headsup")
        val changed = log.shouldLog("onNotificationUpdated", "k1", "UPDATED|new-content")
        assertTrue(changed.log)
        assertEquals(2, changed.suppressed)
    }

    @Test
    fun boundEvictionStillLogsNewKey() {
        val log = HotPathLog(maxEntries = 2)
        assertTrue(log.shouldLog("label", "k1", "s").log)
        assertTrue(log.shouldLog("label", "k2", "s").log)
        // k1 is the oldest insertion; adding k3 evicts it.
        assertTrue(log.shouldLog("label", "k3", "s").log)
        assertFalse(log.shouldLog("label", "k2", "s").log)
        val evicted = log.shouldLog("label", "k1", "s")
        assertTrue(evicted.log)
        assertEquals(0, evicted.suppressed)
    }
}
