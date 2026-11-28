package io.github.kvmy666.autoexpand.hook.notif.spec

import io.github.kvmy666.autoexpand.hook.notif.systemui.HudWriteScope
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** [HudWriteScope] is false outside, true while nested, and restored after a throwing block. */
class HudWriteScopeTest {

    @Test
    fun `scope is false outside, nested inside, and restored after a throw`() {
        assertFalse("not suppressed outside", HudWriteScope.isSuppressed())

        HudWriteScope.suppressPresenter {
            assertTrue("suppressed inside", HudWriteScope.isSuppressed())

            HudWriteScope.suppressPresenter {
                assertTrue("suppressed inside the nested scope", HudWriteScope.isSuppressed())
            }

            assertTrue("the outer scope survives the inner one", HudWriteScope.isSuppressed())
        }

        assertFalse("restored after the outer block", HudWriteScope.isSuppressed())

        try {
            HudWriteScope.suppressPresenter {
                assertTrue("suppressed inside the throwing block", HudWriteScope.isSuppressed())
                throw IllegalStateException("boom")
            }
        } catch (_: IllegalStateException) {
            // Expected: the finally in suppressPresenter must still restore depth 0.
        }

        assertFalse("restored after a throwing block", HudWriteScope.isSuppressed())
    }
}
