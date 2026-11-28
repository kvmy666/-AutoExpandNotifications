package io.github.kvmy666.autoexpand.hook.notif

/**
 * The SystemUI classes the module hooks, as candidate lists.
 *
 * The AOSP name is always first. Every other name was verified by decompiling a shipped APK; a
 * class is used when it is present, not because a brand string says so. A ROM whose row class is
 * renamed is handled by [DexKitBackend] searching for classes whose name still contains
 * `ExpandableNotificationRow`; a fully renamed class stays unsupported and reports the missing
 * capability in the adapter's `caps` line instead of being hooked blindly.
 */
object HookTargets {

    private const val ROW_PKG = "com.android.systemui.statusbar.notification.row"
    private const val PHONE_PKG = "com.android.systemui.statusbar.phone"
    private const val HU_PKG = "com.android.systemui.statusbar.notification.headsup"
    private const val COLL_PKG = "com.android.systemui.statusbar.notification.collection"

    // ── required core ────────────────────────────────────────────────────────

    /** The row view. Parent of everything the shade engine writes. */
    fun row(classLoader: ClassLoader): Class<*>? =
        HookTargetResolver.findClass(classLoader, "row", listOf("$ROW_PKG.ExpandableNotificationRow"))

    /** The row's contracted/expanded heads-up content; decides which layout is visible. */
    fun contentView(classLoader: ClassLoader): Class<*>? =
        HookTargetResolver.findClass(classLoader, "contentView",
            listOf("$ROW_PKG.NotificationContentView"))

    /**
     * Every class that declares `addNotification(ExpandableNotificationRow, int)`.
     *
     * Measured on `CPH2747_16.0.9.400` (`dbe67fd3…SystemUI.apk`):
     *  - the base is `com.android.systemui.statusbar.notification.stack.NotificationChildrenContainer`;
     *  - OxygenOS ships `com.oplus.systemui.notification.row.oplusgroup.OplusNotificationChildrenContainer`,
     *    a final subclass that **overrides** `addNotification`. Hooking only the base would miss
     *    every call dispatched to the subclass, which is the one the shade actually uses here.
     *
     * The pre-stack AOSP location is kept for old ROMs. Every name is tried by presence; a missing
     * class is skipped, never treated as a different brand. Duplicate entries are dropped.
     */
    fun childrenContainers(classLoader: ClassLoader): List<Class<*>> {
        val names = listOf(
            "com.android.systemui.statusbar.notification.stack.NotificationChildrenContainer",
            "com.android.systemui.statusbar.NotificationChildrenContainer",
            "com.oplus.systemui.notification.row.oplusgroup.OplusNotificationChildrenContainer",
        )
        return names.mapNotNull { name -> HookTargetResolver.load(classLoader, name) }.distinct()
    }

    // ── heads-up ─────────────────────────────────────────────────────────────

    fun headsUpManager(classLoader: ClassLoader): Class<*>? =
        HookTargetResolver.findClass(classLoader, "headsUpManager", listOf("$HU_PKG.HeadsUpManagerImpl"))

    fun presenter(classLoader: ClassLoader): Class<*>? =
        HookTargetResolver.findClass(classLoader, "presenter",
            listOf("$PHONE_PKG.StatusBarNotificationPresenter"))

    fun activityStarter(classLoader: ClassLoader): Class<*>? =
        HookTargetResolver.findClass(classLoader, "activityStarter",
            listOf("$PHONE_PKG.StatusBarNotificationActivityStarter"))

    // ── optional ─────────────────────────────────────────────────────────────

    fun groupExpansionManager(classLoader: ClassLoader): Class<*>? =
        HookTargetResolver.findClass(classLoader, "groupExpansion",
            listOf("$COLL_PKG.render.GroupExpansionManagerImpl"))

    /** Framework class, not SystemUI — present on every ROM. */
    fun messagingText(classLoader: ClassLoader): Class<*>? =
        HookTargetResolver.load(classLoader, "com.android.internal.widget.MessagingTextMessage")

    /** OxygenOS-only swipe handler; tried by presence, absent elsewhere without a brand gate. */
    fun oplusTouchHelper(classLoader: ClassLoader): Class<*>? =
        HookTargetResolver.load(
            classLoader,
            "com.oplus.systemui.notification.headsup.windowframe.OplusHeadsUpTouchHelper",
        )
}
