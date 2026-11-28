package io.github.kvmy666.autoexpand.hook

import android.util.Log
import android.view.MotionEvent
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import io.github.kvmy666.autoexpand.hook.notif.HookTargets

/**
 * Swipe-down on a banner is a toggle, never an app launch.
 *
 * Moved unchanged from the old engine: the OxygenOS touch helper records the gesture direction,
 * and the activity starter is blocked while that swipe is recent. The only change is where the
 * toggle goes — [onSwipe] asks the one engine, which picks the HUD arrow for a single and the
 * group setter for a summary.
 */
class HudSwipeToggle(
    private val prefs: PrefsBridge,
    private val onSwipe: (Any) -> Unit,
) {

    private companion object {
        const val TAG = "TweaksHud"
        const val SWIPE_WINDOW_MS = 2000L
        const val SWIPE_DOWN_SLOP = 10f
        const val PREFS_KEY = "disable_headsup_popup_enabled"
    }

    @Volatile private var downStartY = 0f
    @Volatile private var downwardSwipe = false
    @Volatile private var swipeAt = 0L
    @Volatile private var toggled = false
    @Volatile private var touchingRow: Any? = null

    fun install(lpparam: XC_LoadPackage.LoadPackageParam) {
        val rowClass = try {
            HookTargets.row(lpparam.classLoader)
        } catch (t: Throwable) {
            Log.e(TAG, "swipe: row class lookup failed: $t")
            null
        }
        installTouchHelper(lpparam)
        installLaunchBlock(lpparam, rowClass)
    }

    private fun installTouchHelper(lpparam: XC_LoadPackage.LoadPackageParam) {
        val cls = try {
            HookTargets.oplusTouchHelper(lpparam.classLoader)
        } catch (t: Throwable) {
            Log.e(TAG, "swipe: touch-helper lookup failed: $t")
            null
        }
        if (cls == null) {
            Log.d(TAG, "swipe fix off: Oplus heads-up touch helper missing")
            return
        }
        try {
            XposedHelpers.findAndHookMethod(
                cls,
                "onInterceptTouchEvent",
                MotionEvent::class.java,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        try {
                            if (!prefs.isFeatureEnabled(PREFS_KEY)) return
                            val event = param.args.getOrNull(0) as? MotionEvent ?: return
                            when (event.actionMasked) {
                                MotionEvent.ACTION_DOWN -> {
                                    downStartY = event.rawY
                                    downwardSwipe = false
                                    toggled = false
                                    swipeAt = 0L
                                    touchingRow = null
                                }
                                MotionEvent.ACTION_MOVE -> {
                                    if (param.result != true) return
                                    val dy = event.rawY - downStartY
                                    if (dy > SWIPE_DOWN_SLOP && !downwardSwipe) {
                                        downwardSwipe = true
                                        swipeAt = System.currentTimeMillis()
                                        touchingRow = try {
                                            XposedHelpers.callMethod(
                                                param.thisObject, "getMTouchingHeadsUpView"
                                            )
                                        } catch (t: Throwable) {
                                            Log.d(TAG, "swipe: touching row unreadable: ${t.javaClass.simpleName}")
                                            null
                                        }
                                        Log.d(TAG, "swipe DOWN dy=$dy row=${touchingRow != null}")
                                    }
                                }
                            }
                        } catch (t: Throwable) {
                            Log.d(TAG, "swipe direction hook failed: ${t.javaClass.simpleName}")
                        }
                    }
                },
            )
        } catch (t: Throwable) {
            Log.e(TAG, "swipe: touch-helper hook failed: $t")
        }
    }

    private fun installLaunchBlock(lpparam: XC_LoadPackage.LoadPackageParam, rowClass: Class<*>?) {
        val cls = try {
            HookTargets.activityStarter(lpparam.classLoader)
        } catch (t: Throwable) {
            Log.e(TAG, "swipe: activity-starter lookup failed: $t")
            null
        }
        if (cls == null) {
            Log.d(TAG, "swipe-to-launch block off: activity starter missing")
            return
        }

        val block = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                try {
                    if (!prefs.isFeatureEnabled(PREFS_KEY)) return
                    val recent = downwardSwipe &&
                        System.currentTimeMillis() - swipeAt < SWIPE_WINDOW_MS
                    if (!recent) return
                    // The block itself is the feature: a recent swipe must never open the app.
                    param.result = null
                    Log.d(TAG, "swipe block args=${param.args.size} toggled=$toggled")
                    if (toggled) return
                    toggled = true
                    val row = findRow(param, rowClass) ?: touchingRow
                    if (row == null) {
                        Log.d(TAG, "swipe toggle: no row found")
                        return
                    }
                    onSwipe(row)
                    Log.d(TAG, "swipe toggle row=${row.javaClass.simpleName}")
                } catch (t: Throwable) {
                    Log.e(TAG, "swipe launch block failed: $t")
                }
            }
        }

        try {
            XposedBridge.hookAllMethods(cls, "onNotificationClicked", block)
            XposedBridge.hookAllMethods(cls, "startNotificationIntent", block)
            // HyperOS 3 declares startNotificationIntentPublic instead (verified from its dex).
            XposedBridge.hookAllMethods(cls, "startNotificationIntentPublic", block)
        } catch (t: Throwable) {
            Log.e(TAG, "swipe: activity-starter hook failed: $t")
        }
    }

    private fun findRow(param: XC_MethodHook.MethodHookParam, rowClass: Class<*>?): Any? {
        if (rowClass != null) {
            for (arg in param.args) {
                if (arg != null && rowClass.isInstance(arg)) return arg
            }
        }
        for (arg in param.args) {
            if (arg == null) continue
            if (!arg.javaClass.name.contains("NotificationEntry")) continue
            return try {
                XposedHelpers.callMethod(arg, "getRow")
            } catch (t: Throwable) {
                Log.d(TAG, "swipe: entry row unreadable: ${t.javaClass.simpleName}")
                null
            }
        }
        return null
    }
}
