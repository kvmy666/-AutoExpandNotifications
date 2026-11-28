package io.github.kvmy666.autoexpand.hook.notif.fake

/**
 * `StatusBarNotificationPresenter.onExpandClicked`.
 *
 * Live source:
 * `/tmp/kilo/sysui-live-jadx/sources/com/android/systemui/statusbar/phone/StatusBarNotificationPresenter.java`
 *  - PRES:136 `public final void onExpandClicked(NotificationEntry notificationEntry, boolean z) {`
 *  - PRES:137 `this.mHeadsUpManager.setExpanded(notificationEntry, z);`
 *
 * The real method also wakes the device and may open the locked shade; those side effects are
 * deliberately not modelled. What matters for the row's state machine is that the arrow's
 * final call reaches the heads-up manager with the new expansion state.
 */
class FakePresenter(private val headsUpManager: FakeHeadsUpManager) {

    val calls = mutableListOf<Pair<String, Boolean>>()

    fun onExpandClicked(entry: FakeEntry, z: Boolean) {
        calls += entry.key to z
        headsUpManager.setExpanded(entry, z)
    }
}
