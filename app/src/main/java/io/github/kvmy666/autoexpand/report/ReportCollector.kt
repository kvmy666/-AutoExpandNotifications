package io.github.kvmy666.autoexpand.report

import android.content.Context
import android.os.Build
import io.github.kvmy666.autoexpand.BuildConfig
import io.github.kvmy666.autoexpand.hook.notif.diag.DiagLogRow
import io.github.kvmy666.autoexpand.hook.notif.diag.DiagSnapshot
import io.github.kvmy666.autoexpand.selftest.LogcatCapture
import io.github.kvmy666.autoexpand.selftest.ModuleLog

data class CollectedReport(
    val device: DeviceFacts,
    val family: String,
    val dumpText: String,
    val dumpError: String?,
    val dump: DiagSnapshot?,
    val logcat: LogcatCapture,
    val collectedAt: Long,
    /** The SystemUI-owned ring from the same live dump; no root logcat needed. */
    val ring: List<DiagLogRow> = emptyList(),
)

/**
 * One collector for a manual report and the automatic pulse.
 *
 * The dump is always a live answer from the running SystemUI process. A previous dump is never
 * substituted: a stale dump that describes the old build is a known Duo report bug and is worse
 * than a FAILED section with a reason.
 */
object ReportCollector {

    fun collect(context: Context, features: FeatureFacts): CollectedReport {
        val diag = DiagClient.request(context)
        val parsed = diag.text?.let { DiagParser.parse(it) }
        val dump = parsed?.snapshot
        return CollectedReport(
            device = deviceFacts(context),
            family = dump?.runtime?.family ?: "unknown",
            dumpText = diag.text.orEmpty(),
            dumpError = diag.error ?: parsed?.error,
            dump = dump,
            logcat = ModuleLog.capture(),
            collectedAt = System.currentTimeMillis(),
            ring = dump?.logs.orEmpty(),
        )
    }

    fun deviceFacts(context: Context): DeviceFacts {
        val systemUi = try {
            context.packageManager.getPackageInfo("com.android.systemui", 0).versionName.orEmpty()
        } catch (t: Throwable) {
            noteRecoverable("collector.systemui", t)
            "unknown"
        }
        return DeviceFacts(
            manufacturer = Build.MANUFACTURER.orEmpty(),
            model = Build.MODEL.orEmpty(),
            androidRelease = Build.VERSION.RELEASE.orEmpty(),
            sdk = Build.VERSION.SDK_INT,
            display = Build.DISPLAY.orEmpty(),
            appVersion = BuildConfig.VERSION_NAME,
            appCode = BuildConfig.VERSION_CODE,
            systemUiVersion = systemUi,
        )
    }

    /** Reads the module's own prefs file in the app process (never the Xposed bridge). */
    fun features(context: Context): FeatureFacts {
        val p = context.getSharedPreferences("prefs", Context.MODE_PRIVATE)
        return FeatureFacts(
            shadeEnabled = p.getBoolean("expand_shade_enabled", true),
            lockscreenEnabled = p.getBoolean("expand_lockscreen_enabled", true),
            headsupEnabled = p.getBoolean("expand_headsup_enabled", true) &&
                !p.getBoolean("disable_headsup_hooks_enabled", false),
            groupParentsEnabled = p.getBoolean("expand_group_parents_enabled", true),
            groupChildrenEnabled = p.getBoolean("expand_group_children_enabled", false),
        )
    }

    /** A recoverable step failure that must be visible in logcat with its reason, never swallowed. */
    fun noteRecoverable(stage: String, t: Throwable) {
        android.util.Log.d("AutoExpand",
            "report step $stage failed: ${t.javaClass.simpleName}: ${t.message}")
    }
}
