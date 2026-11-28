package io.github.kvmy666.autoexpand.hook.notif.diag

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Process
import android.os.SystemClock
import io.github.kvmy666.autoexpand.BuildConfig
import io.github.kvmy666.autoexpand.hook.SafeHooks
import io.github.kvmy666.autoexpand.hook.notif.EngineGate
import io.github.kvmy666.autoexpand.hook.notif.NotifLog
import io.github.kvmy666.autoexpand.hook.notif.systemui.Capabilities
import io.github.kvmy666.autoexpand.hook.notif.systemui.SystemUiAdapter

/**
 * Most of the snapshot is read from this object. The adapter publishes itself in `attachEngine`;
 * everything else comes from the process-wide [SafeHooks] counters and [DiagRecorder].
 */
object DiagState {

    @Volatile
    var adapter: SystemUiAdapter? = null

    fun capture(context: Context): DiagSnapshot {
        val caps = adapter?.capabilitiesForDiag() ?: Capabilities.peek()
        val runtime = RuntimeFields(
            family = caps?.family ?: "unknown",
            familyVia = caps?.familyVia ?: "none",
            engineReady = EngineGate.ready,
            runtimeReady = adapter?.runtimeReadyForDiag() == true,
            engineInstalled = adapter?.engineInstalledForDiag() == true,
            logEnabled = NotifLog.enabled,
            rootEntry = caps?.rootEntry?.state?.name ?: "MISSING",
        )
        val boundByName = SafeHooks.boundSnapshot()
        val hookRows = SafeHooks.statSnapshot().map { row ->
            HookStatRow(
                name = row.name,
                phase = row.phase,
                bound = boundByName[row.name] ?: 0,
                failures = row.count.takeIf { row.phase != "bound" } ?: 0,
                firstAt = row.firstAt,
                lastAt = row.lastAt,
                exception = row.exception.takeIf { it.isNotEmpty() },
            )
        }
        return DiagSnapshot(
            build = build(context),
            runtime = runtime,
            caps = caps?.diagCapabilities().orEmpty(),
            hooks = hookRows,
            counters = DiagRecorder.countersSnapshot(),
            decisions = DiagRecorder.decisionSnapshot(),
            generatedAtMs = System.currentTimeMillis(),
        )
    }

    private fun build(context: Context): BuildFields {
        val systemUiVersion = try {
            context.packageManager.getPackageInfo("com.android.systemui", 0).versionName.orEmpty()
        } catch (t: Throwable) {
            NotifLog.d { "diag systemui version unavailable: ${t.javaClass.simpleName}" }
            "unknown"
        }
        val startedAt = try {
            System.currentTimeMillis() -
                (SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime())
        } catch (t: Throwable) {
            NotifLog.d { "diag process start unavailable: ${t.javaClass.simpleName}" }
            0L
        }
        return BuildFields(
            appVersion = BuildConfig.VERSION_NAME,
            appCode = BuildConfig.VERSION_CODE,
            androidRelease = Build.VERSION.RELEASE.orEmpty(),
            sdk = Build.VERSION.SDK_INT,
            display = Build.DISPLAY.orEmpty(),
            systemUiVersion = systemUiVersion,
            pid = Process.myPid(),
            startedAtMs = startedAt,
        )
    }
}

/**
 * The SystemUI-side answer to the app's ordered broadcast.
 *
 * Registration goes through [SafeHooks.install]; the body goes through [SafeHooks.run]. The
 * receiver requires [DIAG_PERMISSION] from the sender (signature level, defined by the module).
 * SystemUI never writes a file: the app saves the result under its own data dir.
 */
object DiagProbe {

    @Volatile private var receiver: BroadcastReceiver? = null

    fun install(context: Context) {
        SafeHooks.install("DiagProbe.install") {
            if (receiver != null) return@install
            val app = context.applicationContext ?: context
            val r = object : BroadcastReceiver() {
                override fun onReceive(incoming: Context?, intent: Intent?) {
                    SafeHooks.run("DiagProbe.onReceive", "receive") {
                        if (intent?.action != DIAG_ACTION) return@run
                        val text = DiagDump.build(DiagState.capture(incoming ?: app))
                        setResultData(text)
                        NotifLog.i("diag dump served chars=${text.length}")
                    }
                }
            }
            app.registerReceiver(
                r,
                IntentFilter(DIAG_ACTION),
                DIAG_PERMISSION,
                null,
                Context.RECEIVER_EXPORTED,
            )
            receiver = r
            NotifLog.i("diag receiver installed")
        }
    }
}
