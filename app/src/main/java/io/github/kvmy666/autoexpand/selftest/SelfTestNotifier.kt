package io.github.kvmy666.autoexpand.selftest

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import io.github.kvmy666.autoexpand.report.ReportCollector

/**
 * Release-visible test-notification sender.
 *
 * This is the promoted R2 `TestNotifier`: same shapes, but it is not gated by `BuildConfig.DEBUG`
 * and it creates its channels lazily so a normal release install gains no extra channels until a
 * report or self-test actually runs.
 *
 * Every post returns the exact `StatusBarNotification` key(s) it created. A verdict matches those
 * keys' hashes against the redacted dump, so it never has to parse user-visible text.
 */
class SelfTestNotifier(private val context: Context) {

    companion object {
        const val CHANNEL_HIGH = "ae_report_high"
        const val CHANNEL_LOW = "ae_report_low"
        private const val PKG = "io.github.kvmy666.autoexpand"
        private const val ID_BASE = 4000
        private const val UPDATE_DELAY_MS = 500L
        private const val CANCEL_DELAY_MS = 700L
        private const val GROUP_PREFIX = "io.github.kvmy666.autoexpand.SELFTEST"
    }

    private val handler = Handler(Looper.getMainLooper())
    private val posted = ArrayList<Pair<String?, Int>>()
    private val postedLock = Any()
    private var nextId = ID_BASE

    fun ensureChannels() {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_HIGH, "Self-test notifications (heads-up)",
                NotificationManager.IMPORTANCE_HIGH)
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_LOW, "Self-test notifications (silent)",
                NotificationManager.IMPORTANCE_LOW)
        )
    }

    fun canPost(): Boolean {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return false
        return nm.areNotificationsEnabled()
    }

    /** Posts one scenario and returns the keys it created. Call off the main thread. */
    fun post(id: SelfTestId): PostedNotification {
        ensureChannels()
        val runTag = GROUP_PREFIX + "." + System.currentTimeMillis()
        return when (id.notify) {
            NotifyKind.BIG_TEXT -> single(bigText(), "single")
            NotifyKind.MESSAGING -> single(messaging(), "messaging")
            NotifyKind.ONGOING -> single(ongoing(), "ongoing")
            NotifyKind.CUSTOM_REMOTE_VIEWS -> single(customRemoteViews(), "custom")
            NotifyKind.WHEN_ZERO -> single(whenZero(), "whenzero")
            NotifyKind.LOCKED_SINGLE -> single(bigText(), "locked")
            NotifyKind.SILENT -> single(silent(), "silent")
            NotifyKind.UPDATE_SAME_KEY -> updateDuringHud()
            NotifyKind.CANCEL_DURING_HUD -> cancelDuringHud()
            NotifyKind.GROUP_SUMMARY_FIRST -> groupSummaryFirst(runTag)
            NotifyKind.GROUP_CHILD_FIRST -> groupChildFirst(runTag)
            NotifyKind.STALE_THEN_FRESH -> staleThenFresh(runTag)
            NotifyKind.GROUP -> silentGroup(runTag)
        }
    }

    fun cancelAll() {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val snapshot = synchronized(postedLock) {
            val copy = posted.toList()
            posted.clear()
            copy
        }
        for ((tag, id) in snapshot) {
            try {
                if (tag == null) nm.cancel(id) else nm.cancel(tag, id)
            } catch (t: Throwable) {
                ReportCollector.noteRecoverable("selftest.cancel", t)
            }
        }
        for (id in ID_BASE until nextId) {
            try {
                nm.cancel(id)
            } catch (t: Throwable) {
                ReportCollector.noteRecoverable("selftest.cancel.range", t)
            }
        }
        nextId = ID_BASE
    }

    // ── posting ──────────────────────────────────────────────────────────────

    private fun single(notification: Notification, label: String): PostedNotification {
        val nm = context.getSystemService(NotificationManager::class.java)
            ?: return PostedNotification(emptyList(), emptyList())
        val id = nextId()
        postOne(nm, id, null, notification)
        val key = sbnKey(id, null)
        return PostedNotification(listOf(key), listOf(key))
    }

    private fun updateDuringHud(): PostedNotification {
        val nm = context.getSystemService(NotificationManager::class.java)
            ?: return PostedNotification(emptyList(), emptyList())
        val id = nextId()
        val tag = "ae_update_hud"
        postOne(nm, id, tag, bigText("Update during HUD", "First version"))
        handler.postDelayed({
            try {
                postOne(nm, id, tag, bigText("Update during HUD", "Second version, newer content"))
            } catch (t: Throwable) {
                ReportCollector.noteRecoverable("selftest.update", t)
            }
        }, UPDATE_DELAY_MS)
        val key = sbnKey(id, tag)
        return PostedNotification(listOf(key), listOf(key))
    }

    private fun cancelDuringHud(): PostedNotification {
        val nm = context.getSystemService(NotificationManager::class.java)
            ?: return PostedNotification(emptyList(), emptyList())
        val id = nextId()
        val tag = "ae_cancel_hud"
        postOne(nm, id, tag, bigText("Cancel during HUD", "Posted, then cancelled"))
        handler.postDelayed({
            try {
                nm.cancel(tag, id)
                synchronized(postedLock) { posted.remove(tag to id) }
            } catch (t: Throwable) {
                ReportCollector.noteRecoverable("selftest.cancel.hud", t)
            }
        }, CANCEL_DELAY_MS)
        val key = sbnKey(id, tag)
        return PostedNotification(listOf(key), listOf(key))
    }

    private fun groupSummaryFirst(runTag: String): PostedNotification {
        val nm = context.getSystemService(NotificationManager::class.java)
            ?: return PostedNotification(emptyList(), emptyList())
        val summary = nextId()
        val child1 = nextId()
        val child2 = nextId()
        postOne(nm, summary, null, groupSummary(runTag))
        postOne(nm, child1, null, groupChild(runTag, 1))
        postOne(nm, child2, null, groupChild(runTag, 2))
        val keys = listOf(sbnKey(summary, null), sbnKey(child1, null), sbnKey(child2, null))
        return PostedNotification(keys, keys, sbnKey(summary, null))
    }

    private fun groupChildFirst(runTag: String): PostedNotification {
        val nm = context.getSystemService(NotificationManager::class.java)
            ?: return PostedNotification(emptyList(), emptyList())
        val summary = nextId()
        val child1 = nextId()
        val child2 = nextId()
        postOne(nm, child1, null, groupChild(runTag, 1))
        postOne(nm, child2, null, groupChild(runTag, 2))
        postOne(nm, summary, null, groupSummary(runTag))
        val keys = listOf(sbnKey(summary, null), sbnKey(child1, null), sbnKey(child2, null))
        return PostedNotification(keys, keys, sbnKey(summary, null))
    }

    private fun staleThenFresh(runTag: String): PostedNotification {
        val nm = context.getSystemService(NotificationManager::class.java)
            ?: return PostedNotification(emptyList(), emptyList())
        val stale = nextId()
        val fresh = nextId()
        val summary = nextId()
        postOne(nm, stale, null, base(CHANNEL_HIGH)
            .setContentTitle("Stale child")
            .setWhen(System.currentTimeMillis() - 5 * 60_000L)
            .setShowWhen(true)
            .setGroup(runTag)
            .build())
        postOne(nm, fresh, null, base(CHANNEL_HIGH)
            .setContentTitle("Fresh child")
            .setWhen(System.currentTimeMillis())
            .setShowWhen(true)
            .setGroup(runTag)
            .build())
        postOne(nm, summary, null, groupSummary(runTag))
        val keys = listOf(sbnKey(stale, null), sbnKey(fresh, null), sbnKey(summary, null))
        return PostedNotification(keys, listOf(sbnKey(fresh, null)), sbnKey(summary, null))
    }

    private fun silentGroup(runTag: String): PostedNotification {
        val nm = context.getSystemService(NotificationManager::class.java)
            ?: return PostedNotification(emptyList(), emptyList())
        val summary = nextId()
        val child1 = nextId()
        val child2 = nextId()
        postOne(nm, child1, null, groupChild(runTag, 1, CHANNEL_LOW))
        postOne(nm, child2, null, groupChild(runTag, 2, CHANNEL_LOW))
        postOne(nm, summary, null, groupSummary(runTag, CHANNEL_LOW))
        val keys = listOf(sbnKey(summary, null), sbnKey(child1, null), sbnKey(child2, null))
        return PostedNotification(keys, listOf(sbnKey(summary, null)), sbnKey(summary, null))
    }

    private fun postOne(nm: NotificationManager, id: Int, tag: String?, notification: Notification) {
        if (tag == null) nm.notify(id, notification) else nm.notify(tag, id, notification)
        synchronized(postedLock) { posted.add(tag to id) }
    }

    private fun nextId(): Int = nextId++

    private fun sbnKey(id: Int, tag: String?): String =
        "0|$PKG|$id|${tag ?: "null"}|${Process.myUid()}"

    // ── builders ─────────────────────────────────────────────────────────────

    private fun base(channel: String = CHANNEL_HIGH) =
        NotificationCompat.Builder(context, channel)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setAutoCancel(true)

    private fun bigText(
        title: String = "Self-test HUD",
        body: String = "First frame expanded body",
    ) = base()
        .setContentTitle(title)
        .setContentText(body)
        .setWhen(System.currentTimeMillis())
        .setShowWhen(true)
        .setStyle(
            NotificationCompat.BigTextStyle().bigText(
                "$body\nExpanded body line 1.\nExpanded body line 2.\n" +
                    "If auto-expand is working this is visible without touching anything."
            )
        )
        .build()

    private fun messaging(): Notification {
        val me = Person.Builder().setName("You").build()
        val other = Person.Builder().setName("Test contact").build()
        val style = NotificationCompat.MessagingStyle(me)
            .setConversationTitle("Test contact")
            .addMessage("First message", System.currentTimeMillis() - 60_000, other)
            .addMessage("Second message", System.currentTimeMillis() - 30_000, other)
            .addMessage("Third message for the expanded view", System.currentTimeMillis(), other)
        return base()
            .setContentTitle("Test contact")
            .setContentText("Third message for the expanded view")
            .setWhen(System.currentTimeMillis())
            .setShowWhen(true)
            .setStyle(style)
            .build()
    }

    private fun ongoing() = base()
        .setContentTitle("Ongoing self-test")
        .setContentText("Ongoing / foreground-style notification")
        .setOngoing(true)
        .setAutoCancel(false)
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .setWhen(System.currentTimeMillis())
        .setShowWhen(true)
        .setStyle(NotificationCompat.BigTextStyle().bigText(
            "Ongoing notifications are usually exempt from dismiss rules; the engine still has " +
                "to expand the first frame."
        ))
        .build()

    private fun whenZero() = base()
        .setContentTitle("when=0 self-test")
        .setContentText("Notification.when is zero")
        .setWhen(0L)
        .setShowWhen(false)
        .setStyle(NotificationCompat.BigTextStyle().bigText(
            "The body is fresh but Notification.when is zero; the snapshot must fall back to " +
                "the post time instead of vetoing this banner."
        ))
        .build()

    private fun customRemoteViews(): Notification {
        val rv = RemoteViews("android", android.R.layout.simple_list_item_1).apply {
            setTextViewText(android.R.id.text1, "Custom RemoteViews — no expand arrow")
        }
        return base()
            .setContentTitle("Custom RemoteViews")
            .setContentText("No expand arrow exists in this content view")
            .setWhen(System.currentTimeMillis())
            .setShowWhen(true)
            .setCustomContentView(rv)
            .build()
    }

    private fun silent() = base(CHANNEL_LOW)
        .setContentTitle("Silent self-test")
        .setContentText("Shade only — no heads-up banner")
        .setWhen(System.currentTimeMillis())
        .setShowWhen(true)
        .setStyle(NotificationCompat.BigTextStyle().bigText(
            "Shade-only notification: the row has to expand without a banner."
        ))
        .build()

    private fun groupChild(runTag: String, index: Int, channel: String = CHANNEL_HIGH) = base(channel)
        .setContentTitle("Group child $index")
        .setContentText(if (index == 1) "First child message" else "Second child message")
        .setWhen(System.currentTimeMillis())
        .setShowWhen(true)
        .setGroup(runTag)
        .setStyle(NotificationCompat.BigTextStyle().bigText(
            if (index == 1) "First child, expanded body text." else "Second child, expanded body text."
        ))
        .build()

    private fun groupSummary(runTag: String, channel: String = CHANNEL_HIGH) = base(channel)
        .setContentTitle("Self-test group")
        .setContentText("2 messages")
        .setWhen(System.currentTimeMillis())
        .setShowWhen(true)
        .setGroup(runTag)
        .setGroupSummary(true)
        .setStyle(
            NotificationCompat.InboxStyle()
                .addLine("Group child 1")
                .addLine("Group child 2")
                .setSummaryText("2 messages")
        )
        .build()
}
