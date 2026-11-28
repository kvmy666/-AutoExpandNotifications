package io.github.kvmy666.autoexpand.hook

import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import io.github.kvmy666.autoexpand.hook.notif.NotifLog

/**
 * The one try/catch every SystemUI hook goes through.
 *
 * Owner rule: a failing hook must be invisible to the user (stock continues) and must still be
 * identifiable — so each failure is logged once per hook name + phase + exception class. Install
 * sites use the `hook*`/`findAndHookMethod` helpers; bodies use [run]. A failed install returns
 * `null`/`0` and a failed body is swallowed, never thrown back into SystemUI.
 */
object SafeHooks {

    /** Dedup key -> already logged. Protocol keys are `"<name>|<phase>|<exception>"`. */
    @PublishedApi internal val seen = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    /** Test seam; when set, log lines go here instead of [NotifLog]. */
    @PublishedApi internal var testSink: ((String, Throwable?) -> Unit)? = null

    @PublishedApi internal fun logOnce(key: String, message: String, t: Throwable) {
        if (seen.putIfAbsent(key, true) != null) return
        val sink = testSink
        if (sink != null) sink(message, t) else NotifLog.e(message, t)
    }

    @PublishedApi internal fun skipOnce(name: String, phase: String) {
        if (seen.putIfAbsent("skip|$name|$phase", true) == null) {
            NotifLog.d { "hook $name $phase skipped (engine not ready)" }
        }
    }

    /**
     * Guard one hook body. [name] is `"<Class>.<method>"`, [phase] is `"before"`/`"after"`.
     * Inline so the existing early `return`s in the bodies keep returning from the callback.
     */
    inline fun run(
        name: String,
        phase: String,
        enabled: () -> Boolean = { true },
        block: () -> Unit,
    ) {
        if (!enabled()) {
            skipOnce(name, phase)
            return
        }
        try {
            block()
        } catch (t: Throwable) {
            logOnce("$name|$phase|${t.javaClass.name}", "hook $name $phase failed: $t", t)
        }
    }

    fun install(name: String, block: () -> Unit): Boolean = try {
        block()
        true
    } catch (t: Throwable) {
        logOnce("$name|install|${t.javaClass.name}", "hook $name install failed: $t", t)
        false
    }

    fun hookMethod(
        name: String,
        method: java.lang.reflect.Member,
        cb: XC_MethodHook,
    ): XC_MethodHook.Unhook? = try {
        XposedBridge.hookMethod(method, cb)
    } catch (t: Throwable) {
        logOnce("$name|install|${t.javaClass.name}", "hook $name install failed: $t", t)
        null
    }

    fun hookAllMethods(
        name: String,
        clazz: Class<*>,
        methodName: String,
        cb: XC_MethodHook,
    ): Int = try {
        XposedBridge.hookAllMethods(clazz, methodName, cb).size
    } catch (t: Throwable) {
        logOnce("$name|install|${t.javaClass.name}", "hook $name install failed: $t", t)
        0
    }

    fun findAndHookMethod(
        name: String,
        clazz: Class<*>,
        methodName: String,
        vararg args: Any?,
    ): XC_MethodHook.Unhook? = try {
        XposedHelpers.findAndHookMethod(clazz, methodName, *args)
    } catch (t: Throwable) {
        logOnce("$name|install|${t.javaClass.name}", "hook $name install failed: $t", t)
        null
    }

    fun findAndHookMethod(
        name: String,
        className: String,
        cl: ClassLoader,
        methodName: String,
        vararg args: Any?,
    ): XC_MethodHook.Unhook? = try {
        XposedHelpers.findAndHookMethod(className, cl, methodName, *args)
    } catch (t: Throwable) {
        logOnce("$name|install|${t.javaClass.name}", "hook $name install failed: $t", t)
        null
    }

    internal fun resetForTest() {
        seen.clear()
        testSink = null
    }
}
