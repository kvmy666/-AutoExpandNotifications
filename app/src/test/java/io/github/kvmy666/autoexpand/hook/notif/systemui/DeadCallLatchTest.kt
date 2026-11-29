package io.github.kvmy666.autoexpand.hook.notif.systemui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeadCallLatchTest {

    @Test
    fun `a call that only ever throws is latched after the threshold`() {
        val latch = DeadCallLatch(threshold = 3)
        assertFalse(latch.onFailure("getEntryAdapter"))
        assertFalse(latch.onFailure("getEntryAdapter"))
        assertFalse(latch.isDead("getEntryAdapter"))
        assertTrue(latch.onFailure("getEntryAdapter"))
        assertTrue(latch.isDead("getEntryAdapter"))
        assertFalse("reported once", latch.onFailure("getEntryAdapter"))
    }

    @Test
    fun `one success keeps a call alive for good`() {
        val latch = DeadCallLatch(threshold = 3)
        latch.onFailure("getEntry")
        latch.onSuccess("getEntry")
        repeat(10) { latch.onFailure("getEntry") }
        assertFalse(latch.isDead("getEntry"))
    }

    @Test
    fun `calls are tracked separately`() {
        val latch = DeadCallLatch(threshold = 2)
        latch.onFailure("a"); latch.onFailure("a")
        assertTrue(latch.isDead("a"))
        assertFalse(latch.isDead("b"))
    }
}
