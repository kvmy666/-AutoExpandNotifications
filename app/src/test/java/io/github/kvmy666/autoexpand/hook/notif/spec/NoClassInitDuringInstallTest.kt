package io.github.kvmy666.autoexpand.hook.notif.spec

import io.github.kvmy666.autoexpand.hook.notif.systemui.Capabilities
import io.github.kvmy666.autoexpand.hook.notif.systemui.RootEntryState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Install-time capability resolution must not initialize `GroupEntry`.
 *
 * Reading `GroupEntry.ROOT_ENTRY` during install ran `<clinit>` before SystemUI's Dependency
 * graph existed, throwing `ExceptionInInitializerError` and poisoning the class for the later
 * `ShadeListBuilder` call. The fix resolves the field lazily, after the process context is ready.
 */
class NoClassInitDuringInstallTest {

    private companion object {
        const val GROUP_ENTRY =
            "com.android.systemui.statusbar.notification.collection.GroupEntry"
    }

    /** Returns the fake [GroupEntry] for its FQN and delegates every other name. */
    private class FakeGroupEntryLoader(
        private val fake: Class<*>,
        parent: ClassLoader,
    ) : ClassLoader(parent) {
        override fun loadClass(name: String, resolve: Boolean): Class<*> =
            if (name == GROUP_ENTRY) fake else super.loadClass(name, resolve)
    }

    @Test
    fun `install does not initialise GroupEntry and the lazy read is the only attempt`() {
        val core = NoClassInitDuringInstallTest::class.java.classLoader!!
        // `initialize = false`: load the fake without running its throwing initializer.
        val fake = Class.forName(GROUP_ENTRY, false, core)
        val loader = FakeGroupEntryLoader(fake, core)
        InitProbe.ran = false

        val caps = Capabilities.buildForTest(loader)

        assertFalse("install must not run GroupEntry.<clinit>", InitProbe.ran)
        assertEquals(RootEntryState.DEFERRED, caps.rootEntry.state)
        assertTrue(
            "rootEntry is optional and must never be a required-missing failure",
            caps.missingRequired().none { it.name == "rootEntry" },
        )

        val resolved = caps.rootEntry.resolve()

        assertNull("the throwing <clinit> must degrade to null", resolved)
        assertEquals(RootEntryState.UNAVAILABLE, caps.rootEntry.state)
        assertTrue("the lazy read is the one that initialises GroupEntry", InitProbe.ran)

        // Idempotent: a second call neither re-reads nor re-initialises and never throws.
        assertNull(caps.rootEntry.resolve())
        assertEquals(RootEntryState.UNAVAILABLE, caps.rootEntry.state)
    }
}
