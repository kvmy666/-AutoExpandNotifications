package io.github.kvmy666.autoexpand.hook.notif

import io.github.kvmy666.autoexpand.hook.notif.fake.FakeEntry
import io.github.kvmy666.autoexpand.hook.notif.fake.FakeGroupManager
import io.github.kvmy666.autoexpand.hook.notif.fake.FakeHeadsUpManager
import io.github.kvmy666.autoexpand.hook.notif.fake.FakePinnedStatus
import io.github.kvmy666.autoexpand.hook.notif.fake.FakePresenter
import io.github.kvmy666.autoexpand.hook.notif.fake.FakeRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The JVM fakes must reproduce the live row / group / heads-up transitions they stand in for.
 * Each test asserts a state transition, not the fake's internals; the line numbers in the fake's
 * KDoc are the contract.
 */
class FakeSemanticsTest {

    private class GroupFixture {
        val manager = FakeGroupManager()
        val summary = FakeEntry(
            key = "0|com.app|g:chat",
            summaryKey = "0|com.app|g:chat",
            isSummary = true,
        )
        val child = FakeEntry(
            key = "0|com.app|g:chat|child",
            summaryKey = "0|com.app|g:chat",
        )

        init {
            manager.registerSummary(summary)
        }
    }

    private fun summaryRow(
        fixture: GroupFixture,
        presenter: FakePresenter? = null,
    ): FakeRow = FakeRow(
        key = fixture.summary.key,
        pkg = "com.app",
        groupKey = "0|com.app|g:chat",
        entry = fixture.summary,
        groupManager = fixture.manager,
        presenter = presenter,
    ).apply {
        isSummaryWithChildren = true
        isGroupSummary = true
    }

    @Test
    fun `FK-ISEXPANDED-KEYGUARD keyguard gate suppresses a user expansion only when not allowed`() {
        val row = FakeRow("0|com.app|1|null|10", pkg = "com.app")
        // Default flags: !systemExpanded && !systemChildExpanded, not user-expanded → collapsed.
        assertFalse(row.isExpanded(true))

        row.setUserExpanded(true)
        assertTrue(row.isExpanded(false))

        row.onKeyguard = true
        assertFalse("isExpanded(false) is dishonest on the keyguard", row.isExpanded(false))
        assertTrue("isExpanded(true) is the honest read", row.isExpanded(true))
    }

    @Test
    fun `FK-ISEXPANDED-PUBLIC redaction wins before the keyguard gate`() {
        val row = FakeRow("0|com.app|1|null|10", pkg = "com.app")
        row.setUserExpanded(true)
        assertTrue(row.isExpanded(true))

        row.shouldShowPublic = true
        assertFalse(row.isExpanded(true))
        assertFalse(row.isExpanded(false))
    }

    @Test
    fun `FK-SETUSEREXPANDED single row records the user's choice`() {
        val row = FakeRow("0|com.app|1|null|10", pkg = "com.app")
        assertFalse(row.isExpanded(true))

        row.setUserExpanded(true)
        assertTrue(row.hasUserChangedExpansion)
        assertTrue(row.userExpanded)
        assertTrue(row.isExpanded(true))

        row.setUserExpanded(false)
        assertTrue("mHasUserChangedExpansion is sticky", row.hasUserChangedExpansion)
        assertFalse(row.userExpanded)
        assertFalse(row.isExpanded(true))
    }

    @Test
    fun `FK-SETUSEREXPANDED-GROUP routes to the manager without touching row flags`() {
        val fixture = GroupFixture()
        val row = summaryRow(fixture)

        row.setUserExpanded(true, true)
        assertTrue(fixture.manager.isGroupExpanded(fixture.summary))
        assertFalse("group branch returns before the single writes", row.hasUserChangedExpansion)
        assertFalse(row.userExpanded)

        row.setUserExpanded(false, true)
        assertFalse(fixture.manager.isGroupExpanded(fixture.summary))

        // Live ROW:3355-3356 delegates to (z, false), so the one-arg form is the single path.
        row.setUserExpanded(true)
        assertFalse("one-arg form never takes the group branch", fixture.manager.isGroupExpanded(fixture.summary))
        assertTrue(row.hasUserChangedExpansion)
        assertTrue(row.userExpanded)
    }

    @Test
    fun `FK-ARROW-GROUP toggles the group and reports the new state`() {
        val fixture = GroupFixture()
        val presenter = FakePresenter(FakeHeadsUpManager())
        val row = summaryRow(fixture, presenter)

        assertTrue(row.arrowClick())
        assertTrue(fixture.manager.isGroupExpanded(fixture.summary))
        assertEquals(listOf(fixture.summary.key to true), presenter.calls)

        assertTrue(row.arrowClick())
        assertFalse(fixture.manager.isGroupExpanded(fixture.summary))
        assertEquals(listOf(fixture.summary.key to true, fixture.summary.key to false), presenter.calls)
    }

    @Test
    fun `FK-ARROW-PINNED toggles expandedWhenPinned and reports it`() {
        val presenter = FakePresenter(FakeHeadsUpManager())
        val row = FakeRow("0|com.app|1|null|10", pkg = "com.app", presenter = presenter)
        row.setPinnedStatus(FakePinnedStatus.PinnedByUser)
        assertFalse(row.expandedWhenPinned)

        assertTrue(row.arrowClick())
        assertTrue(row.expandedWhenPinned)
        assertEquals(listOf("0|com.app|1|null|10" to true), presenter.calls)

        assertTrue(row.arrowClick())
        assertFalse(row.expandedWhenPinned)
        assertEquals("0|com.app|1|null|10" to false, presenter.calls.last())
    }

    @Test
    fun `FK-ARROW-UNPINNED inverts isExpanded(false) through setUserExpanded`() {
        val presenter = FakePresenter(FakeHeadsUpManager())
        val row = FakeRow("0|com.app|1|null|10", pkg = "com.app", presenter = presenter)

        assertTrue(row.arrowClick())
        assertTrue(row.userExpanded)
        assertTrue(row.hasUserChangedExpansion)
        assertEquals(listOf("0|com.app|1|null|10" to true), presenter.calls)

        assertTrue(row.arrowClick())
        assertFalse(row.userExpanded)
        assertEquals("0|com.app|1|null|10" to false, presenter.calls.last())
    }

    @Test
    fun `FK-PIN-RESET pinning clears expandedWhenPinned`() {
        val row = FakeRow("0|com.app|1|null|10", pkg = "com.app")
        row.expandedWhenPinned = true

        row.setPinnedStatus(FakePinnedStatus.PinnedBySystem)
        assertTrue(row.isPinned)
        assertFalse(row.expandedWhenPinned)
        assertFalse("pinning does not expand the row", row.userExpanded)
    }

    @Test
    fun `FK-UNPIN-RESTORE unpinning a pinned-expanded row writes a user expansion`() {
        val row = FakeRow("0|com.app|1|null|10", pkg = "com.app")
        row.setPinnedStatus(FakePinnedStatus.PinnedByUser)
        assertFalse(row.expandedWhenPinned)

        row.expandedWhenPinned = true
        row.setPinnedStatus(FakePinnedStatus.NotPinned)
        assertFalse(row.isPinned)
        assertTrue(row.userExpanded)
        assertTrue(row.hasUserChangedExpansion)

        val untouched = FakeRow("0|com.app|2|null|10", pkg = "com.app")
        untouched.setPinnedStatus(FakePinnedStatus.PinnedByUser)
        untouched.setPinnedStatus(FakePinnedStatus.NotPinned)
        assertFalse("no pinned expansion to restore", untouched.userExpanded)
    }

    @Test
    fun `FK-PINNED-HEIGHT picks expanded, collapsed-or-heads-up, or heads-up`() {
        val row = FakeRow("0|com.app|1|null|10", pkg = "com.app").apply {
            collapsedHeight = 600
            headsUpHeight = 300
            expandHeight = 500
        }

        row.expandedWhenPinned = true
        assertEquals(500, row.getPinnedHeadsUpHeight(true))
        assertEquals(500, row.getPinnedHeadsUpHeight(false))

        row.expandedWhenPinned = false
        assertEquals("z=true keeps the collapsed height when it is taller", 600, row.getPinnedHeadsUpHeight(true))
        assertEquals("z=false is the heads-up height alone", 300, row.getPinnedHeadsUpHeight(false))
    }

    @Test
    fun `FK-SHOWING-EXPANDED pinned reads the pinned flag, unpinned reads isExpanded`() {
        val row = FakeRow("0|com.app|1|null|10", pkg = "com.app")
        row.setUserExpanded(true)
        assertTrue(row.isShowingExpanded())

        row.setPinnedStatus(FakePinnedStatus.PinnedByUser)
        assertFalse("pin resets expandedWhenPinned", row.isShowingExpanded())

        row.expandedWhenPinned = true
        assertTrue(row.isShowingExpanded())

        row.enableNonGroupedNotificationExpand = false
        assertFalse(row.isShowingExpanded())
    }

    @Test
    fun `FK-HUD-SETEXPANDED expanded cancels auto-removal`() {
        val hud = FakeHeadsUpManager()
        val entry = FakeEntry("0|com.app|1|null|10")

        assertFalse("unknown entry is refused", hud.setExpanded(entry, true))

        hud.showNotification(entry)
        assertTrue(hud.setExpanded(entry, true))
        assertTrue(hud.isExpanded(entry.key))
        assertTrue("setExpanded(true) cancels the removal timer", hud.isAutoRemovalCancelled(entry.key))
        assertNull("a cancelled banner is not auto-removed", hud.autoRemove())

        assertTrue(hud.setExpanded(entry, false))
        assertFalse(hud.isAutoRemovalCancelled(entry.key))
        assertEquals(entry.key, hud.autoRemove())
        assertFalse(hud.contains(entry.key))
    }

    @Test
    fun `FK-GROUP-SET expansion is stored on the summary and collapses on request`() {
        val fixture = GroupFixture()

        fixture.manager.setGroupExpanded(fixture.child, true)
        assertTrue(fixture.manager.isGroupExpanded(fixture.child))
        assertTrue(fixture.manager.isGroupExpanded(fixture.summary))
        assertEquals(setOf(fixture.summary), fixture.manager.expandedGroups)

        fixture.manager.setGroupExpanded(fixture.child, false)
        assertFalse(fixture.manager.isGroupExpanded(fixture.child))
        assertTrue(fixture.manager.expandedGroups.isEmpty())
    }

    @Test
    fun `FK-GROUP-COLLAPSE clears every open group and refuses a summary-less expand`() {
        val first = GroupFixture()
        val secondManager = FakeGroupManager()
        val secondSummary = FakeEntry(
            key = "0|com.other|g:dm",
            summaryKey = "0|com.other|g:dm",
            isSummary = true,
        )
        secondManager.registerSummary(secondSummary)

        first.manager.setGroupExpanded(first.summary, true)
        secondManager.setGroupExpanded(secondSummary, true)
        assertTrue(first.manager.isGroupExpanded(first.summary))
        assertTrue(secondManager.isGroupExpanded(secondSummary))

        first.manager.collapseGroups()
        secondManager.collapseGroups()
        assertFalse(first.manager.isGroupExpanded(first.summary))
        assertFalse(secondManager.isGroupExpanded(secondSummary))

        val orphan = FakeEntry("0|com.app|g:orphan")
        first.manager.setGroupExpanded(orphan, true)
        assertFalse("no attached summary means no group", first.manager.isGroupExpanded(orphan))
        assertTrue(first.manager.expandedGroups.isEmpty())
    }

    @Test
    fun `FK-HEADSUP setHeadsUp writes the row and its content`() {
        val row = FakeRow("0|com.app|1|null|10", pkg = "com.app")

        row.setHeadsUp(true)
        assertTrue(row.isHeadsUp)
        assertTrue(row.contentHeadsUp)

        row.setHeadsUp(false)
        assertFalse(row.isHeadsUp)
        assertFalse(row.contentHeadsUp)
    }
}
