package io.github.kvmy666.autoexpand.hook

import android.os.SystemClock
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import io.github.kvmy666.autoexpand.hook.notif.NotifLog
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** One failure cell: the first/last time keep a long-lived hook story readable. */
data class HookFailureInfo(
    val name: String,
    val phase: String,
    val exception: String,
    val count: Int,
    val firstAt: Long,
    val lastAt: Long,
)

/**
 * The one try/catch every SystemUI hook goes through.
 *
 * Owner rule: a failing hook must be invisible to the user (stock continues) and must still be
 * identifiable — so each failure is logged once per hook name + phase + exception class, and is
 * also counted here for the diagnostic dump. Install sites use the `hook*`/`findAndHookMethod`
 * helpers; bodies use [run]. A failed install returns `null`/`0` and a failed body is swallowed,
 * never thrown back into SystemUI.
 *
 * Counters are bounded: one entry per bound name and one per failure key. `bound` is coverage,
 * not success — a retry or a second binding is never a failure.
 */
object SafeHooks {

    /** Dedup key -> already logged. Protocol keys are `"<name>|<phase>|<exception>"`. */
    @PublishedApi internal val seen = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    /** Test seam; when set, log lines go here instead of [NotifLog]. */
    @PublishedApi internal var testSink: ((String, Throwable?) -> Unit)? = null

    private val bound = ConcurrentHashMap<String, AtomicInteger>()
    private val failures = ConcurrentHashMap<String, HookFailureInfo>()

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

    /** Records one binding result; `count > 0` only. Never fails. */
    fun noteBound(name: String, count: Int) {
        if (count <= 0) return
        bound.getOrPut(name) { AtomicInteger() }.addAndGet(count)
    }

    /** Records one failure occurrence. Bounded to one row per name+phase+exception class. */
    @PublishedApi internal fun recordFailure(name: String, phase: String, t: Throwable) {
        val now = SystemClock.elapsedRealtime()
        val key = "$name|$phase|${t.javaClass.name}"
        failures.compute(key) { _, old ->
            if (old == null) {
                HookFailureInfo(name, phase, t.javaClass.name, 1, now, now)
            } else {
                old.copy(count = old.count + 1, lastAt = now)
            }
        }
    }

    /** name -> number of bound methods/hooks (sum over install sites with the same name). */
    fun boundSnapshot(): Map<String, Int> =
        bound.entries.associate { it.key to it.value.get() }

    fun failureSnapshot(): List<HookFailureInfo> = failures.values.toList()

    /** The complete row set for the dump: one `bound` row per hook plus one row per failure key. */
    fun statSnapshot(): List<HookFailureInfo> {
        val out = ArrayList<HookFailureInfo>()
        for ((name, count) in boundSnapshot()) {
            out += HookFailureInfo(name, "bound", "", count, 0L, 0L)
        }
        out += failureSnapshot()
        return out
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
            recordFailure(name, phase, t)
            logOnce("$name|$phase|${t.javaClass.name}", "hook $name $phase failed: $t", t)
        }
    }

    fun install(name: String, block: () -> Unit): Boolean = try {
        block()
        true
    } catch (t: Throwable) {
        recordFailure(name, "install", t)
        logOnce("$name|install|${t.javaClass.name}", "hook $name install failed: $t", t)
        false
    }

    fun hookMethod(
        name: String,
        method: java.lang.reflect.Member,
        cb: XC_MethodHook,
    ): XC_MethodHook.Unhook? = try {
        XposedBridge.hookMethod(method, cb).also { noteBound(name, 1) }
    } catch (t: Throwable) {
        recordFailure(name, "install", t)
        logOnce("$name|install|${t.javaClass.name}", "hook $name install failed: $t", t)
        null
    }

    fun hookAllMethods(
        name: String,
        clazz: Class<*>,
        methodName: String,
        cb: XC_MethodHook,
    ): Int = try {
        XposedBridge.hookAllMethods(clazz, methodName, cb).size.also { noteBound(name, it) }
    } catch (t: Throwable) {
        recordFailure(name, "install", t)
        logOnce("$name|install|${t.javaClass.name}", "hook $name install failed: $t", t)
        0
    }

    fun findAndHookMethod(
        name: String,
        clazz: Class<*>,
        methodName: String,
        vararg args: Any?,
    ): XC_MethodHook.Unhook? = try {
        XposedHelpers.findAndHookMethod(clazz, methodName, *args).also { noteBound(name, 1) }
    } catch (t: Throwable) {
        recordFailure(name, "install", t)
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
        XposedHelpers.findAndHookMethod(className, cl, methodName, *args).also { noteBound(name, 1) }
    } catch (t: Throwable) {
        recordFailure(name, "install", t)
        logOnce("$name|install|${t.javaClass.name}", "hook $name install failed: $t", t)
        null
    }

    internal fun resetForTest() {
        seen.clear()
        bound.clear()
        failures.clear()
        testSink = null
    }
}
