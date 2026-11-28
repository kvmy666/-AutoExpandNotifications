package io.github.kvmy666.autoexpand.report

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import io.github.kvmy666.autoexpand.hook.notif.diag.DIAG_ACTION
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

data class DiagResult(val text: String?, val error: String?)

/**
 * Asks the SystemUI-side probe for its dump through an ordered broadcast.
 *
 * The probe is registered with a signature permission, so only this app (same certificate) can ask.
 * SystemUI returns the text as the ordered-broadcast result; the app is the only writer, to a
 * short-lived file under its own cache. A timeout is a real, reported failure — never an empty dump.
 */
object DiagClient {

    private const val TIMEOUT_MS = 8_000L
    private const val SYSTEM_UI = "com.android.systemui"
    private const val KEEP_FILES = 10
    private const val KEEP_MS = 7L * 24 * 60 * 60 * 1000

    fun request(context: Context, timeoutMs: Long = TIMEOUT_MS): DiagResult {
        val latch = CountDownLatch(1)
        val holder = arrayOfNulls<String>(1)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                holder[0] = resultData
                latch.countDown()
            }
        }
        return try {
            val intent = Intent(DIAG_ACTION).setPackage(SYSTEM_UI)
            context.sendOrderedBroadcast(
                intent, null, receiver, Handler(Looper.getMainLooper()),
                android.app.Activity.RESULT_OK, null, null,
            )
            if (!latch.await(timeoutMs, TimeUnit.MILLISECONDS)) {
                DiagResult(null, "timeout-${timeoutMs}ms")
            } else {
                val text = holder[0]
                if (text.isNullOrBlank()) DiagResult(null, "empty-result")
                else {
                    save(context, text)
                    DiagResult(text, null)
                }
            }
        } catch (t: Throwable) {
            DiagResult(null, "broadcast:${t.javaClass.simpleName}")
        }
    }

    fun lastDump(context: Context): String? = try {
        lastDumpFile(context).takeIf { it.isFile }?.readText()
    } catch (t: Throwable) {
        android.util.Log.d("AutoExpand", "diag last dump read failed: ${t.javaClass.simpleName}")
        null
    }

    private fun save(context: Context, text: String) {
        val dir = File(context.filesDir, "diag").apply { mkdirs() }
        lastDumpFile(context).writeText(text)
        val cutoff = System.currentTimeMillis() - KEEP_MS
        val files = dir.listFiles()?.sortedByDescending { it.lastModified() }.orEmpty()
        files.forEachIndexed { index, file ->
            if (index >= KEEP_FILES || file.lastModified() < cutoff) {
                if (!file.delete()) {
                    android.util.Log.d("AutoExpand", "diag prune kept ${file.name}")
                }
            }
        }
    }

    private fun lastDumpFile(context: Context): File = File(File(context.filesDir, "diag"), "last-dump.txt")
}
