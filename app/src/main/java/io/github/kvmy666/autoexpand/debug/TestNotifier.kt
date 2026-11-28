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
            "Long message",
            "One notification with a long body."
        ),
        Messaging(
            "Chat message",
            "Looks like a chat app."
        ),
        Inbox(
            "List message",
            "A list with five short lines."
        ),
        LongText(
            "Very long message",
            "Checks the pop-up line limit."
        ),
        Group(
            "Group of 3",
            "A summary and two messages."
        ),
        StaleThenFresh(
            "Old, then new",
            "A new message arrives in an old group."
        ),
        AutoGroupFlood(
            "Five messages",
            "Checks if the phone groups them."
        ),
        Silent(
            "Quiet message",
            "No pop-up, only in the shade."
        ),
        LoneGroupChild(
            "One group message",
            "A group with one message and no summary."
        ),
        HeadsUpSingle(
            "Pop-up message",
            "A long message that opens at once."
        ),
        UpdateDuringHud(
            "Message update",
            "The same message changes while open."
        ),
        GroupSummaryFirst(
            "Group, summary first",
            "Summary shown before the messages."
        ),
        WhenZero(
            "No-time message",
            "A message with an empty time field."
        ),
        Ongoing(
            "Pinned message",
            "A message that stays until removed."
        ),
        CustomRemoteViews(
            "Custom layout",
            "A message with a custom look."
        ),
        CancelDuringHud(
            "Message disappears",
            "Removed while the pop-up is open."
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
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

    private fun bigText(context: Context) = base(context)
        .setContentTitle("Sara")
        .setContentText("Running late")
        .setStyle(
            NotificationCompat.BigTextStyle().bigText(
                "Hey, I’m running about ten minutes late. The train was delayed and I " +
                    "missed the first one. I’ll come straight to the cafe — order me a flat " +
                    "white if you get there first. See you soon."
            )
        )
        .build()

    private fun headsUpSingle(context: Context) = base(context)
        .setContentTitle("Pop-up message")
        .setContentText("Open at once")
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setStyle(
            NotificationCompat.BigTextStyle().bigText(
                "This pop-up should show the whole message right away."
            )
        )
        .build()

    private fun messaging(context: Context): Notification {
        val me    = Person.Builder().setName("You").build()
        val other = Person.Builder().setName("Sara").build()
        val style = NotificationCompat.MessagingStyle(me)
            .setConversationTitle("Sara")
            .addMessage("Hello", System.currentTimeMillis() - 60_000, other)
            .addMessage("Are we still on for lunch?", System.currentTimeMillis() - 30_000, other)
            .addMessage("Yes, see you at one.", System.currentTimeMillis(), other)
        return base(context)
            .setContentTitle("Sara")
            .setContentText("Yes, see you at one.")
            .setStyle(style)
            .build()
    }

    private fun inbox(context: Context) = base(context)
        .setContentTitle("List message")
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
        .setContentTitle("Very long message")
        .setContentText("Checks the pop-up line limit")
        .setStyle(
            NotificationCompat.BigTextStyle().bigText(
                (1..14).joinToString("\n") { "Line $it of a long message." }
            )
        )
        .build()

    private fun whenZero(context: Context) = base(context)
        .setContentTitle("No-time message")
        .setContentText("The time field is empty")
        .setWhen(0L)
        .setShowWhen(false)
        .setStyle(
            NotificationCompat.BigTextStyle().bigText(
                "This message has no time, but it still has to open."
            )
        )
        .build()

    private fun ongoing(context: Context) = base(context)
        .setContentTitle("Pinned message")
        .setContentText("Stays until removed")
        .setOngoing(true)
        .setAutoCancel(false)
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setStyle(
            NotificationCompat.BigTextStyle().bigText(
                "A pinned message stays until you remove it."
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
            setTextViewText(android.R.id.text1, "Custom layout")
        }
        return base(context)
            .setContentTitle("Custom layout")
            .setContentText("A message with a custom look")
            .setCustomContentView(rv)
            .build()
    }

    private fun silent(context: Context) = base(context, CHANNEL_LOW)
        .setContentTitle("Quiet message")
        .setContentText("Shade only. No pop-up.")
        .setStyle(
            NotificationCompat.BigTextStyle().bigText(
                "This one goes straight to the shade."
            )
        )
        .build()

    // ── multi-post kinds ─────────────────────────────────────────────────────

    private fun groupChild(context: Context, index: Int) = base(context)
        .setContentTitle(if (index == 1) "Sara" else "Team chat")
        .setContentText(if (index == 1) "Are you free now?" else "Three new messages")
        .setStyle(
            NotificationCompat.BigTextStyle().bigText(
                if (index == 1) "Are you free now?" else "Three new messages in the team chat."
            )
        )
        .setGroup(GROUP_KEY)
        .build()

    private fun groupSummary(context: Context) = base(context)
        .setContentTitle("Messages")
        .setContentText("2 messages")
        .setStyle(
            NotificationCompat.InboxStyle()
                .addLine("Sara: are you free now?")
                .addLine("Team chat: three new messages")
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
            .setContentTitle("Sara")
            .setContentText("Sent five minutes ago")
            .setWhen(staleWhen)
            .setShowWhen(true)
            .setGroup(GROUP_KEY)
            .build())
        postOne(nm, Kind.StaleThenFresh, nextId(), base(context)
            .setContentTitle("Sara")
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
            .setContentTitle("Sara")
            .setContentText("First version")
            .setWhen(System.currentTimeMillis())
            .setShowWhen(true)
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "First version of the message."
                )
            )
            .build()
        postOne(nm, Kind.UpdateDuringHud, id, first, tag)
        handler.postDelayed({
            try {
                val second = base(context)
                    .setContentTitle("Sara")
                    .setContentText("Second version")
                    .setWhen(System.currentTimeMillis())
                    .setShowWhen(true)
                    .setStyle(
                        NotificationCompat.BigTextStyle().bigText(
                            "Second version of the message, a moment later."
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
            .setContentTitle("Sara")
            .setContentText("Removed while the pop-up is open")
            .setWhen(System.currentTimeMillis())
            .setShowWhen(true)
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "This message is removed while the pop-up is open."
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
        .setContentTitle("Sara")
        .setContentText("One message in this group")
        .setStyle(
            NotificationCompat.BigTextStyle().bigText(
                "One message in a group with no summary."
            )
        )
        .setGroup("$GROUP_KEY.lone.${nextId}")
        .build()

    private fun flood(context: Context, index: Int) = base(context)
        .setContentTitle("Message $index")
        .setContentText("No group")
        .setStyle(
            NotificationCompat.BigTextStyle()
                .bigText("Message $index of 5, with a longer body.")
        )
        .build()
}
