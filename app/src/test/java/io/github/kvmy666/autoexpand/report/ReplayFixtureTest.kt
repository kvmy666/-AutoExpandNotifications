package io.github.kvmy666.autoexpand.report

import io.github.kvmy666.autoexpand.hook.notif.diag.DiagKey
import io.github.kvmy666.autoexpand.selftest.LogSlice
import io.github.kvmy666.autoexpand.selftest.ModuleLog
import io.github.kvmy666.autoexpand.selftest.PostedNotification
import io.github.kvmy666.autoexpand.selftest.SelfTestId
import io.github.kvmy666.autoexpand.selftest.SelfTestVerdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Replays sanitized fixtures derived from the PM's device captures.
 *
 * Only package names and notification ids are kept; the dump stores `package#hash` and the
 * fixture's `@hash@` placeholder is expanded from the same key, so the real tag/uid never appears.
 */
class ReplayFixtureTest {

    private data class Fixture(
        val headers: Map<String, String>,
        val dumpBefore: String,
        val dumpAfter: String,
        val log: String,
    )

    @Test
    fun hudSinglePassReplay() = check("hud-single-pass.txt", SelfTestId.HUD_SINGLE)

    @Test
    fun hudSingleNoArrowReplay() = check("hud-single-no-arrow.txt", SelfTestId.HUD_SINGLE)

    @Test
    fun shadeSinglePassReplay() = check("shade-single-pass.txt", SelfTestId.SHADE_SINGLE)

    @Test
    fun staleFreshPassReplay() = check("stale-fresh-pass.txt", SelfTestId.HUD_STALE_FRESH)

    @Test
    fun hudUpdateHeadSupPassReplay() = check("hud-update-headsup-pass.txt", SelfTestId.HUD_UPDATE)

    @Test
    fun hudUpdateHeadSupCollapsedFailReplay() =
        check("hud-update-headsup-collapsed-fail.txt", SelfTestId.HUD_UPDATE)

    private fun check(name: String, expectedId: SelfTestId) {
        val fixture = load(name)
        val keys = fixture.headers.getValue("keys").split(',').map { it.trim() }
        val primary = fixture.headers["primary"].orEmpty().split(',')
            .map { it.trim() }.filter { it.isNotEmpty() }
        val summary = fixture.headers["summary"]?.takeIf { it.isNotBlank() }
        val afterText = expand(fixture.dumpAfter, keys)
            .takeIf { it.isNotBlank() }
        val beforeText = expand(fixture.dumpBefore, keys)
            .takeIf { it.isNotBlank() }
        val after = afterText?.let { DiagParser.parse(it).snapshot }
        val before = beforeText?.let { DiagParser.parse(it).snapshot }
        val parsedLog = ModuleLog.parse(fixture.log)
        val logs = if (parsedLog.isEmpty()) LogSlice(false, "no-log")
        else LogSlice(true, "", parsedLog)

        val scenario = SelfTestId.entries.first { it.wire == fixture.headers.getValue("scenario") }
        assertEquals(expectedId, scenario)

        val result = SelfTestVerdict.judge(
            scenario,
            PostedNotification(keys, if (primary.isEmpty()) keys else primary, summary),
            before,
            after,
            logs,
        )
        val expected = SelfTestStatus.valueOf(fixture.headers.getValue("expect"))
        assertNotNull("fixture $name did not parse a dump", after)
        assertEquals("fixture $name: ${result.reason}", expected, result.status)
        val contains = fixture.headers["contains"]
        if (contains != null) assertTrue("fixture $name reason=${result.reason}",
            result.reason.contains(contains))
    }

    private fun expand(text: String, keys: List<String>): String {
        var out = text
        if (keys.isNotEmpty()) out = out.replace("@hash@", DiagKey.hashOf(keys[0]))
        if (keys.size > 1) {
            out = out.replace("@stale@", DiagKey.hashOf(keys[0]))
            out = out.replace("@fresh@", DiagKey.hashOf(keys[1]))
        }
        return out
    }

    private fun load(name: String): Fixture {
        val text = javaClass.getResourceAsStream("/replay/$name")
            ?.bufferedReader()?.use { it.readText() }
            ?: error("fixture $name missing")
        val headers = LinkedHashMap<String, String>()
        val sections = LinkedHashMap<String, StringBuilder>()
        var section = ""
        for (line in text.lineSequence()) {
            when {
                line.startsWith("# ") -> {
                    val body = line.removePrefix("# ")
                    val at = body.indexOf('=')
                    if (at > 0) headers[body.substring(0, at)] = body.substring(at + 1)
                }
                line.startsWith("[") && line.endsWith("]") -> {
                    section = line.removePrefix("[").removeSuffix("]")
                    sections.getOrPut(section) { StringBuilder() }
                }
                else -> sections[section]?.appendLine(line)
            }
        }
        return Fixture(
            headers = headers,
            dumpBefore = sections["dump-before"]?.toString().orEmpty(),
            dumpAfter = sections["dump-after"]?.toString().orEmpty(),
            log = sections["log"]?.toString().orEmpty(),
        )
    }
}
