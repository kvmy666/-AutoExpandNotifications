package io.github.kvmy666.autoexpand.report

import io.github.kvmy666.autoexpand.hook.notif.diag.DiagKey

/**
 * Redaction by construction.
 *
 * Every text section of a report goes through this object. Keys are reduced to `package#hash`
 * before anything else (a notification tag can itself contain an account token). Then bot-token
 * shapes, e-mail, phone, IMEI/serial, SSID and account/text fields are replaced with a marker. The
 * collected data is already module-tag only, so no message body should ever reach here — the
 * `text/body/message` rule is a second line of defence.
 */
object Redact {

    // SBN keys start with a userId (`0|`, `10|`) or SystemUI's internal `-2|`; match any of them
    // when the token starts after `=` or whitespace, never inside a longer number.
    private val key = Regex("(?<![\\w|-])-?\\d+\\|[^\\s]+")
    private val botToken = Regex("\\b\\d{8,10}:[A-Za-z0-9_-]{35}\\b")
    private val email = Regex("\\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}\\b")
    private val phoneIntl = Regex("\\+\\d{1,3}[\\s-]?\\d{2,4}[\\s-]?\\d{3,4}[\\s-]?\\d{3,4}")
    private val phoneLocal = Regex("\\b0\\d{2}[\\s-]?\\d{3}[\\s-]?\\d{4}\\b")
    private val phoneLong = Regex("\\b0\\d{9,10}\\b")
    private val serial = Regex("\\b\\d{14,17}\\b")
    private val field = Regex(
        "(?i)\\b(ssid|wifi|account|email|serial|imei|chat_id|sender|contact|title|text|body|message)" +
            "\\s*[=:]\\s*[^\\s,;]+"
    )

    fun apply(text: String): String {
        if (text.isEmpty()) return text
        var out = text
        out = key.replace(out) { match -> DiagKey.redact(match.value) }
        out = botToken.replace(out, "[token]")
        out = email.replace(out, "[email]")
        out = phoneIntl.replace(out, "[phone]")
        out = phoneLocal.replace(out, "[phone]")
        out = phoneLong.replace(out, "[phone]")
        out = serial.replace(out, "[serial]")
        out = field.replace(out) { match ->
            val value = match.value.substringAfter('=').substringAfter(':').trim()
            if (value.startsWith("[")) match.value else match.groupValues[1] + "=[redacted]"
        }
        return out
    }

    /** A report section may carry at most [maxLines] lines and [maxChars] characters. */
    fun bounded(text: String, maxLines: Int = 400, maxChars: Int = 200_000): String {
        val lines = text.lineSequence().take(maxLines).joinToString("\n")
        return if (lines.length <= maxChars) lines else lines.take(maxChars)
    }
}
