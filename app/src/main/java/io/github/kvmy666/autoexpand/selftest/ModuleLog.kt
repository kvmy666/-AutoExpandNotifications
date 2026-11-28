package io.github.kvmy666.autoexpand.selftest

import io.github.kvmy666.autoexpand.RootShell

data class LogcatCapture(val ok: Boolean, val reason: String, val lines: List<LogLine>)

/**
 * Bounded root read of the module tags.
 *
 * `logcat -d` is the only source for "what the engine said" outside the dump. The app process is
 * the only caller (SystemUI never spawns a shell); no root means the log section is FAILED with a
 * reason, while verdicts still work from the dump delta.
 */
object ModuleLog {

    private val line = Regex("^\\s*(\\d+(?:\\.\\d+)?)\\s+\\d+\\s+\\d+\\s+[VDIWEF]\\s+(\\S+)\\s*:\\s?(.*)$")

    fun capture(maxLines: Int = 500, timeoutSeconds: Long = 12): LogcatCapture {
        // `-t` bounds the read as well as the result: a full 16 MB buffer must not be buffered
        // in the app process just to keep the last 500 lines.
        val bound = maxLines.coerceIn(1, 2_000)
        val command = "logcat -d -t $bound -v epoch -s AENotif:D AENotifProbe:D AETest:D"
        val result = RootShell.exec(command, timeoutSeconds)
        val parsed = parse(result.output)
        if (!result.ok && parsed.isEmpty()) {
            return LogcatCapture(false, "root-unavailable", emptyList())
        }
        if (parsed.isEmpty()) return LogcatCapture(false, "empty-after-parse", emptyList())
        return LogcatCapture(true, "", parsed.takeLast(maxLines))
    }

    /** Parses `logcat -v epoch` lines; unknown lines (warnings, separators) are ignored. */
    fun parse(text: String): List<LogLine> {
        val out = ArrayList<LogLine>()
        for (raw in text.lineSequence()) {
            val match = line.find(raw) ?: continue
            val seconds = match.groupValues[1].toDoubleOrNull() ?: continue
            out += LogLine((seconds * 1000).toLong(), match.groupValues[2], match.groupValues[3])
        }
        return out
    }

    fun slice(lines: List<LogLine>, fromMs: Long, toMs: Long, maxLines: Int = 80): LogSlice {
        val subset = lines.filter { it.epochMs in fromMs..toMs }.takeLast(maxLines)
        return LogSlice(available = true, lines = subset)
    }

    fun unavailable(reason: String) = LogSlice(available = false, reason = reason)
}
