package io.github.kvmy666.autoexpand.hook.notif

import android.os.SystemClock
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.callbacks.XC_LoadPackage
import io.github.kvmy666.autoexpand.hook.PrefsBridge
import io.github.kvmy666.autoexpand.hook.SafeHooks
import io.github.kvmy666.autoexpand.hook.notif.core.CoreDecision
import io.github.kvmy666.autoexpand.hook.notif.core.CoreEvent
import io.github.kvmy666.autoexpand.hook.notif.core.CoreResult
import io.github.kvmy666.autoexpand.hook.notif.core.CoreSurface
import io.github.kvmy666.autoexpand.hook.notif.core.ExpandEngine
import io.github.kvmy666.autoexpand.hook.notif.diag.DiagProbe
import io.github.kvmy666.autoexpand.hook.notif.diag.DiagRecorder
import io.github.kvmy666.autoexpand.hook.notif.diag.HookReadySignal
import io.github.kvmy666.autoexpand.hook.notif.systemui.EngineWriteScope
import io.github.kvmy666.autoexpand.hook.notif.systemui.SystemUiAdapter

/**
 * The only notification engine in the process.
 *
 * These hooks are observers: each SystemUI call becomes exactly one [CoreEvent], the pure
 * [ExpandEngine] answers with [CoreResult], and [SystemUiAdapter] executes the writes. There is
 * no engine selection, no second writer and no timer.
 */
class NotifHooks(private val prefs: PrefsBridge) {

    private val adapter = SystemUiAdapter(prefs)

    @Volatile private var engine: ExpandEngine? = null
    @Volatile private var hooksInstalled = false
    @Volatile private var loadParam: XC_LoadPackage.LoadPackageParam? = null
    @Volatile private var pinnedStatusHooked = false
    @Volatile private var hookReadySent = false
    @Volatile private var prefsFacts = PrefsFacts(true, true, emptySet())
    @Volatile private var lastPrefsSnapshot: String? = null

    // Log volume is bounded per key and state, not per event. `hotLog` trims the five hottest
    // hook labels; `lsLog` trims `isExpanded(boolean)`, which measure/scroll call continuously.
    private val hotLog = HotPathLog()
    private val lsLog = HotPathLog()

    /** Install the one engine and its hooks. Called once from `MainHook`. */
    fun install(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (engine != null) return
        SafeHooks.install("NotifHooks.install") {
            // No hook body may run until the whole engine below is installed.
            EngineGate.ready = false
            loadParam = lpparam

            HookTargetResolver.prepare(lpparam.appInfo?.sourceDir, prefs.appContext)
            if (!adapter.bind(lpparam, prefs)) {
                val missing = try {
                    adapter.caps.missingRequired().joinToString(",") { it.name }
                } catch (t: Throwable) {
                    "caps-unavailable:${t.javaClass.simpleName}"
                }
                NotifLog.e("notif engine NOT installed — missing required: $missing")
                return@install
            }

            refreshPrefs()
            val core = ExpandEngine(adapter, prefsFacts)
            engine = core
            adapter.attachEngine(core)
            NotifLog.i(core.handle(CoreEvent.Install(engineCount = 1)).logLine)

            if (!hooksInstalled) {
                hooksInstalled = true
                adapter.installAuxHooks(lpparam, core)
                installRowHooks(lpparam, core)
            }
            val missingCount = adapter.caps.missingRequired().size
            NotifLog.i("notif engine installed family=${adapter.caps.family} " +
                "missingRequired=$missingCount prefs=$lastPrefsSnapshot")
            // Install completed: from here the notification hook bodies may run.
            EngineGate.ready = true
        }
    }

    /**
     * The Application.onCreate hook captured the context and loaded prefs. Refresh the
     * process-backed services and re-apply the preference snapshot. A first attempt that failed
     * before the context existed (for example a DexKit-only class lookup) is retried here.
     */
    fun onPrefsReady() {
        adapter.refreshContext()
        // The diagnostic receiver needs the process context; install it even when the engine
        // itself failed, because the dump is how the report explains that failure.
        val appContext = prefs.appContext
        if (appContext != null) {
            DiagProbe.install(appContext)
            if (!hookReadySent) {
                hookReadySent = true
                HookReadySignal.send(appContext)
            }
        }
        if (engine == null) {
            val lpparam = loadParam
            if (lpparam != null) {
                NotifLog.i("notif engine retry after prefs/context ready")
                install(lpparam)
            }
            if (engine == null) return
        }
        refreshPrefs()
        val result = engine?.handle(CoreEvent.Prefs(prefsFacts))
        if (result != null) logOutcome("onPrefsReady", result)
    }

    /** A downward swipe on a banner: the core decides between the HUD arrow and the group setter. */
    fun onSwipe(row: Any) {
        if (!EngineGate.ready) {
            NotifLog.d { "swipe ignored: engine not ready" }
            return
        }
        val core = engine ?: run {
            NotifLog.d { "swipe ignored: engine not installed" }
            return
        }
        val key = adapter.register(row) ?: return
        val result = core.handle(CoreEvent.Swipe(key))
        adapter.execute(result.writes)
        logOutcome("swipe", result)
    }

    // ── row hooks ────────────────────────────────────────────────────────────

    private fun installRowHooks(lpparam: XC_LoadPackage.LoadPackageParam, core: ExpandEngine) {
        val cls = adapter.caps.rowClass ?: run {
            NotifLog.e("notif engine NOT installed — row class missing")
            return
        }
        installPinned(cls, core)
        installHeadsUp(cls, core)
        installColdTriggers(cls, core)
        installShadeSystemExpanded(cls, core)
        installIsExpanded(core)
        installResetUserExpansion(cls, core)
    }

    private fun installPinned(cls: Class<*>, core: ExpandEngine) {
        val hook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                SafeHooks.run(
                    "NotifHooks.setPinnedStatus", "before", enabled = { EngineGate.ready },
                ) {
                    if (adapter.isPinnedStatus(param.args.getOrNull(0))) return
                    val row = param.thisObject ?: return
                    val key = adapter.register(row) ?: return
                    val result = core.handle(CoreEvent.Pinned(key, false))
                    adapter.execute(result.writes)
                    logOutcome("pinned(false)", result)
                }
            }

            override fun afterHookedMethod(param: MethodHookParam) {
                SafeHooks.run(
                    "NotifHooks.setPinnedStatus", "after", enabled = { EngineGate.ready },
                ) {
                    if (!adapter.isPinnedStatus(param.args.getOrNull(0))) return
                    val row = param.thisObject ?: return
                    val key = adapter.register(row) ?: return
                    val result = core.handle(CoreEvent.Pinned(key, true))
                    adapter.execute(result.writes)
                    logOutcome("pinned(true)", result)
                }
            }
        }
        val bound = SafeHooks.hookAllMethods("NotifHooks.setPinnedStatus", cls, "setPinnedStatus", hook)
        pinnedStatusHooked = bound > 0
        if (bound > 0) {
            NotifLog.i("notif pinned hook installed ($bound)")
        } else {
            NotifLog.i("notif pinned hook unavailable: setPinnedStatus missing — setHeadsUp fallback")
        }
    }

    private fun installHeadsUp(cls: Class<*>, core: ExpandEngine) {
        // OOS16/A17-vendor keep `ExpandableNotificationRow.setHeadsUp(boolean)`. AOSP 16/17 and
        // One UI 8.5 moved it to `NotificationEntry.setHeadsUp(boolean)` (b7s
        // NotificationEntry.java:379); the old name-based hook bound 0 there.
        val rowMethod = adapter.caps.setHeadsUp
        val entryMethod = adapter.caps.entrySetHeadsUp
        val method = rowMethod ?: entryMethod
        if (method == null) {
            NotifLog.i("notif headsup hook bound=0 (no setHeadsUp on row or entry)")
            return
        }
        val fromEntry = rowMethod == null

        fun keyAndRow(obj: Any): Pair<String, Any?>? {
            val key = (if (fromEntry) adapter.registerEntry(obj) else adapter.register(obj))
                ?: return null
            return key to adapter.rowFor(key)
        }

        val hook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                SafeHooks.run(
                    "NotifHooks.setHeadsUp", "before", enabled = { EngineGate.ready },
                ) {
                    // A ROM without setPinnedStatus never sends the unpin event. Clear our own
                    // mExpandedWhenPinned BEFORE setHeadsUp(false) so the OEM's own unpin cannot
                    // convert it into user-expanded state. On the owner ROM the pin hook exists,
                    // so this is a no-op there.
                    if (param.args.getOrNull(0) != false) return
                    if (pinnedStatusHooked) return
                    val obj = param.thisObject ?: return
                    val (key, _) = keyAndRow(obj) ?: return
                    val result = core.handle(CoreEvent.Pinned(key, false))
                    adapter.execute(result.writes)
                    logOutcome("pinned(false,fallback)", result)
                }
            }

            override fun afterHookedMethod(param: MethodHookParam) {
                SafeHooks.run(
                    "NotifHooks.setHeadsUp", "after", enabled = { EngineGate.ready },
                ) {
                    val up = param.args.getOrNull(0) == true
                    val obj = param.thisObject ?: return
                    val (key, row) = keyAndRow(obj) ?: return
                    val result = core.handle(CoreEvent.HeadsUp(key, up))
                    adapter.execute(result.writes)
                    logOutcome("headsup($up)", result)

                    // A ROM without setPinnedStatus still pins the row; this is the only
                    // synchronous point where the core can see that and write the arrow.
                    if (up && !pinnedStatusHooked && row != null &&
                        adapter.snapshot(row)?.isPinned == true
                    ) {
                        val pinned = core.handle(CoreEvent.Pinned(key, true))
                        adapter.execute(pinned.writes)
                        logOutcome("pinned(true,fallback)", pinned)
                    }
                }
            }
        }
        val bound = if (SafeHooks.hookMethod("NotifHooks.setHeadsUp", method, hook) != null) 1 else 0
        NotifLog.i(
            "notif headsup hook bound=$bound " +
                "(${method.declaringClass.simpleName}.${method.name})"
        )
    }

    private fun installColdTriggers(cls: Class<*>, core: ExpandEngine) {
        for (name in listOf("onNotificationUpdated", "onAttachedToWindow", "setOnKeyguard")) {
            val hook = object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    SafeHooks.run(
                        "NotifHooks.$name", "after", enabled = { EngineGate.ready },
                    ) {
                        val obj = param.thisObject ?: return
                        val contentUpdate = name == "onNotificationUpdated" &&
                            adapter.caps.contentViewClass?.isInstance(obj) == true
                        val key = if (contentUpdate) {
                            adapter.registerEntry(param.args.getOrNull(0))
                        } else {
                            adapter.register(obj)
                        } ?: return
                        if (name == "onNotificationUpdated") refreshPrefs()
                        val event = when (name) {
                            "onNotificationUpdated" -> CoreEvent.Update(key)
                            "onAttachedToWindow" -> CoreEvent.Attach(key)
                            else -> CoreEvent.RowKeyguard(key, param.args.getOrNull(0) == true)
                        }
                        val result = core.handle(event)
                        adapter.execute(result.writes)
                        logOutcome(name, result)
                    }
                }
            }
            val resolved = if (name == "onNotificationUpdated") {
                adapter.caps.onNotificationUpdated
                    ?: adapter.caps.contentOnNotificationUpdated
            } else null
            if (name == "onNotificationUpdated" && resolved == null &&
                adapter.caps.binderInflateViews != null
            ) {
                val binderBound = installBinderUpdate(core)
                NotifLog.i(
                    "notif trigger onNotificationUpdated bound=$binderBound " +
                        "(NotificationRowBinderImpl.inflateViews)"
                )
                continue
            }
            val bound = if (resolved != null) {
                if (SafeHooks.hookMethod("NotifHooks.$name", resolved, hook) != null) 1 else 0
            } else {
                SafeHooks.hookAllMethods("NotifHooks.$name", cls, name, hook)
            }
            NotifLog.i(
                "notif trigger $name bound=$bound" +
                    if (resolved != null) " (${resolved.declaringClass.simpleName})" else ""
            )
        }
    }

    /**
     * A17's same-key re-post path: `NotificationRowBinderImpl.inflateViews(entry, …)` runs for
     * both first inflation and rebinds. `NotificationEntry.rowExists()` is false on the first
     * pass and true on the update, so only the update answers `CoreEvent.Update`.
     */
    private fun installBinderUpdate(core: ExpandEngine): Int {
        val method = adapter.caps.binderInflateViews ?: return 0
        val rowExists = adapter.caps.entryRowExists ?: return 0
        val hook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                SafeHooks.run(
                    "NotifHooks.onNotificationUpdated", "before", enabled = { EngineGate.ready },
                ) {
                    val entry = param.args.getOrNull(0) ?: return@run
                    val exists = try {
                        rowExists.invoke(entry) == true
                    } catch (t: Throwable) {
                        NotifLog.d {
                            "notif update rowExists failed: ${t.javaClass.simpleName}"
                        }
                        false
                    }
                    if (!exists) return@run
                    val key = adapter.registerEntry(entry) ?: return@run
                    refreshPrefs()
                    val result = core.handle(CoreEvent.Update(key))
                    adapter.execute(result.writes)
                    logOutcome("onNotificationUpdated", result)
                }
            }
        }
        return if (SafeHooks.hookMethod(
                "NotifHooks.onNotificationUpdated", method, hook,
            ) != null
        ) 1 else 0
    }

    private fun installShadeSystemExpanded(cls: Class<*>, core: ExpandEngine) {
        // OOS16 has setSystemExpanded(boolean). AOSP 16/17 removed it and only keeps
        // setUserExpanded(boolean, boolean) (Pixel 16 ExpandableNotificationRow.java:2776), so
        // the old name-based hook bound 0 and shade rewrites never ran.
        val system = adapter.caps.setSystemExpanded
        val method = system ?: adapter.caps.setUserExpanded2 ?: adapter.caps.setUserExpanded1
        if (method == null) {
            NotifLog.i("notif shade hook bound=0 (no setSystemExpanded/setUserExpanded)")
            return
        }
        val viaUser = system == null
        val hook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                SafeHooks.run(
                    "NotifHooks.setSystemExpanded", "before", enabled = { EngineGate.ready },
                ) {
                    if (EngineWriteScope.isSuppressed()) return
                    if (param.args.getOrNull(0) == true) return
                    val row = param.thisObject ?: return
                    val key = adapter.register(row) ?: return
                    val snap = adapter.snapshot(row) ?: return
                    // A summary renders through this setter every time; the group write runs
                    // after the original so it is not overwritten by SystemUI's own bookkeeping.
                    if (snap.isGroupSummary || snap.isSummaryWithChildren) return
                    val result = core.handle(CoreEvent.ShadeSystemExpanded(key, false))
                    val rewrite = result.writes.filter {
                        it.surface == CoreSurface.SHADE && it.property == "isSystemExpanded" &&
                            it.value == true
                    }
                    if (rewrite.isNotEmpty()) {
                        adapter.execute(rewrite, argParam = param)
                    }
                    adapter.execute(result.writes.filterNot { it in rewrite })
                    logOutcome("shade-expanded(false)", result)
                }
            }

            override fun afterHookedMethod(param: MethodHookParam) {
                SafeHooks.run(
                    "NotifHooks.setSystemExpanded", "after", enabled = { EngineGate.ready },
                ) {
                    if (EngineWriteScope.isSuppressed()) return
                    if (param.args.getOrNull(0) == true) return
                    val row = param.thisObject ?: return
                    val key = adapter.register(row) ?: return
                    val snap = adapter.snapshot(row) ?: return
                    if (!(snap.isGroupSummary || snap.isSummaryWithChildren)) return
                    val result = core.handle(CoreEvent.ShadeSystemExpanded(key, false))
                    adapter.execute(result.writes)
                    logOutcome("shade-summary(false)", result)
                }
            }
        }
        val bound = if (SafeHooks.hookMethod("NotifHooks.setSystemExpanded", method, hook) != null) 1 else 0
        NotifLog.i(
            "notif shade hook bound=$bound " +
                "(${method.declaringClass.simpleName}.${method.name} viaUser=$viaUser)"
        )
    }

    private fun installIsExpanded(core: ExpandEngine) {
        val method = adapter.caps.isExpandedArg
        if (method == null) {
            NotifLog.i("notif ls gate not installed: isExpanded(boolean) missing " +
                "(isExpanded\$1 is read-only)")
            return
        }
        val hook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                SafeHooks.run(
                    "NotifHooks.isExpanded", "before", enabled = { EngineGate.ready },
                ) {
                    if (param.args.getOrNull(0) == true) return
                    val row = param.thisObject ?: return
                    // Hot path (measure/scroll call this constantly): the cheap field read
                    // exits every shade row before any registry or snapshot work.
                    if (!adapter.isOnKeyguard(row)) return
                    val key = adapter.register(row) ?: return
                    val result = core.handle(CoreEvent.SystemIsExpanded(key, false))
                    val allow = result.writes.any {
                        it.surface == CoreSurface.LS && it.property == "allowOnKeyguard" &&
                            it.value == true
                    }
                    if (allow) {
                        param.args[0] = true
                    }
                    logLsOnce(key, result, allow)
                }
            }
        }
        if (SafeHooks.hookMethod("NotifHooks.isExpanded", method, hook) != null) {
            NotifLog.i("notif ls gate installed")
        }
    }

    /**
     * Hot-path log throttle for `installIsExpanded`.
     *
     * One line is kept per key and state; repeats only bump a counter that is reported as
     * `repeats=<n>` on the next state line. The decision ring records the rare READ_REWRITTEN
     * answer once per key and state; SKIPs never reach it.
     */
    private fun logLsOnce(key: String, result: CoreResult, flip: Boolean) {
        val decision = result.decision
        val gate = lsLog.shouldLog("isExpanded(false)", key, "${decision}|${result.reason}")
        if (!gate.log) return
        if (decision == CoreDecision.READ_REWRITTEN) {
            DiagRecorder.decision(
                label = "isExpanded(false)",
                decision = decision.name,
                reason = result.reason,
                key = key,
                atMs = SystemClock.elapsedRealtime(),
            )
        }
        val repeats = if (gate.suppressed > 0) " repeats=${gate.suppressed}" else ""
        NotifLog.d {
            "ls gate key=$key decision=$decision reason=${result.reason} flip=$flip " +
                "writes=${result.writes.size}$repeats"
        }
    }

    private fun installResetUserExpansion(cls: Class<*>, core: ExpandEngine) {
        val hook = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                SafeHooks.run(
                    "NotifHooks.resetUserExpansion", "after", enabled = { EngineGate.ready },
                ) {
                    val row = param.thisObject ?: return
                    val key = adapter.register(row) ?: return
                    val result = core.handle(CoreEvent.ResetUserExpansion(key))
                    adapter.execute(result.writes)
                    logOutcome("resetUserExpansion", result)
                }
            }
        }
        val bound = SafeHooks.hookAllMethods("NotifHooks.resetUserExpansion", cls, "resetUserExpansion", hook)
        NotifLog.i("notif resetUserExpansion bound=$bound")
    }

    // ── prefs ────────────────────────────────────────────────────────────────

    private fun refreshPrefs() {
        try {
            val groupCapable = try { adapter.caps.groupCapable } catch (t: Throwable) { false }
            prefsFacts = PrefsFacts(
                shadeEnabled = prefs.isFeatureEnabled("expand_shade_enabled"),
                lockscreenEnabled = prefs.isFeatureEnabled("expand_lockscreen_enabled"),
                excludedApps = prefs.getExcludedApps(),
                groupParentsEnabled = prefs.isFeatureEnabled("expand_group_parents_enabled") && groupCapable,
                groupChildrenEnabled = prefs.isOptInEnabled("expand_group_children_enabled") && groupCapable,
                headsupEnabled = prefs.isFeatureEnabled("expand_headsup_enabled"),
                headsupHooksDisabled = prefs.isKillSwitchActive("disable_headsup_hooks_enabled"),
            )
            NotifLog.enabled = prefs.isOptInEnabled("notif_debug_logging")
            engine?.prefs = prefsFacts
            val snapshot = "shade=${prefsFacts.shadeEnabled} ls=${prefsFacts.lockscreenEnabled} " +
                "excluded=${prefsFacts.excludedApps.size} parents=${prefsFacts.groupParentsEnabled} " +
                "children=${prefsFacts.groupChildrenEnabled} headsup=${prefsFacts.headsupEnabled} " +
                "hudKill=${prefsFacts.headsupHooksDisabled} debug=${NotifLog.enabled}"
            if (snapshot != lastPrefsSnapshot) {
                lastPrefsSnapshot = snapshot
                NotifLog.i("prefs $snapshot")
            }
        } catch (t: Throwable) {
            NotifLog.e("notif prefs refresh failed: $t")
        }
    }

    private fun logOutcome(label: String, result: CoreResult) {
        val key = KEY_IN_LOG.find(result.logLine)?.groupValues?.get(1) ?: "unknown"
        var repeats = 0
        if (label in HOT_LABELS) {
            val hot = hotLog.shouldLog(label, key, "${result.decision}|${result.reason}")
            if (!hot.log) return
            repeats = hot.suppressed
        }
        // `isExpanded(boolean)` runs on every measure/scroll pass. Recording its SKIPs would put a
        // hash + ring write on that hot path; only the rare READ_REWRITTEN answer is worth it.
        val interesting = label != "isExpanded(false)" ||
            result.decision == CoreDecision.READ_REWRITTEN
        if (interesting) {
            DiagRecorder.decision(
                label = label,
                decision = result.decision.name,
                reason = result.reason,
                key = key,
                atMs = SystemClock.elapsedRealtime(),
            )
        }
        val repeatText = if (repeats > 0) " repeats=$repeats" else ""
        NotifLog.d {
            "notif $label ${result.decision} reason=${result.reason} key-writes=${result.writes.size}" +
                repeatText + " :: ${result.logLine}"
        }
    }

    private companion object {
        val KEY_IN_LOG = Regex("key=(\\S+)")
        val HOT_LABELS = setOf(
            "shade-expanded(false)",
            "shade-summary(false)",
            "onAttachedToWindow",
            "setOnKeyguard",
            "onNotificationUpdated",
        )
    }
}
