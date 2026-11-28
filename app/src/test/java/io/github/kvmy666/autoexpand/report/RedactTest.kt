package io.github.kvmy666.autoexpand.report

import io.github.kvmy666.autoexpand.hook.notif.diag.DiagKey
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RedactTest {

    private val key = "0|com.whatsapp|1|+p0+account-token+that+is+private=|10385"

    @Test
    fun keysBecomePackageAndHash() {
        val out = Redact.apply("shade isSystemExpanded=true key=$key")
        assertFalse(out.contains(key))
        assertTrue(out.contains("com.whatsapp#" + DiagKey.hashOf(key)))
    }

    @Test
    fun internalAndSecondaryUserKeysAreRedacted() {
        val internalKey = "-2|com.android.systemui|1|null|0"
        val secondaryUser = "10|com.whatsapp|1|null|1010385"
        val out = Redact.apply("key=$internalKey other=$secondaryUser")
        assertFalse(out.contains(internalKey))
        assertFalse(out.contains(secondaryUser))
        assertTrue(out.contains("com.android.systemui#"))
        assertTrue(out.contains("com.whatsapp#"))
    }

    @Test
    fun emailsPhonesSerialsAndSsidsAreRemoved() {
        val input = "email=user@example.com phone +966 55 123 4567 local 0551234567 " +
            "imei 35678901234567 ssid=HomeNetwork account=abc123 text=private message"
        val out = Redact.apply(input)
        assertFalse(out.contains("user@example.com"))
        assertFalse(out.contains("+966"))
        assertFalse(out.contains("0551234567"))
        assertFalse(out.contains("35678901234567"))
        assertFalse(out.contains("HomeNetwork"))
        assertFalse(out.contains("abc123"))
        assertFalse(out.contains("private message"))
        assertTrue(out.contains("[email]"))
        assertTrue(out.contains("[phone]"))
        assertTrue(out.contains("[serial]"))
    }

    @Test
    fun botTokenShapeIsRemoved() {
        val token = "123456789:" + "A".repeat(35)
        val out = Redact.apply("token=$token")
        assertFalse(out.contains(token))
        assertTrue(out.contains("[token]"))
    }

    @Test
    fun normalDiagnosticTextSurvives() {
        val out = Redact.apply("caps arrowField=1 family=oplus pid=1234")
        assertTrue(out.contains("caps arrowField=1 family=oplus pid=1234"))
    }

    @Test
    fun boundedCutsLinesAndChars() {
        val text = (1..600).joinToString("\n") { "line$it" }
        val out = Redact.bounded(text, maxLines = 10)
        assertTrue(out.lines().size <= 10)
        assertTrue(Redact.bounded("x".repeat(50), maxChars = 20).length == 20)
    }
}
