package io.github.kvmy666.autoexpand.hook.notif.systemui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * GRP2: a group summary is live for its notification's lifetime. A detached summary row (shade
 * closed, app regrouping) is still a live summary; only a cancel or a row that is no longer a
 * summary ends it.
 */
class LiveSummaryRegistryTest {

    private val pkg = "com.app"
    private val summary = "0|com.app|1|null|10000"

    /** Stand-in for SystemUI: the notification's own state, with the view's attach state beside it. */
    private class Row(var isSummary: Boolean = true, var attached: Boolean = true)

    @Test
    fun `a detached summary row is still a live summary`() {
        val r = LiveSummaryRegistry()
        val row = Row()
        r.note(pkg, summary)
        row.attached = false // shade closed / app regrouping
        assertTrue(r.hasLive(pkg) { row.isSummary })
        // Re-reading does not prune it either.
        assertTrue(r.hasLive(pkg) { row.isSummary })
    }

    @Test
    fun `a cancelled summary is forgotten`() {
        val r = LiveSummaryRegistry()
        r.note(pkg, summary)
        r.forget(summary)
        assertFalse(r.hasLive(pkg) { true })
        assertTrue(r.isEmpty(pkg))
    }

    @Test
    fun `a key that is no longer a summary is pruned`() {
        val r = LiveSummaryRegistry()
        r.note(pkg, summary)
        assertFalse(r.hasLive(pkg) { false })
        assertTrue("pruned, not just skipped", r.isEmpty(pkg))
        assertFalse(r.hasLive(pkg) { true })
    }

    @Test
    fun `packages are isolated and a null package is ignored`() {
        val r = LiveSummaryRegistry()
        r.note(pkg, summary)
        r.note(null, "0|x|1")
        assertFalse(r.hasLive("com.other") { true })
        assertTrue(r.isEmpty("com.other"))
        assertTrue(r.hasLive(pkg) { true })
    }

    @Test
    fun `one live summary is enough while a dead one is pruned`() {
        val r = LiveSummaryRegistry()
        r.note(pkg, "dead")
        r.note(pkg, summary)
        assertTrue(r.hasLive(pkg) { it == summary })
        assertTrue(r.hasLive(pkg) { it == summary })
    }
}
