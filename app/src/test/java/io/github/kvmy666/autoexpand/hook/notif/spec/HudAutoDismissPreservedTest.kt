package io.github.kvmy666.autoexpand.hook.notif.spec

import io.github.kvmy666.autoexpand.hook.notif.fake.FakeHeadsUpManager
import io.github.kvmy666.autoexpand.hook.notif.fake.FakePinnedStatus
import io.github.kvmy666.autoexpand.hook.notif.fake.FakePresenter
import io.github.kvmy666.autoexpand.hook.notif.fake.FakeRow
import io.github.kvmy666.autoexpand.hook.notif.systemui.HudWriteScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Our pin-time arrow write must expand the banner **without** cancelling its auto-dismiss.
 *
 * `HudWriteScope.suppressPresenter` drops the presenter call at depth > 0 (the same flag the
 * production presenter hook reads), so the row still performs its own pinned expansion while
 * `HeadsUpManagerImpl.setExpanded(true)` — the call that cancels the removal timer — never runs.
 */
class HudAutoDismissPreservedTest {

    private val key = "0|pkg|1|null|1"

    @Test
    fun `scoped pin write expands the banner but keeps auto-removal armed`() {
        val headsUp = FakeHeadsUpManager()
        val presenter = FakePresenter(headsUp)
        val row = FakeRow(key = key, pkg = "pkg", presenter = presenter)

        headsUp.showNotification(row.entry)
        row.setPinnedStatus(FakePinnedStatus.PinnedBySystem)

        HudWriteScope.suppressPresenter { row.arrowClick(suppressPresenter = false) }

        assertTrue("the pin-time write expands the banner", row.expandedWhenPinned)
        assertTrue("the row reports itself expanded", row.isShowingExpanded())
        assertTrue("the presenter call was suppressed", headsUp.expandCalls.isEmpty())
        assertFalse(
            "auto-removal is NOT cancelled",
            headsUp.isAutoRemovalCancelled(key),
        )
        assertTrue("the row relaid out", row.heightNotificationCount > 0)

        assertTrue("the banner stays expanded for its whole life", row.isShowingExpanded())
        assertEquals(
            "the default timer removes the banner",
            key, headsUp.autoRemove(),
        )
    }
}
