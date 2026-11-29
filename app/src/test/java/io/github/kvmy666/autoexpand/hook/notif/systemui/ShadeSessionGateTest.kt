package io.github.kvmy666.autoexpand.hook.notif.systemui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShadeSessionGateTest {

    @Test
    fun `the frame stream yields one scan per open`() {
        val gate = ShadeSessionGate()
        assertTrue("first true starts the session", gate.onExpanded(true))
        repeat(120) { assertFalse("later frames must not scan", gate.onExpanded(true)) }
    }

    @Test
    fun `setIsExpanded(false) re-arms the next open`() {
        val gate = ShadeSessionGate()
        assertTrue(gate.onExpanded(true))
        assertFalse(gate.onExpanded(true))
        assertFalse("false is not a scan", gate.onExpanded(false))
        assertTrue("the next open scans again", gate.onExpanded(true))
    }

    @Test
    fun `collapseGroups re-arms even when the false callback never runs`() {
        val gate = ShadeSessionGate()
        assertTrue(gate.onExpanded(true))
        assertFalse(gate.onExpanded(true))
        gate.onShadeClosed()
        assertTrue("the next open scans again", gate.onExpanded(true))
        assertFalse(gate.onExpanded(true))
    }
}
