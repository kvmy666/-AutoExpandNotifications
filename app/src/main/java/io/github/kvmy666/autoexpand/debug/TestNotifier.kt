package io.github.kvmy666.autoexpand.debug

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.Person

/**
 * Debug-only test-notification sender.
 *
 * Exists so the notification expand engine can be exercised deterministically instead of
 * waiting for a real message to arrive. Every shape that the engine treats differently has
 * its own entry: single vs group summary, messaging vs big-text, heads-up vs shade-only.
 *
 * [Kind.AutoGroupFlood] is the one that answers "did this ROM stop grouping?" — AOSP
 * auto-bundles the 4th+ notification from one app even when the app sets no group key, so
 * posting five singles and watching whether a summary row appears is a direct read on the
 * platform's grouping behaviour.
 *
 * The delay parameter matters more than it looks: lock-screen behaviour can only be tested
 * with a notification that arrives *after* the screen is locked, so the sender has to be
 * able to fire while the app is in the background.
 *
 * Every post emits exactly one line under the `AETest` tag:
 *
 * ```
 * AETest post kind=<Kind> key=0|io.github.kvmy666.autoexpand|<id>|<tag|null>|<uid> t=<uptimeMs>
 * ```
 *
 * The key is the canonical `StatusBarNotification` key the engine will log, built from the
 * id/tag used for the post — so a scenario runner can correlate "what I fired" with "what
 * SystemUI reconciled" without parsing human-readable notification text.
 */
object TestNotifier {

    const val CHANNEL_HIGH = "ae_test_high"
    const val CHANNEL_LOW  = "ae_test_low"

    private const val TAG = "AETest"
    private const val PKG = "io.github.kvmy666.autoexpand"
    private const val GROUP_KEY = "io.github.kvmy666.autoexpand.TEST_GROUP"

    /** 1001/1002 belong to the Snapper and Zones foreground services — start well clear. */
    private const val ID_BASE = 2000
    private var nextId = ID_BASE

    /**
     * Delay between the first and the updated post of [Kind.UpdateDuringHud]. Documented
     * here and in the scenario README: long enough to land while the banner is on screen,
     * short enough to stay inside the stock heads-up timeout.
     */
    private const val UPDATE_DELAY_MS = 500L

    /** Delay before [Kind.CancelDuringHud] removes its own notification. */
    private const val CANCEL_DELAY_MS = 700L

    private val handler = Handler(Looper.getMainLooper())

    /** Tags/ids posted since the last [cancelAll], so tagged posts can be removed too. */
    private val posted = ArrayList<Pair<String?, Int>>()
    private val postedLock = Any()

    enum class Kind(val label: String, val description: String) {
        BigText(
            "Big text",
            "Single notification with a long collapsible body"
        ),
        Messaging(
            "Messaging style",
            "MessagingStyle, like a chat app — the common real-world case"
        ),
        Inbox(
            "Inbox style",
            "InboxStyle with five lines"
        ),
        LongText(
            "Very long text",
            "Checks the heads-up max-lines clamp"
        ),
        Group(
            "Group (summary + 2 children)",
            "Explicit group key — the legacy grouped-notification path"
        ),
        StaleThenFresh(
            "Stale sibling + fresh child",
            "Old child stays in the shade, a new one arrives — the OxygenOS regression case"
        ),
        AutoGroupFlood(
            "5 singles (auto-group test)",
            "Five ungrouped notifications. If the ROM still auto-bundles, a summary row appears"
        ),
        Silent(
            "Silent (shade only)",
            "Low importance — lands in the shade with no heads-up banner"
        ),
        LoneGroupChild(
            "Lone group child (no summary)",
            "Group key set but no summary posted — Instagram's shape. Renders as a plain single"
        ),
        HeadsUpSingle(
            "Heads-up single (BigText)",
            "Explicit HIGH channel BigText — the 0 ms HUD-expansion case"
        ),
        UpdateDuringHud(
            "Update during HUD (same key)",
            "Posts a tagged notification, then re-posts the same tag/id after 500 ms"
        ),
        GroupSummaryFirst(
            "Group summary first",
            "Summary, then two children — the opposite post order to Group"
        ),
        WhenZero(
            "BigText with when=0",
            "Same body as BigText but Notification.when is 0 — freshness-veto case"
        ),
        Ongoing(
            "Ongoing / foreground-style",
            "HIGH channel, setOngoing(true) — may be exempt from normal HUD rules"
        ),
        CustomRemoteViews(
            "Custom RemoteViews (no arrow)",
            "android.R.layout.simple_list_item_1 custom view — no expand arrow exists"
        ),
        CancelDuringHud(
            "Post then cancel during HUD",
            "Posts a HIGH tagged notification, then cancels the same tag/id after 700 ms"
        ),
    }

    /**
     * Posts [kind] after [delayMs]. Runs on the main looper, so it keeps firing while the
     * activity is merely paused (screen locked) — which is exactly the lock-screen test case.
     */
    fun post(context: Context, kind: Kind, delayMs: Long) {
        val app = context.applicationContext
        if (delayMs <= 0L) postNow(app, kind) else handler.postDelayed({ postNow(app, kind) }, delayMs)
    }

    fun cancelAll(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val snapshot = synchronized(postedLock) {
            val copy = posted.toList()
            posted.clear()
            copy
        }
        for ((tag, id) in snapshot) {
            try {
                if (tag == null) nm.cancel(id) else nm.cancel(tag, id)
            } catch (_: Throwable) {}
        }
        // Backstop for untagged posts made before the tracking list existed in a process.
        for (id in ID_BASE until nextId) {
            try { nm.cancel(id) } catch (_: Throwable) {}
        }
        nextId = ID_BASE
    }

    private fun postNow(context: Context, kind: Kind) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        try {
            when (kind) {
                Kind.BigText            -> postOne(nm, kind, nextId(), bigText(context))
                Kind.Messaging          -> postOne(nm, kind, nextId(), messaging(context))
                Kind.Inbox              -> postOne(nm, kind, nextId(), inbox(context))
                Kind.LongText           -> postOne(nm, kind, nextId(), longText(context))
                Kind.Silent             -> postOne(nm, kind, nextId(), silent(context))
                Kind.HeadsUpSingle      -> postOne(nm, kind, nextId(), headsUpSingle(context))
                Kind.WhenZero           -> postOne(nm, kind, nextId(), whenZero(context))
                Kind.Ongoing            -> postOne(nm, kind, nextId(), ongoing(context))
                Kind.CustomRemoteViews  -> postOne(nm, kind, nextId(), customRemoteViews(context))
                Kind.Group              -> postGroup(nm, context)
                Kind.GroupSummaryFirst  -> postGroupSummaryFirst(nm, context)
                Kind.StaleThenFresh     -> postStaleThenFresh(nm, context)
                Kind.AutoGroupFlood     -> repeat(5) { i -> postOne(nm, kind, nextId(), flood(context, i + 1)) }
                Kind.LoneGroupChild     -> postOne(nm, kind, nextId(), loneGroupChild(context))
                Kind.UpdateDuringHud    -> postUpdateDuringHud(nm, context)
                Kind.CancelDuringHud    -> postCancelDuringHud(nm, context)
            }
        } catch (_: Throwable) {
            // Most likely POST_NOTIFICATIONS was denied. The screen surfaces that separately.
        }
    }

    private fun nextId(): Int = nextId++

    // ── posting + AETest trace ───────────────────────────────────────────────

    /**
     * The only place a notification is posted. Emits exactly one `AETest post` line so a
     * capture has one trace per post even for multi-post kinds.
     */
    private fun postOne(
        nm: NotificationManager,
        kind: Kind,
        id: Int,
        notification: Notification,
        tag: String? = null,
    ) {
        if (tag == null) nm.notify(id, notification) else nm.notify(tag, id, notification)
        synchronized(postedLock) { posted.add(tag to id) }
        Log.d(TAG, "AETest post kind=${kind.name} key=${sbnKey(id, tag)} t=${SystemClock.uptimeMillis()}")
    }

    private fun cancelOne(nm: NotificationManager, kind: Kind, id: Int, tag: String?) {
        if (tag == null) nm.cancel(id) else nm.cancel(tag, id)
        synchronized(postedLock) { posted.remove(tag to id) }
        Log.d(TAG, "AETest cancel kind=${kind.name} key=${sbnKey(id, tag)} t=${SystemClock.uptimeMillis()}")
    }

    /** Canonical SBN key: `0|<pkg>|<id>|<tag|null>|<uid>`. */
    private fun sbnKey(id: Int, tag: String?): String =
        "0|$PKG|$id|${tag ?: "null"}|${Process.myUid()}"

    // ── builders ─────────────────────────────────────────────────────────────

    private fun base(context: Context, channel: String = CHANNEL_HIGH) =
        NotificationCompat.Builder(context, channel)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setAutoCancel(true)

    private fun bigText(context: Context) = base(context)
        .setContentTitle("Big text test")
        .setContentText("Collapsed line — tap the arrow to expand")
        .setStyle(
            NotificationCompat.BigTextStyle().bigText(
                "Expanded body line 1.\nExpanded body line 2.\nExpanded body line 3.\n" +
                "If auto-expand is working you are reading this without touching anything."
            )
        )
        .build()

    private fun headsUpSingle(context: Context) = base(context)
        .setContentTitle("Heads-up single")
        .setContentText("Explicit HIGH-importance BigText")
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setStyle(
            NotificationCompat.BigTextStyle().bigText(
                "Explicit heads-up test. The banner should show this expanded body at the " +
                "first frame instead of clicking the arrow sixty milliseconds later."
            )
        )
        .build()

    private fun messaging(context: Context): Notification {
        val me    = Person.Builder().setName("You").build()
        val other = Person.Builder().setName("Test Contact").build()
        val style = NotificationCompat.MessagingStyle(me)
            .setConversationTitle("Test Contact")
            .addMessage("First message", System.currentTimeMillis() - 60_000, other)
            .addMessage("Second message, a bit longer than the first", System.currentTimeMillis() - 30_000, other)
            .addMessage("Third message so the expanded view has something to show", System.currentTimeMillis(), other)
        return base(context)
            .setContentTitle("Test Contact")
            .setContentText("Third message so the expanded view has something to show")
            .setStyle(style)
            .build()
    }

    private fun inbox(context: Context) = base(context)
        .setContentTitle("Inbox test")
        .setContentText("5 new items")
        .setStyle(
            NotificationCompat.InboxStyle()
                .addLine("Line one")
                .addLine("Line two")
                .addLine("Line three")
                .addLine("Line four")
                .addLine("Line five")
        )
        .build()

    private fun longText(context: Context) = base(context)
        .setContentTitle("Long text test")
        .setContentText("Checks the heads-up max-lines clamp")
        .setStyle(
            NotificationCompat.BigTextStyle().bigText(
                (1..14).joinToString("\n") { "Line $it of a deliberately long notification body." }
            )
        )
        .build()

    private fun whenZero(context: Context) = base(context)
        .setContentTitle("When zero test")
        .setContentText("Notification.when is 0")
        .setWhen(0L)
        .setShowWhen(false)
        .setStyle(
            NotificationCompat.BigTextStyle().bigText(
                "This body is fresh but Notification.when is explicitly zero, so any " +
                "freshness test that reads `when` alone must reject it."
            )
        )
        .build()

    private fun ongoing(context: Context) = base(context)
        .setContentTitle("Ongoing test")
        .setContentText("Ongoing / foreground-style notification")
        .setOngoing(true)
        .setAutoCancel(false)
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setStyle(
            NotificationCompat.BigTextStyle().bigText(
                "Ongoing notifications are usually exempt from dismiss rules. If the engine " +
                "treats `when` alone as the freshness signal, this one is vetoed."
            )
        )
        .build()

    /**
     * A custom content view built from a platform layout. A RemoteViews content view has no
     * standard expand arrow, so this proves whether the engine's click listener works without
     * an arrow view being present at all.
     */
    private fun customRemoteViews(context: Context): Notification {
        val rv = RemoteViews("android", android.R.layout.simple_list_item_1).apply {
            setTextViewText(android.R.id.text1, "Custom RemoteViews — no expand arrow")
        }
        return base(context)
            .setContentTitle("Custom RemoteViews")
            .setContentText("No expand arrow exists in this content view")
            .setCustomContentView(rv)
            .build()
    }

    private fun silent(context: Context) = base(context, CHANNEL_LOW)
        .setContentTitle("Silent test")
        .setContentText("Shade only — no heads-up banner")
        .setStyle(
            NotificationCompat.BigTextStyle().bigText(
                "This one goes straight to the shade so shade expansion can be tested " +
                "without a banner appearing first."
            )
        )
        .build()

    // ── multi-post kinds ─────────────────────────────────────────────────────

    private fun groupChild(context: Context, index: Int) = base(context)
        .setContentTitle("Group child $index")
        .setContentText(if (index == 1) "First child message" else "Second child message")
        .setStyle(
            NotificationCompat.BigTextStyle().bigText(
                if (index == 1) "First child, expanded body text." else "Second child, expanded body text."
            )
        )
        .setGroup(GROUP_KEY)
        .build()

    private fun groupSummary(context: Context) = base(context)
        .setContentTitle("Group summary")
        .setContentText("2 messages")
        .setStyle(
            NotificationCompat.InboxStyle()
                .addLine("Group child 1")
                .addLine("Group child 2")
                .setSummaryText("2 messages")
        )
        .setGroup(GROUP_KEY)
        .setGroupSummary(true)
        .build()

    /** Children first, then the summary — the order a real app posts in. */
    private fun postGroup(nm: NotificationManager, context: Context) {
        postOne(nm, Kind.Group, nextId(), groupChild(context, 1))
        postOne(nm, Kind.Group, nextId(), groupChild(context, 2))
        postOne(nm, Kind.Group, nextId(), groupSummary(context))
    }

    /** Summary first, then the two children — exercises the other post order. */
    private fun postGroupSummaryFirst(nm: NotificationManager, context: Context) {
        postOne(nm, Kind.GroupSummaryFirst, nextId(), groupSummary(context))
        postOne(nm, Kind.GroupSummaryFirst, nextId(), groupChild(context, 1))
        postOne(nm, Kind.GroupSummaryFirst, nextId(), groupChild(context, 2))
    }

    /**
     * The OxygenOS regression shape: an old child stays in the shade, a genuinely new child
     * arrives in the same group, and the summary updates last (as Telegram does). Stock AOSP
     * HUDs the summary; OxygenOS offers the stale child. The engine must show the fresh chat
     * and never the stale one.
     */
    private fun postStaleThenFresh(nm: NotificationManager, context: Context) {
        val staleWhen = System.currentTimeMillis() - 5 * 60_000L
        postOne(nm, Kind.StaleThenFresh, nextId(), base(context)
            .setContentTitle("Stale child")
            .setContentText("Posted five minutes ago")
            .setWhen(staleWhen)
            .setShowWhen(true)
            .setGroup(GROUP_KEY)
            .build())
        postOne(nm, Kind.StaleThenFresh, nextId(), base(context)
            .setContentTitle("Fresh child")
            .setContentText("Just arrived")
            .setWhen(System.currentTimeMillis())
            .setShowWhen(true)
            .setGroup(GROUP_KEY)
            .build())
        postOne(nm, Kind.StaleThenFresh, nextId(), groupSummary(context))
    }

    /**
     * Re-posts the same tag/id after [UPDATE_DELAY_MS]. The key stays identical while the
     * content and `when` become newer — the "update while the banner is visible" case.
     */
    private fun postUpdateDuringHud(nm: NotificationManager, context: Context) {
        val id = nextId()
        val tag = "ae_update_hud"
        val first = base(context)
            .setContentTitle("Update during HUD")
            .setContentText("First version")
            .setWhen(System.currentTimeMillis())
            .setShowWhen(true)
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "First version body, posted immediately before the update."
                )
            )
            .build()
        postOne(nm, Kind.UpdateDuringHud, id, first, tag)
        handler.postDelayed({
            try {
                val second = base(context)
                    .setContentTitle("Update during HUD")
                    .setContentText("Second version, newer content")
                    .setWhen(System.currentTimeMillis())
                    .setShowWhen(true)
                    .setStyle(
                        NotificationCompat.BigTextStyle().bigText(
                            "Second version body, posted ${UPDATE_DELAY_MS} ms later on the same " +
                                "tag/id so the engine sees an update rather than a new key."
                        )
                    )
                    .build()
                postOne(nm, Kind.UpdateDuringHud, id, second, tag)
            } catch (_: Throwable) {}
        }, UPDATE_DELAY_MS)
    }

    /** Posts a HIGH notification, then removes the same tag/id after [CANCEL_DELAY_MS]. */
    private fun postCancelDuringHud(nm: NotificationManager, context: Context) {
        val id = nextId()
        val tag = "ae_cancel_hud"
        val notification = base(context)
            .setContentTitle("Cancel during HUD")
            .setContentText("This row is cancelled while the banner is visible")
            .setWhen(System.currentTimeMillis())
            .setShowWhen(true)
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "Posted, then cancelled ${CANCEL_DELAY_MS} ms later to check for orphaned " +
                        "HUD state and a late shade expansion."
                )
            )
            .build()
        postOne(nm, Kind.CancelDuringHud, id, notification, tag)
        handler.postDelayed({
            try { cancelOne(nm, Kind.CancelDuringHud, id, tag) } catch (_: Throwable) {}
        }, CANCEL_DELAY_MS)
    }

    /**
     * A notification that asks to be grouped but is the only member and has no summary.
     *
     * This is the shape Instagram posts for every DM thread, and it is the regression test for
     * the fix: SystemUI drops a group that has no summary and draws the row as an ordinary
     * single card, while the notification still carries `|g:…` in its group key. Classifying it
     * from the group key alone made the engine treat it as a group child and leave it collapsed.
     *
     * The key is unique per post so two of these stay two singles rather than accidentally
     * forming a real group.
     */
    private fun loneGroupChild(context: Context) = base(context)
        .setContentTitle("Lone group child")
        .setContentText("Group key set, no summary posted")
        .setStyle(
            NotificationCompat.BigTextStyle().bigText(
                "This notification declares a group but is its only member and posts no " +
                "summary, so SystemUI renders it as a plain single. If auto-expand is working " +
                "you are reading this without touching anything."
            )
        )
        .setGroup("$GROUP_KEY.lone.${nextId}")
        .build()

    private fun flood(context: Context, index: Int) = base(context)
        .setContentTitle("Ungrouped #$index")
        .setContentText("No group key set")
        .setStyle(
            NotificationCompat.BigTextStyle()
                .bigText("Ungrouped notification $index of 5, with an expanded body so the " +
                         "expand state is visible at a glance.")
        )
        .build()
}
