package io.github.kvmy666.autoexpand.hook

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SafeHooksTest {

    private val messages = mutableListOf<String>()

    @Before
    fun setUp() {
        SafeHooks.resetForTest()
        messages.clear()
        SafeHooks.testSink = { message, _ -> messages.add(message) }
    }

    @After
    fun tearDown() {
        SafeHooks.resetForTest()
    }

    @Test
    fun `a throwing body logs once per name phase and exception class`() {
        try {
            SafeHooks.run("Test.hook", "before") { throw IllegalStateException("boom") }
            SafeHooks.run("Test.hook", "before") { throw IllegalStateException("boom") }

            assertEquals(1, messages.size)
            assertTrue(messages[0].contains("Test.hook"))
            assertTrue(messages[0].contains("before"))

            SafeHooks.run("Test.hook", "after") { throw IllegalStateException("boom") }
            assertEquals(2, messages.size)
            assertTrue(messages[1].contains("Test.hook"))
            assertTrue(messages[1].contains("after"))

            SafeHooks.run("Test.other", "before") { throw IllegalStateException("boom") }
            assertEquals(3, messages.size)
            assertTrue(messages[2].contains("Test.other"))
        } finally {
            SafeHooks.resetForTest()
        }
    }

    @Test
    fun `a throwing install returns false and logs the install phase`() {
        try {
            val installed = SafeHooks.install("Test.install") {
                throw IllegalStateException("boom")
            }

            assertFalse(installed)
            assertEquals(1, messages.size)
            assertTrue(messages[0].contains("Test.install"))
            assertTrue(messages[0].contains("install"))
        } finally {
            SafeHooks.resetForTest()
        }
    }
}
