package io.github.kvmy666.autoexpand.hook

import android.util.Log
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import io.github.kvmy666.autoexpand.hook.notif.HookTargets

/**
 * Clamps the messaging body line count, unchanged from the old engine.
 *
 * `com.android.internal.widget.MessagingTextMessage.setMaxDisplayedLines` is the single point
 * where the heads-up, shade and lock-screen layouts decide how many body lines fit. The HUD
 * toggle/kill-switch and the shade toggle gate the clamp; `0` means unlimited.
 */
class MaxLinesClamp(private val prefs: PrefsBridge) {

    private companion object {
        const val TAG = "TweaksHud"
        const val PREFS_KEY = "headsup_max_lines"
    }

    fun install(lpparam: XC_LoadPackage.LoadPackageParam) {
        val cls = try {
            HookTargets.messagingText(lpparam.classLoader)
        } catch (t: Throwable) {
            Log.e(TAG, "max-lines: MessagingTextMessage lookup failed: $t")
            null
        }
        if (cls == null) {
            Log.d(TAG, "line clamp off: MessagingTextMessage missing")
            return
        }
        try {
            XposedHelpers.findAndHookMethod(
                cls,
                "setMaxDisplayedLines",
                Int::class.javaPrimitiveType,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        try {
                            val maxLines = prefs.getIntPref(PREFS_KEY, 5)
                            if (maxLines <= 0) return
                            val hudOn = prefs.isFeatureEnabled("expand_headsup_enabled") &&
                                !prefs.isKillSwitchActive("disable_headsup_hooks_enabled")
                            val shadeOn = prefs.isFeatureEnabled("max_lines_shade_enabled")
                            if (!hudOn && !shadeOn) return
                            val requested = param.args.getOrNull(0) as? Int ?: return
                            if (requested > maxLines) {
                                param.args[0] = maxLines
                            }
                        } catch (t: Throwable) {
                            Log.d(TAG, "line clamp failed: ${t.javaClass.simpleName}")
                        }
                    }
                },
            )
            Log.d(TAG, "line clamp installed")
        } catch (t: Throwable) {
            Log.e(TAG, "line clamp hook failed: $t")
        }
    }
}
