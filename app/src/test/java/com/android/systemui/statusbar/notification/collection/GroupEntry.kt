package com.android.systemui.statusbar.notification.collection

import io.github.kvmy666.autoexpand.hook.notif.spec.InitProbe

/**
 * Stand-in for SystemUI's `GroupEntry` on the JVM test classpath.
 *
 * The real class initializes SystemUI's dependency graph in `<clinit>`; reading `ROOT_ENTRY`
 * before that graph exists poisons the class. This fake reproduces the trap: any code that
 * touches the class (including a static field read) records the attempt and throws.
 */
class GroupEntry {
    companion object {
        @JvmField
        val ROOT_ENTRY: Any? = run {
            InitProbe.ran = true
            throw IllegalStateException("GroupEntry <clinit> must be lazy")
        }
    }
}
