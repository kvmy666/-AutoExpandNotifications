package io.github.kvmy666.autoexpand.hook.notif.spec

import io.github.kvmy666.autoexpand.hook.notif.fake.FakeHeadsUpManager
import io.github.kvmy666.autoexpand.hook.notif.fake.FakePinnedStatus
import io.github.kvmy666.autoexpand.hook.notif.fake.FakePresenter
import io.github.kvmy666.autoexpand.hook.notif.fake.FakeRow
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A real user tap runs outside [HudWriteScope], so the presenter call is **not** dropped and
 * `HeadsUpManagerImpl.setExpanded(true)` cancels auto-removal — the banner stays pinned.
 */
class UserTapStillPinsTest {

    private val key = "0|pkg|1|null|1"

    @Test
    fun `a user tap reaches the presenter and pins the banner`() {
        val headsUp = FakeHeadsUpManager()
        val presenter = FakePresenter(headsUp)
        val row = FakeRow(key = key, pkg = "pkg", presenter = presenter)

        headsUp.showNotification(row.entry)
        row.setPinnedStatus(FakePinnedStatus.PinnedBySystem)

        row.arrowClick(suppressPresenter = false)

        assertTrue(
            "the presenter saw the tap",
            presenter.calls.contains(key to true),
        )
        assertTrue(
            "the heads-up manager was told to expand",
            headsUp.expandCalls.contains(key to true),
        )
        assertTrue(
            "the user's tap cancels auto-removal",
            headsUp.isAutoRemovalCancelled(key),
        )
        assertTrue("the banner is expanded", row.isShowingExpanded())
    }
}
