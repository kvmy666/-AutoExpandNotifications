package io.github.kvmy666.autoexpand.selftest

import io.github.kvmy666.autoexpand.report.SelfTestStatus

/** One kind of notification the runner posts. Kept as data, not UI text. */
enum class NotifyKind {
    BIG_TEXT,
    UPDATE_SAME_KEY,
    GROUP_SUMMARY_FIRST,
    GROUP_CHILD_FIRST,
    STALE_THEN_FRESH,
    WHEN_ZERO,
    CANCEL_DURING_HUD,
    MESSAGING,
    ONGOING,
    CUSTOM_REMOTE_VIEWS,
    SILENT,
    GROUP,
    LOCKED_SINGLE,
}

/**
 * The release-visible self-test catalogue.
 *
 * Every scenario here needs no human gesture. Lock-screen rows are the only exception: they run
 * only when the device is already locked, otherwise they are reported SKIPPED with the reason.
 */
enum class SelfTestId(
    val wire: String,
    val title: String,
    val notify: NotifyKind,
    val waitMs: Long,
    val requiresLocked: Boolean = false,
    val requiresUnlocked: Boolean = true,
) {
    HUD_SINGLE("hud-single", "HUD single expands at 0 ms", NotifyKind.BIG_TEXT, 1_300),
    HUD_UPDATE("hud-update", "HUD update on the same key", NotifyKind.UPDATE_SAME_KEY, 1_800),
    HUD_GROUP_SUMMARY_FIRST("hud-group-summary-first", "HUD group, summary posted first",
        NotifyKind.GROUP_SUMMARY_FIRST, 1_800),
    HUD_GROUP_CHILD_FIRST("hud-group-child-first", "HUD group, children posted first",
        NotifyKind.GROUP_CHILD_FIRST, 1_800),
    HUD_STALE_FRESH("hud-stale-fresh", "Stale sibling then fresh child",
        NotifyKind.STALE_THEN_FRESH, 1_900),
    HUD_WHEN_ZERO("hud-when-zero", "when=0 uses the post time", NotifyKind.WHEN_ZERO, 1_300),
    HUD_CANCEL("hud-cancel", "Cancel during the HUD", NotifyKind.CANCEL_DURING_HUD, 1_700),
    HUD_MESSAGING("hud-messaging", "Messaging HUD", NotifyKind.MESSAGING, 1_300),
    HUD_ONGOING("hud-ongoing", "Ongoing HUD", NotifyKind.ONGOING, 1_300),
    HUD_CUSTOM_VIEW("hud-custom-view", "Custom RemoteViews without an arrow",
        NotifyKind.CUSTOM_REMOTE_VIEWS, 1_300),
    SHADE_SINGLE("shade-single", "Shade single", NotifyKind.SILENT, 1_400),
    // 4.5 s: the A16/17 group summary is attached after its children and the first shade frame;
    // shorter waits sampled the row before the adapter could write the group expansion
    // (`groupnotready`), even though the next session was open.
    SHADE_GROUP("shade-group", "Shade group summary", NotifyKind.GROUP, 4_500),
    LOCKSCREEN_ROW("lockscreen-row", "Lock-screen row", NotifyKind.LOCKED_SINGLE, 1_300,
        requiresLocked = true, requiresUnlocked = false),
}

/** The exact keys the notifier posted, needed to match redacted decisions. */
data class PostedNotification(
    val keys: List<String>,
    val primaryKeys: List<String>,
    val summaryKey: String? = null,
)

data class SelfTestResult(
    val id: SelfTestId,
    val title: String,
    val status: SelfTestStatus,
    val reason: String,
    val evidence: List<String> = emptyList(),
)

/** One parsed module log line; tag is `AENotif` / `AENotifProbe` / `AETest`. */
data class LogLine(val epochMs: Long, val tag: String, val text: String)

data class LogSlice(
    val available: Boolean,
    val reason: String = "",
    val lines: List<LogLine> = emptyList(),
)

fun skipped(id: SelfTestId, reason: String): SelfTestResult =
    SelfTestResult(id, id.title, SelfTestStatus.SKIPPED, reason)

fun failed(id: SelfTestId, reason: String, evidence: List<String> = emptyList()): SelfTestResult =
    SelfTestResult(id, id.title, SelfTestStatus.FAIL, reason, evidence)

fun passed(id: SelfTestId, reason: String, evidence: List<String> = emptyList()): SelfTestResult =
    SelfTestResult(id, id.title, SelfTestStatus.PASS, reason, evidence)
