package io.github.kvmy666.autoexpand.report

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import io.github.kvmy666.autoexpand.hook.notif.diag.HOOK_EXTRA_PID
import io.github.kvmy666.autoexpand.hook.notif.diag.HOOK_EXTRA_STARTED_AT
import io.github.kvmy666.autoexpand.hook.notif.diag.HOOK_READY_ACTION

/**
 * The app half of the SystemUI hook-ready signal.
 *
 * The manifest declares `android:permission="android.permission.STATUS_BAR_SERVICE"`; the OS
 * therefore delivers this only from a process that holds the platform SystemUI permission. The
 * runtime `sentFromUid` is -1 for this explicit broadcast on OxygenOS (even though SystemUI is the
 * sender), so it is not used as a rejection test. The body queues work and nothing else: even a
 * privileged spoof cannot send a report without consent and a live diag answer.
 */
class HookReadyReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != HOOK_READY_ACTION) return
        val pid = intent.getIntExtra(HOOK_EXTRA_PID, 0)
        val startedAt = intent.getLongExtra(HOOK_EXTRA_STARTED_AT, 0L)
        Log.d("AutoExpand", "hook ready broadcast accepted pid=$pid startedAt=$startedAt")
        if (pid <= 0 || startedAt <= 0L) return
        AutoReportScheduler.onHookReady(context, HookSignal(pid, startedAt))
    }
}
