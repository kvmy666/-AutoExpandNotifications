package io.github.kvmy666.autoexpand.hook.notif.systemui

import android.app.Notification
import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import io.github.kvmy666.autoexpand.hook.PrefsBridge
import io.github.kvmy666.autoexpand.hook.SafeHooks
import io.github.kvmy666.autoexpand.hook.notif.EngineGate
import io.github.kvmy666.autoexpand.hook.notif.HookTargetResolver
import io.github.kvmy666.autoexpand.hook.notif.NotifLog
import io.github.kvmy666.autoexpand.hook.notif.core.CoreSurface
import io.github.kvmy666.autoexpand.hook.notif.core.CoreWorld
import io.github.kvmy666.autoexpand.hook.notif.core.CoreWrite
import io.github.kvmy666.autoexpand.hook.notif.core.ExpandEngine
import io.github.kvmy666.autoexpand.hook.notif.core.RowSnapshot
import io.github.kvmy666.autoexpand.hook.notif.diag.DiagRecorder
import io.github.kvmy666.autoexpand.hook.notif.diag.DiagState
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

/**
 * The user's arrow gesture, tracked with a thread-local depth.
 *
 * `GroupExpansionManagerImpl.setGroupExpanded` is called both by a real arrow tap and by
 * SystemUI's own bulk collapses. Only a frame beneath the arrow listener counts as user intent,
 * so the manager hook asks this object whether an arrow click is on the stack. Our own
 * programmatic arrow write runs inside [programmatic], which suppresses the marker.
 */
object ArrowIntent {
    private val depth = object : ThreadLocal<Int>() {
        override fun initialValue(): Int = 0
    }
    private val suppressed = object : ThreadLocal<Boolean>() {
        override fun initialValue(): Boolean = false
    }

    fun enter() {
        if (suppressed.get() == true) return
        depth.set((depth.get() ?: 0) + 1)
    }

    fun exit() {
        val d = depth.get() ?: 0
        if (d > 0) depth.set(d - 1)
    }

    fun active(): Boolean = (depth.get() ?: 0) > 0

    fun <T> programmatic(block: () -> T): T {
        val previous = suppressed.get() == true
        suppressed.set(true)
        return try {
            block()
        } finally {
            suppressed.set(previous)
        }
    }
}

/**
 * Marks the synchronous auto-HUD write that must not reach
 * `StatusBarNotificationPresenter.onExpandClicked`.
 *
 * The live row's pinned branch (ExpandableNotificationRow.java:293-305) ends in
 * `onExpandClicked(entry, z)`, and the presenter forwards to
 * `HeadsUpManagerImpl.setExpanded(true)` (StatusBarNotificationPresenter.java:136-138), which
 * cancels the HUD's auto-removal callback (HeadsUpManagerImpl.java:275-284). Wrapping only our
 * own click in this scope lets the row keep its field/listener/height writes while the presenter
 * hook drops the one call that would make the banner sticky. A real user tap runs at depth 0 and
 * reaches the presenter untouched.
 */
object HudWriteScope {
    private val depth = object : ThreadLocal<Int>() {
        override fun initialValue(): Int = 0
    }

    fun suppressPresenter(block: () -> Unit) {
        depth.set((depth.get() ?: 0) + 1)
        try {
            block()
        } finally {
            val d = (depth.get() ?: 0) - 1
            depth.set(if (d > 0) d else 0)
        }
    }

    fun isSuppressed(): Boolean = (depth.get() ?: 0) > 0
}

/**
 * The only reflection layer.
 *
 * Every field/method read and write the engine asks for happens here. The pure [ExpandEngine]
 * never imports Android, Xposed or a view type, and the hooks in `NotifHooks` only translate a
 * SystemUI call into a `CoreEvent`.
 */
class SystemUiAdapter(
    private val prefs: PrefsBridge,
) : CoreWorld {

    lateinit var caps: Capabilities
        private set

    private var engine: ExpandEngine? = null

    /** key -> row. Weak so a detached row is not pinned by the module. */
    private val rows = ConcurrentHashMap<String, WeakReference<Any>>()
    /** key -> NotificationEntry, for HUD substitution. */
    private val entries = ConcurrentHashMap<String, WeakReference<Any>>()
    /** package -> summary keys currently in the registry, verified live on read. */
    private val summaryKeys = ConcurrentHashMap<String, MutableSet<String>>()
    /** Packages already back-filled once from the registry; later summaries register themselves. */
    private val summaryScanned = ConcurrentHashMap.newKeySet<String>()
    /** The key whose HUD expansion is being forced through the layout primitives. */
    @Volatile private var fallbackKey: String? = null
    /** True only when the presenter hook installed; gates the auto-HUD arrow write. */
    @Volatile private var presenterSuppression = false

    @Volatile private var powerManager: PowerManager? = null
    @Volatile private var powerContext: Context? = null

    /**
     * True once `Application.onCreate` has captured the process context. Before that, the
     * `GroupEntry.ROOT_ENTRY` static read must not run: it initializes `GroupEntry`, whose
     * initializer depends on SystemUI's dependency graph.
     */
    @Volatile private var runtimeReady = false

    private val logged = ConcurrentHashMap.newKeySet<String>()

    private val notificationWhen: Field? by lazy {
        try {
            Notification::class.java.getField("when")
        } catch (t: Throwable) {
            NotifLog.d { "adapter Notification.when unavailable: ${t.javaClass.simpleName}" }
            null
        }
    }

    private val notificationFlags: Field? by lazy {
        try {
            Notification::class.java.getField("flags")
        } catch (t: Throwable) {
            NotifLog.d { "adapter Notification.flags unavailable: ${t.javaClass.simpleName}" }
            null
        }
    }

    private val internalExpandButtonId: Int by lazy {
        try {
            Class.forName("com.android.internal.R\$id").getField("expand_button").getInt(null)
        } catch (t: Throwable) {
            NotifLog.d { "adapter internal expand_button id unavailable: ${t.javaClass.simpleName}" }
            0
        }
    }

    fun bind(lpparam: XC_LoadPackage.LoadPackageParam, prefs: PrefsBridge): Boolean {
        HookTargetResolver.prepare(lpparam.appInfo?.sourceDir, prefs.appContext)
        caps = Capabilities.resolve(lpparam.classLoader)
        return caps.missingRequired().isEmpty()
    }

    fun attachEngine(engine: ExpandEngine) {
        this.engine = engine
        DiagState.adapter = this
    }

    /** The capability object even when a required piece is missing (the dump needs the miss). */
    fun capabilitiesForDiag(): Capabilities? = if (::caps.isInitialized) caps else Capabilities.peek()

    fun runtimeReadyForDiag(): Boolean = runtimeReady

    fun engineInstalledForDiag(): Boolean = engine != null

    /** Re-resolve the context-backed services after `Application.onCreate` captured prefs. */
    fun refreshContext() {
        powerManager = null
        powerContext = null
        runtimeReady = true
        HookTargetResolver.prepare(null, prefs.appContext)
    }

    // ── registry ─────────────────────────────────────────────────────────────

    fun register(row: Any): String? {
        val entry = entryOf(row) ?: return null
        val key = callString(caps.entryGetKey, entry) ?: return null
        entries[key] = WeakReference(entry)
        rows[key] = WeakReference(row)
        noteSummary(key, row)
        return key
    }

    fun registerEntry(entry: Any?): String? {
        entry ?: return null
        val key = callString(caps.entryGetKey, entry) ?: return null
        entries[key] = WeakReference(entry)
        val row = callAny(caps.entryGetRow, entry)
        if (row != null) {
            rows[key] = WeakReference(row)
            noteSummary(key, row)
        }
        return key
    }

    fun entryFor(key: String): Any? = entries[key]?.get()

    fun rowFor(key: String): Any? {
        rows[key]?.get()?.let { return it }
        val entry = entries[key]?.get() ?: return null
        val row = callAny(caps.entryGetRow, entry) ?: return null
        rows[key] = WeakReference(row)
        noteSummary(key, row)
        return row
    }

    fun keyOf(row: Any): String? = entryOf(row)?.let { callString(caps.entryGetKey, it) }

    /** Cheap keyguard read for the hot `isExpanded(boolean)` hook. */
    fun isOnKeyguard(row: Any): Boolean = boolField(caps.fOnKeyguard, row, "mOnKeyguard")

    fun isPinnedStatus(status: Any?): Boolean {
        if (status is Boolean) return status
        status ?: return false
        return callBool(caps.pinnedStatusIsPinned, status)
    }

    private fun noteSummary(key: String, row: Any) {
        if (!rowIsSummary(row)) return
        val pkg = rowPackage(row) ?: return
        summaryKeys.computeIfAbsent(pkg) { ConcurrentHashMap.newKeySet() }.add(key)
    }

    // ── CoreWorld ────────────────────────────────────────────────────────────

    override fun snapshot(key: String): RowSnapshot? {
        val row = rowFor(key) ?: return null
        return snapshot(row)
    }

    override fun summaries(): List<RowSnapshot> {
        val out = ArrayList<RowSnapshot>()
        val seen = HashSet<String>()
        for (ref in rows.values.toList()) {
            val row = ref.get() ?: continue
            val view = row as? View
            if (view != null && !view.isAttachedToWindow) continue
            val snap = snapshot(row) ?: continue
            if (!(snap.isGroupSummary || snap.isSummaryWithChildren)) continue
            if (snap.onKeyguard) continue
            if (!seen.add(snap.key)) continue
            out += snap
        }
        return out
    }

    fun snapshot(row: Any): RowSnapshot? {
        val entry = entryOf(row) ?: return null
        val sbn = sbnOf(entry) ?: return null
        val key = callString(caps.sbnKey, sbn) ?: return null
        // Every snapshot also refreshes the registry: `childrenOf` reads child rows and the
        // core may write one of their keys, so the row has to be resolvable by key afterwards.
        if (entries[key]?.get() !== entry) entries[key] = WeakReference(entry)
        if (rows[key]?.get() !== row) rows[key] = WeakReference(row)
        noteSummary(key, row)
        val pkg = callString(caps.sbnPackage, sbn)
        val groupKey = callString(caps.sbnGroupKey, sbn)
        val notification = callAny(caps.sbnNotification, sbn)
        val postTime = callLong(caps.sbnPostTime, sbn)
        val whenRaw = notification?.let { longField(notificationWhen, it, "Notification.when") } ?: 0L
        val flags = notification?.let { intField(notificationFlags, it, "Notification.flags") } ?: 0
        val whenMillis = if (whenRaw > 0L) whenRaw else postTime
        val isSummary = (flags and Notification.FLAG_GROUP_SUMMARY) != 0
        val expanded = if (caps.isExpandedArg != null) {
            callBool(caps.isExpandedArg, row, true)
        } else {
            callBool(caps.isExpandedNoArg, row)
        }

        return RowSnapshot(
            key = key,
            pkg = pkg,
            groupKey = groupKey,
            onKeyguard = boolField(caps.fOnKeyguard, row, "mOnKeyguard"),
            isHeadsUp = boolField(caps.fIsHeadsUp, row, "mIsHeadsUp"),
            isPinned = callBool(caps.isPinned, row),
            isChildInGroup = callBool(caps.isChildInGroup, row),
            isSummaryWithChildren = callBool(caps.isSummaryWithChildren, row),
            isGroupSummary = isSummary,
            expandedUngated = expanded,
            hasUserChangedExpansion = boolField(caps.fHasUserChangedExpansion, row, "mHasUserChangedExpansion"),
            userExpanded = boolField(caps.fUserExpanded, row, "mUserExpanded"),
            groupExpanded = callBool(caps.isGroupExpanded, row),
            pipelineGrouped = pipelineGroupedOf(entry),
            pkgHasLiveSummary = pkgHasLiveSummary(pkg),
            whenMillis = whenMillis,
            postTime = postTime,
            expandedWhenPinned = boolField(caps.fExpandedWhenPinned, row, "mExpandedWhenPinned"),
            // The field is what lets the adapter attempt an arrow at all. `arrowCapable` is the
            // stricter "cast/reflective onClick resolved" test used to decide whether the height
            // fallback must be installed; a field without a usable onClick still reaches the
            // view-id/height fallbacks because the core is allowed to emit the arrow write.
            arrowPresent = caps.fExpandClickListener != null,
            childCount = attachedChildren(row).size,
            isDozing = isDozing(),
        )
    }

    override fun childrenOf(summaryKey: String): List<RowSnapshot> {
        val row = rowFor(summaryKey) ?: return emptyList()
        val out = ArrayList<RowSnapshot>()
        for (child in attachedChildren(row)) {
            snapshot(child)?.let { out += it }
        }
        return out
    }

    override fun summaryKeyOf(key: String): String? {
        val entry = entryFor(key) ?: rowFor(key)?.let { entryOf(it) } ?: return null
        val parent = callAny(caps.getParent, entry) ?: return null
        if (caps.groupEntryClass?.isInstance(parent) != true) return null
        val summary = callAny(caps.getGroupSummary, parent)
            ?: caps.fGroupSummary?.let { fieldValue(it, parent, "GroupEntry.mSummary") }
            ?: return null
        return callString(caps.entryGetKey, summary)
    }

    override fun wallNow(): Long = System.currentTimeMillis()

    override fun uptimeNow(): Long = SystemClock.uptimeMillis()

    // ── pipeline helpers ─────────────────────────────────────────────────────

    private fun pipelineGroupedOf(entry: Any): Boolean? {
        val getParent = caps.getParent ?: return null
        val groupEntry = caps.groupEntryClass ?: return null
        val parent = callAny(getParent, entry) ?: return null
        if (!groupEntry.isInstance(parent)) return null
        // Read `ROOT_ENTRY` only after the process context exists. The handle is presence-only
        // until then, and `resolve()` caches a null (UNAVAILABLE) rather than throwing.
        val rootEntry = if (runtimeReady) caps.rootEntry.resolve() else null
        if (rootEntry != null && parent === rootEntry) return false
        val summary = callAny(caps.getGroupSummary, parent)
            ?: caps.fGroupSummary?.let { fieldValue(it, parent, "GroupEntry.mSummary") }
        return if (summary != null) true else null
    }

    private fun pkgHasLiveSummary(pkg: String?): Boolean {
        if (pkg == null) return false
        val set = summaryKeys.computeIfAbsent(pkg) { ConcurrentHashMap.newKeySet() }
        // One back-fill for rows registered before their summary: a summary that arrives later
        // calls noteSummary itself, so this scan is not repeated on every single-row snapshot.
        if (summaryScanned.add(pkg)) {
            for ((key, ref) in rows) {
                val row = ref.get() ?: continue
                if (rowPackage(row) == pkg && rowIsSummary(row)) set.add(key)
            }
        }
        val it = set.iterator()
        while (it.hasNext()) {
            val key = it.next()
            val row = rowFor(key)
            if (row == null || !isAttached(row) || !rowIsSummary(row)) {
                it.remove()
                continue
            }
            return true
        }
        return false
    }

    private fun attachedChildren(row: Any): List<Any> {
        val container = caps.fChildrenContainer?.let { fieldValue(it, row, "mChildrenContainer") } ?: return emptyList()
        val raw = (caps.fAttachedChildren?.let { fieldValue(it, container, "mAttachedChildren") } as? List<*>)
            ?: (callAny(caps.capsAttachedChildren, container) as? List<*>)
            ?: return emptyList()
        return raw.filterNotNull()
    }

    private fun rowIsSummary(row: Any): Boolean {
        val entry = entryOf(row) ?: return false
        val sbn = sbnOf(entry) ?: return false
        val notification = callAny(caps.sbnNotification, sbn) ?: return false
        val flags = intField(notificationFlags, notification, "Notification.flags")
        return (flags and Notification.FLAG_GROUP_SUMMARY) != 0
    }

    private fun rowPackage(row: Any): String? {
        val entry = entryOf(row) ?: return null
        val sbn = sbnOf(entry) ?: return null
        return callString(caps.sbnPackage, sbn)
    }

    private fun isAttached(row: Any): Boolean =
        try { (row as? View)?.isAttachedToWindow == true } catch (t: Throwable) {
            logOnce("attached") { "isAttachedToWindow failed: ${t.javaClass.simpleName}" }
            false
        }

    private fun isDozing(): Boolean {
        val ctx = prefs.appContext ?: run {
            logOnce("dozing-context") { "isDozing: app context unavailable — assuming interactive" }
            return false
        }
        val pm = if (powerContext === ctx) {
            powerManager
        } else {
            powerContext = ctx
            powerManager = try {
                ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
            } catch (t: Throwable) {
                logOnce("dozing-service") { "isDozing: PowerManager unavailable: ${t.javaClass.simpleName}" }
                null
            }
            powerManager
        } ?: run {
            logOnce("dozing-null") { "isDozing: PowerManager missing — assuming interactive" }
            return false
        }
        return try {
            !pm.isInteractive
        } catch (t: Throwable) {
            logOnce("dozing-read") { "isDozing: isInteractive failed: ${t.javaClass.simpleName}" }
            false
        }
    }

    // ── write execution ──────────────────────────────────────────────────────

    fun execute(
        writes: List<CoreWrite>,
        rowForKey: (String) -> Any? = { rowFor(it) },
        argParam: XC_MethodHook.MethodHookParam? = null,
    ) {
        for (write in writes) {
            val row = rowForKey(write.key)
            val outcome = when (write.surface) {
                CoreSurface.HUD -> when (write.property) {
                    "arrowExpand" -> if (row != null) {
                        expandPinned(row, write.key, toggle = false)
                    } else {
                        skipLogged("hud ${write.property}", write.key, "no-row")
                    }
                    "arrowToggle" -> if (row != null) {
                        expandPinned(row, write.key, toggle = true)
                    } else {
                        skipLogged("hud ${write.property}", write.key, "no-row")
                    }
                    "expandedWhenPinned" ->
                        if (write.value == false) clearExpandedWhenPinned(row, write.key)
                        else WriteOutcome.skipped("value-true")
                    "replaceEntry" -> {
                        NotifLog.d {
                            "hud replace delegated to entry hook key=${write.key} fresh=${write.value}"
                        }
                        WriteOutcome.applied("entry-hook")
                    }
                    else -> ignoreLogged("hud", write.key, write.property)
                }
                CoreSurface.SHADE -> when (write.property) {
                    "isSystemExpanded" -> if (write.value == true) {
                        if (argParam != null) {
                            argParam.args[0] = true
                            NotifLog.d { "shade rewrite setSystemExpanded(false)->true key=${write.key}" }
                            WriteOutcome.applied("argument")
                        } else {
                            setSystemExpanded(row, true, write.key)
                        }
                    } else {
                        WriteOutcome.skipped("value-false")
                    }
                    "userExpansion" -> if (write.value == false) {
                        setUserExpanded(row, false, false, write.key)
                    } else {
                        WriteOutcome.skipped("value-true")
                    }
                    "reselectLayout" -> if (row != null) {
                        reselectChildLayout(row, write.key)
                    } else {
                        skipLogged("group child layout", write.key, "no-row")
                    }
                    else -> ignoreLogged("shade", write.key, write.property)
                }
                CoreSurface.GROUP -> if (write.property == "groupExpanded") {
                    setGroupExpanded(row, write.value == true, write.key)
                } else {
                    ignoreLogged("group", write.key, write.property)
                }
                CoreSurface.LS -> if (write.value == true) {
                    NotifLog.d { "ls allowOnKeyguard marker key=${write.key} (argument only)" }
                    WriteOutcome.applied("argument")
                } else {
                    WriteOutcome.skipped("value-false")
                }
                CoreSurface.STATE -> {
                    NotifLog.d { "state key=${write.key} property=${write.property} value=${write.value}" }
                    WriteOutcome.applied()
                }
            }
            record(write, outcome)
        }
    }

    private fun record(write: CoreWrite, outcome: WriteOutcome) {
        val surface = write.surface.name
        when (outcome.status) {
            WriteStatus.APPLIED -> DiagRecorder.applied(surface, write.property)
            WriteStatus.SKIPPED -> DiagRecorder.skipped(surface, write.property,
                outcome.reason.ifBlank { "unspecified" })
            WriteStatus.FAILED -> DiagRecorder.failed(surface, write.property,
                outcome.reason.ifBlank { "unknown" })
        }
    }

    private fun skipLogged(label: String, key: String, reason: String): WriteOutcome {
        NotifLog.d { "$label skipped key=$key reason=$reason" }
        return WriteOutcome.skipped(reason)
    }

    private fun ignoreLogged(surface: String, key: String, property: String): WriteOutcome {
        NotifLog.d { "$surface write ignored key=$key property=$property" }
        return WriteOutcome.skipped("ignored")
    }

    /**
     * Drives the row's own arrow. [toggle] is the user-swipe path: it must run even when the
     * banner is already pinned-expanded, because clicking the arrow then collapses it. The
     * auto/HUD path only ever expands, so it requires `!expandedWhenPinned`.
     */
    private fun expandPinned(row: Any, key: String, toggle: Boolean): WriteOutcome {
        val snap = snapshot(row)
        val before = snap?.expandedWhenPinned ?: false
        if (snap == null) {
            NotifLog.d { "hud ${verb(toggle)} pinned skipped key=$key reason=no-snapshot" }
            return WriteOutcome.skipped("no-snapshot")
        }
        if (!snap.isPinned || (!toggle && snap.expandedWhenPinned)) {
            val reason = if (!snap.isPinned) "not-pinned" else "already-expanded"
            NotifLog.d {
                "hud ${verb(toggle)} pinned skipped key=$key " +
                    "reason=pinned=${snap.isPinned} expanded=${snap.expandedWhenPinned}"
            }
            return WriteOutcome.skipped(reason)
        }
        if (snap.onKeyguard || snap.isDozing) {
            NotifLog.d { "hud ${verb(toggle)} pinned skipped key=$key reason=keyguard/dozing" }
            return WriteOutcome.skipped("keyguard/dozing")
        }

        val listener = caps.fExpandClickListener?.let { fieldValue(it, row, "mExpandClickListener") }
        val view = row as? View
        // The height/visible-type hooks are installed only when the arrow is not usable
        // (`installAuxHooks`). Counting a fallback on an arrow-capable build would report an
        // applied write that never ran.
        val heightFallback = !caps.arrowCapable &&
            (caps.getIntrinsicHeight != null || caps.getPinnedHeadsUpHeight != null)

        if (toggle) {
            // The user gesture may pin the banner open, so it must reach the presenter untouched.
            if (listener != null && view != null) {
                val clicked = try {
                    ArrowIntent.programmatic { clickArrow(listener, view) }
                    true
                } catch (t: Throwable) {
                    NotifLog.e("hud arrow ${verb(toggle)} failed key=$key: $t")
                    false
                }
                if (clicked) {
                    logHudPrimitive(key, toggle, before, "arrow")
                    return WriteOutcome.applied("arrow")
                }
            } else {
                NotifLog.d { "hud arrow listener unusable key=$key — trying view id" }
            }

            val button = findExpandButton(row as? View, 0)
            if (button != null) {
                try {
                    button.performClick()
                    logHudPrimitive(key, toggle, before, "viewid")
                    return WriteOutcome.applied("viewid")
                } catch (t: Throwable) {
                    NotifLog.e("hud view-id arrow click failed key=$key: $t")
                }
            }

            fallbackKey = key
            NotifLog.i(
                "hud toggle pinned key=$key expandedWhenPinned=$before primitive=height " +
                    "reason=arrow-unavailable"
            )
            if (heightFallback) DiagRecorder.applied(CoreSurface.HUD.name, "arrowFallback")
            return WriteOutcome.skipped("arrow-unavailable")
        }

        // Auto/HUD write. Clicking the arrow without suppressing its presenter tail would cancel
        // the HUD's auto-removal, so the arrow only runs inside HudWriteScope.
        if (presenterSuppression) {
            if (listener != null && view != null) {
                val clicked = try {
                    ArrowIntent.programmatic {
                        HudWriteScope.suppressPresenter { clickArrow(listener, view) }
                    }
                    true
                } catch (t: Throwable) {
                    NotifLog.e("hud arrow ${verb(toggle)} failed key=$key: $t")
                    false
                }
                if (clicked) {
                    logHudPrimitive(key, toggle, before, "arrow")
                    return WriteOutcome.applied("arrow")
                }
            } else {
                NotifLog.d { "hud arrow listener unusable key=$key — trying view id" }
            }

            val button = findExpandButton(row as? View, 0)
            if (button != null) {
                try {
                    HudWriteScope.suppressPresenter { button.performClick() }
                    logHudPrimitive(key, toggle, before, "viewid")
                    return WriteOutcome.applied("viewid")
                } catch (t: Throwable) {
                    NotifLog.e("hud view-id arrow click failed key=$key: $t")
                }
            }

            fallbackKey = key
            NotifLog.i("hud expand pinned key=$key age=0 primitive=height reason=arrow-unavailable")
            if (heightFallback) DiagRecorder.applied(CoreSurface.HUD.name, "arrowFallback")
            return WriteOutcome.skipped("arrow-unavailable")
        }

        // Without the presenter hook the arrow would make the banner sticky. Write the row's
        // pinned state directly instead: field, listener, notifyHeightChanged — no presenter.
        if (expandPinnedState(row, key, before)) return WriteOutcome.applied("pinned-state")
        fallbackKey = key
        NotifLog.i("hud expand pinned key=$key age=0 primitive=height reason=pinned-state-unavailable")
        if (heightFallback) DiagRecorder.applied(CoreSurface.HUD.name, "arrowFallback")
        return WriteOutcome.skipped("pinned-state-unavailable")
    }

    private fun clickArrow(listener: Any, view: View) {
        val fast = listener as? View.OnClickListener
        if (fast != null) {
            fast.onClick(view)
        } else {
            // A ROM may declare the listener without the interface; the resolved field type still
            // carries onClick(View), so invoke it directly.
            val onClick = caps.arrowOnClick
                ?: throw IllegalStateException("onClick(View) unresolved")
            onClick.invoke(listener, view)
        }
    }

    /**
     * Direct `ExpandableNotificationRow.java:293-305` pinned branch minus `onExpandClicked`.
     * Sets the field, tells the expansion listener, then remeasures. Never touches the user
     * expansion fields and never posts.
     */
    private fun expandPinnedState(row: Any, key: String, before: Boolean): Boolean {
        val field = caps.fExpandedWhenPinned ?: run {
            NotifLog.d { "hud pinned-state skipped key=$key reason=mExpandedWhenPinned missing" }
            return false
        }
        val notify = caps.notifyHeightChanged ?: run {
            NotifLog.d { "hud pinned-state skipped key=$key reason=notifyHeightChanged missing" }
            return false
        }
        try {
            field.setBoolean(row, true)
        } catch (t: Throwable) {
            NotifLog.e("hud pinned-state failed key=$key: $t")
            return false
        }

        val listener = caps.fExpansionChangedListener?.let {
            fieldValue(it, row, "mExpansionChangedListener")
        }
        val onChanged = caps.expansionListenerOnChanged
        if (listener != null && onChanged != null) {
            try {
                onChanged.invoke(listener, true)
            } catch (t: Throwable) {
                NotifLog.e("hud pinned-state listener failed key=$key: $t")
            }
        } else {
            NotifLog.d {
                "hud pinned-state listener missing key=$key " +
                    "field=${caps.fExpansionChangedListener != null} method=${onChanged != null}"
            }
        }

        try {
            notify.invoke(row, true)
        } catch (t: Throwable) {
            NotifLog.e("hud pinned-state notifyHeightChanged failed key=$key: $t")
            return false
        }
        NotifLog.i(
            "hud expand pinned key=$key age=0 primitive=pinned-state " +
                "reason=no-presenter-suppression before=$before"
        )
        return true
    }

    private fun verb(toggle: Boolean): String = if (toggle) "toggle" else "expand"

    private fun logHudPrimitive(key: String, toggle: Boolean, before: Boolean, primitive: String) {
        if (toggle) {
            NotifLog.d {
                "hud toggle pinned key=$key expandedWhenPinned=$before primitive=$primitive"
            }
        } else {
            NotifLog.d { "hud expand pinned key=$key age=0 primitive=$primitive" }
        }
    }

    private fun findExpandButton(root: View?, depth: Int): View? {
        val view = root ?: return null
        if (depth > 0 && view.javaClass.name.contains("ExpandableNotificationRow")) return null
        if (isExpandButton(view)) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val found = findExpandButton(view.getChildAt(i), depth + 1)
                if (found != null) return found
            }
        }
        return null
    }

    private fun isExpandButton(view: View): Boolean {
        val className = view.javaClass.name
        if (className != "com.android.internal.widget.NotificationExpandButton") return false
        if (view.id == internalExpandButtonId) return true
        return try {
            view.resources.getResourceEntryName(view.id) == "expand_button"
        } catch (t: Throwable) {
            logOnce("expand-entry-name") { "expand_button resource name failed: ${t.javaClass.simpleName}" }
            false
        }
    }

    private fun clearExpandedWhenPinned(row: Any?, key: String): WriteOutcome {
        if (fallbackKey == key) fallbackKey = null
        val field = caps.fExpandedWhenPinned ?: run {
            NotifLog.d { "hud clear pinned skipped key=$key reason=mExpandedWhenPinned missing" }
            return WriteOutcome.skipped("field-missing")
        }
        if (row == null) {
            NotifLog.d { "hud clear pinned skipped key=$key reason=no-row" }
            return WriteOutcome.skipped("no-row")
        }
        return try {
            field.setBoolean(row, false)
            NotifLog.d { "hud clear pinned key=$key" }
            WriteOutcome.applied()
        } catch (t: Throwable) {
            NotifLog.e("hud clear pinned failed key=$key: $t")
            WriteOutcome.failed(t.javaClass.simpleName)
        }
    }

    private fun setSystemExpanded(row: Any?, value: Boolean, key: String): WriteOutcome {
        val method = caps.setSystemExpanded ?: run {
            NotifLog.d { "shade isSystemExpanded skipped key=$key reason=setter missing" }
            return WriteOutcome.skipped("setter-missing")
        }
        if (row == null) {
            NotifLog.d { "shade isSystemExpanded skipped key=$key reason=no-row" }
            return WriteOutcome.skipped("no-row")
        }
        return try {
            method.invoke(row, value)
            NotifLog.d { "shade isSystemExpanded=$value key=$key" }
            WriteOutcome.applied()
        } catch (t: Throwable) {
            NotifLog.e("shade setSystemExpanded failed key=$key: $t")
            WriteOutcome.failed(t.javaClass.simpleName)
        }
    }

    /**
     * A group state change invalidates a child's single-line layout. The core emits one
     * `reselectLayout` per attached child; running the content view's own
     * `selectLayout(false, true)` once lets SystemUI recompute the card from the new state.
     * The native setter already re-selects internally, so this is not repeated for a
     * `setSystemExpanded` write.
     */
    private fun reselectChildLayout(row: Any, key: String): WriteOutcome {
        val select = caps.selectLayout ?: run {
            logOnce("group.childLayout.select") {
                "group child layout skipped key=$key reason=selectLayout missing"
            }
            return WriteOutcome.skipped("selectLayout-missing")
        }
        val field = caps.fPrivateLayout ?: run {
            logOnce("group.childLayout.field") {
                "group child layout skipped key=$key reason=mPrivateLayout missing"
            }
            return WriteOutcome.skipped("layout-field-missing")
        }
        if (!callBool(caps.isChildInGroup, row)) {
            // The row reports false during the group re-parent window — the exact frame this
            // repair targets. The core only writes reselects for children of childrenOf(), so
            // proceed instead of skipping the layout heal.
            NotifLog.d { "group child layout key=$key isChildInGroup=false; reselecting anyway" }
        }
        val content = fieldValue(field, row, "mPrivateLayout") ?: run {
            logOnce("group.childLayout.content:$key") {
                "group child layout skipped key=$key reason=no-content"
            }
            return WriteOutcome.skipped("no-content")
        }
        return try {
            select.invoke(content, false, true)
            NotifLog.d { "group child layout key=$key selectLayout" }
            WriteOutcome.applied()
        } catch (t: Throwable) {
            NotifLog.e("group child layout reselect failed key=$key: $t")
            WriteOutcome.failed(t.javaClass.simpleName)
        }
    }

    private fun setUserExpanded(
        row: Any?,
        value: Boolean,
        allowChildren: Boolean,
        key: String,
    ): WriteOutcome {
        if (row == null) {
            NotifLog.d { "shade userExpansion skipped key=$key reason=no-row" }
            return WriteOutcome.skipped("no-row")
        }
        val two = caps.setUserExpanded2
        val one = caps.setUserExpanded1
        return try {
            when {
                two != null -> two.invoke(row, value, allowChildren)
                one != null -> one.invoke(row, value)
                else -> {
                    NotifLog.d { "shade userExpansion skipped key=$key reason=setter missing" }
                    return WriteOutcome.skipped("setter-missing")
                }
            }
            NotifLog.d { "shade userExpansion=$value key=$key" }
            WriteOutcome.applied()
        } catch (t: Throwable) {
            NotifLog.e("shade setUserExpanded failed key=$key: $t")
            WriteOutcome.failed(t.javaClass.simpleName)
        }
    }

    private fun setGroupExpanded(row: Any?, expanded: Boolean, key: String): WriteOutcome {
        if (row == null) {
            NotifLog.d { "group write skipped key=$key reason=no-row" }
            return WriteOutcome.skipped("no-row")
        }
        val entry = entryOf(row)
        val manager = caps.fGroupExpansionManager?.let { fieldValue(it, row, "mGroupExpansionManager") }
        val method = caps.setGroupExpanded
        if (entry == null || manager == null || method == null) {
            NotifLog.d {
                "group setter fallback key=$key reason=entry=${entry != null} " +
                    "manager=${manager != null} method=${method != null} allowChildren=true"
            }
            return fallbackGroupExpanded(row, expanded, key)
        }
        val wasExpanded = callBool(caps.isGroupExpanded, row)
        try {
            method.invoke(manager, entry, expanded)
            NotifLog.d { "group setter key=$key expanded=$expanded" }
        } catch (t: Throwable) {
            NotifLog.e("group setter failed key=$key: $t")
            return fallbackGroupExpanded(row, expanded, key)
        }
        // The manager can refuse a collapse (its live one-child guard) without throwing, so the
        // requested value is not proof the group moved. Read the actual state back.
        val nowExpanded = callBool(caps.isGroupExpanded, row)
        if (nowExpanded == wasExpanded) {
            NotifLog.d { "group setter no-state-change key=$key requested=$expanded" }
            return WriteOutcome.skipped("no-state-change")
        }
        // Mirrors the native user-open path: the summary setter calls
        // onExpansionChanged(true, wasGroupExpanded) after the manager write. The fallback
        // setUserExpanded path above already runs that native call itself, so it is skipped there.
        val native = caps.onExpansionChanged
        if (native == null) {
            logOnce("group.onExpansionChanged.missing") {
                "group onExpansionChanged missing key=$key was=$wasExpanded now=$nowExpanded"
            }
            return WriteOutcome.applied("no-onExpansionChanged")
        }
        return try {
            native.invoke(row, true, wasExpanded)
            NotifLog.d { "group onExpansionChanged key=$key was=$wasExpanded now=$nowExpanded" }
            WriteOutcome.applied()
        } catch (t: Throwable) {
            NotifLog.e("group onExpansionChanged failed key=$key: $t")
            WriteOutcome.applied("onExpansionChanged-failed")
        }
    }

    private fun fallbackGroupExpanded(row: Any, expanded: Boolean, key: String): WriteOutcome {
        val outcome = setUserExpanded(row, expanded, true, key)
        return if (outcome.status == WriteStatus.APPLIED) WriteOutcome.applied("user-fallback")
        else outcome
    }

    // ── auxiliary hooks ──────────────────────────────────────────────────────

    fun installAuxHooks(lpparam: XC_LoadPackage.LoadPackageParam, engine: ExpandEngine) {
        installPresenterSuppression()
        installEntryHooks(engine)
        installGroupIntent(engine)
        installGroupSessionReset(engine)
        installShadeOpenSession(engine)
        installCancel(engine)
        if (!caps.arrowCapable) installHudLayoutFallback(engine)
    }

    /**
     * Drops `StatusBarNotificationPresenter.onExpandClicked` only inside [HudWriteScope].
     * Without this the auto-expand arrow makes the HUD sticky by cancelling its auto-removal.
     */
    private fun installPresenterSuppression() {
        val method = caps.onExpandClicked ?: run {
            presenterSuppression = false
            NotifLog.i("hud write suppression off: presenter.onExpandClicked missing")
            return
        }
        val hook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                SafeHooks.run(
                    "SystemUiAdapter.onExpandClicked", "before", enabled = { EngineGate.ready },
                ) {
                    if (!HudWriteScope.isSuppressed()) return@run
                    param.result = null
                    val entry = param.args.getOrNull(0)
                    val key = entry?.let { callString(caps.entryGetKey, it) } ?: "unknown"
                    NotifLog.d { "hud write suppressed presenter.onExpandClicked key=$key" }
                }
            }
        }
        presenterSuppression =
            SafeHooks.hookMethod("SystemUiAdapter.onExpandClicked", method, hook) != null
        if (presenterSuppression) {
            NotifLog.i("hud write suppression on: presenter.onExpandClicked")
        } else {
            NotifLog.i("hud write suppression off: presenter.onExpandClicked hook failed")
        }
    }

    private fun installEntryHooks(engine: ExpandEngine) {
        val cls = caps.headsUpManagerClass ?: run {
            NotifLog.i("notif entry hooks: HeadsUpManagerImpl missing — HUD entry gate off")
            return
        }
        val hook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                SafeHooks.run(
                    "SystemUiAdapter.showNotification", "before", enabled = { EngineGate.ready },
                ) {
                    if (param.args.size < 2 || param.args[1] !is Boolean) return
                    val entry = param.args[0] ?: return
                    offer(param, engine, entry, create = false)
                }
            }
        }
        val bound = SafeHooks.hookAllMethods("SystemUiAdapter.showNotification", cls, "showNotification", hook)
        val fallback = if (bound == 0) installOnEntryAdded(engine) else 0
        NotifLog.i("notif entry hooks showNotification=$bound onEntryAdded=$fallback")
    }

    private fun installOnEntryAdded(engine: ExpandEngine): Int {
        val method = caps.onEntryAdded ?: run {
            NotifLog.i("notif entry fallback: onEntryAdded missing")
            return 0
        }
        val hook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                SafeHooks.run(
                    "SystemUiAdapter.onEntryAdded", "before", enabled = { EngineGate.ready },
                ) {
                    val headsUpEntry = param.args.getOrNull(0) ?: return
                    val entry = try {
                        XposedHelpers.getObjectField(headsUpEntry, "mEntry")
                    } catch (t: Throwable) {
                        NotifLog.d { "hud onEntryAdded: mEntry unavailable: ${t.javaClass.simpleName}" }
                        null
                    } ?: return
                    offer(param, engine, entry, create = true)
                }
            }
        }
        if (SafeHooks.hookMethod("SystemUiAdapter.onEntryAdded", method, hook) == null) return 0
        NotifLog.i("notif entry fallback installed ${method.declaringClass.simpleName}.${method.name}")
        return 1
    }

    /**
     * One HUD offer. ALLOW leaves the offered entry; VETO drops it; REPLACE swaps in the key the
     * core picked. A missing replacement keeps the original rather than hiding the banner.
     */
    private fun offer(
        param: XC_MethodHook.MethodHookParam,
        engine: ExpandEngine,
        entry: Any,
        create: Boolean,
    ) {
        val key = registerEntry(entry) ?: callString(caps.entryGetKey, entry) ?: return
        val result = engine.handle(io.github.kvmy666.autoexpand.hook.notif.core.CoreEvent.HudOffer(key))
        when (result.decision) {
            io.github.kvmy666.autoexpand.hook.notif.core.CoreDecision.VETO -> {
                param.result = null
                NotifLog.d { "hud entry veto key=$key reason=${result.reason}" }
            }
            io.github.kvmy666.autoexpand.hook.notif.core.CoreDecision.REPLACE -> {
                val freshKey = result.writes.firstOrNull {
                    it.surface == CoreSurface.HUD && it.property == "replaceEntry"
                }?.value as? String
                val freshEntry = freshKey?.let { entryFor(it) }
                if (freshEntry == null) {
                    NotifLog.i("hud entry replace unavailable key=$key fresh=$freshKey — leaving original")
                    return
                }
                if (create) {
                    val replacement = callAny(caps.createHeadsUpEntry, param.thisObject, freshEntry)
                    if (replacement == null) {
                        NotifLog.i("hud entry replace refused key=$key fresh=$freshKey")
                        return
                    }
                    param.args[0] = replacement
                } else {
                    param.args[0] = freshEntry
                }
                NotifLog.d { "hud entry replace key=$key fresh=$freshKey" }
            }
            else -> NotifLog.d { "hud entry ${result.decision} key=$key reason=${result.reason}" }
        }
    }

    private fun installGroupIntent(engine: ExpandEngine) {
        val listener = caps.fExpandClickListener?.type
        val arrowBound = if (listener == null) {
            NotifLog.i("group memory: mExpandClickListener type missing")
            0
        } else {
            SafeHooks.hookAllMethods(
                "SystemUiAdapter.onClick", listener, "onClick",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        SafeHooks.run(
                            "SystemUiAdapter.onClick", "before", enabled = { EngineGate.ready },
                        ) {
                            ArrowIntent.enter()
                        }
                    }

                    override fun afterHookedMethod(param: MethodHookParam) {
                        SafeHooks.run(
                            "SystemUiAdapter.onClick", "after", enabled = { EngineGate.ready },
                        ) {
                            ArrowIntent.exit()
                        }
                    }
                }
            )
        }
        if (arrowBound == 0) {
            NotifLog.i("group memory off: arrow onClick not declared on ${listener?.simpleName ?: "missing"}")
        }

        val method = caps.setGroupExpanded ?: run {
            NotifLog.i("group memory off: setGroupExpanded missing")
            return
        }
        val hook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                SafeHooks.run(
                    "SystemUiAdapter.setGroupExpanded", "before", enabled = { EngineGate.ready },
                ) {
                    if (!ArrowIntent.active()) return
                    val entry = param.args.getOrNull(0) ?: return
                    val expanded = param.args.getOrNull(1) == true
                    val key = callString(caps.entryGetKey, entry) ?: return
                    val result = engine.handle(
                        io.github.kvmy666.autoexpand.hook.notif.core.CoreEvent.UserGroupToggle(key, expanded)
                    )
                    execute(result.writes)
                    NotifLog.d { "group user intent key=$key expanded=$expanded" }
                }
            }
        }
        if (SafeHooks.hookMethod("SystemUiAdapter.setGroupExpanded", method, hook) != null) {
            NotifLog.i("notif group hook installed arrow=$arrowBound setGroupExpanded=1")
        }
    }

    /**
     * `GroupExpansionManagerImpl.collapseGroups()` runs when the shade closes and already closes
     * every expanded group. The hook only tells the core the surface session ended, so the next
     * summary trigger may reopen once; it never writes and never collapses anything itself.
     */
    private fun installGroupSessionReset(engine: ExpandEngine) {
        val method = caps.collapseGroups ?: run {
            NotifLog.i("group session hook: collapseGroups missing")
            return
        }
        val hook = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                SafeHooks.run(
                    "SystemUiAdapter.collapseGroups", "after", enabled = { EngineGate.ready },
                ) {
                    val result = engine.handle(
                        io.github.kvmy666.autoexpand.hook.notif.core.CoreEvent.SessionEnd("collapseGroups")
                    )
                    NotifLog.d {
                        "group session end decision=${result.decision} reason=${result.reason}"
                    }
                }
            }
        }
        val bound = SafeHooks.hookMethod("SystemUiAdapter.collapseGroups", method, hook) != null
        NotifLog.i("group session reset hook bound=$bound")
    }

    /**
     * `NotificationStackScrollLayout.setIsExpanded(true)` runs when the shade stack opens, before
     * the frame is drawn. It tells the core a surface session began so eligible summaries can be
     * opened even when no row callback fires; the core's own write set is executed unchanged.
     */
    private fun installShadeOpenSession(engine: ExpandEngine) {
        val m = caps.shadeSetExpanded ?: run {
            NotifLog.i("shade open session hook: setIsExpanded missing")
            return
        }
        val hook = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                SafeHooks.run(
                    "SystemUiAdapter.setIsExpanded", "after", enabled = { EngineGate.ready },
                ) {
                    if (param.args.getOrNull(0) != true) return@run
                    val r = engine.handle(
                        io.github.kvmy666.autoexpand.hook.notif.core.CoreEvent.SessionStart("shade-open")
                    )
                    execute(r.writes)
                    if (r.writes.isNotEmpty()) {
                        NotifLog.i(
                            "shade open session decision=${r.decision} reason=${r.reason} " +
                                "groups=${r.writes.count { it.surface == CoreSurface.GROUP }} " +
                                "writes=${r.writes.size}"
                        )
                    }
                }
            }
        }
        val bound = SafeHooks.hookMethod("SystemUiAdapter.setIsExpanded", m, hook) != null
        NotifLog.i("shade open session hook bound=$bound")
    }

    private fun installCancel(engine: ExpandEngine) {
        val method = caps.removeNotification ?: run {
            NotifLog.i("notif cancel hook: removeNotification(String,boolean,String) missing")
            return
        }
        val hook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                SafeHooks.run(
                    "SystemUiAdapter.removeNotification", "before", enabled = { EngineGate.ready },
                ) {
                    val key = param.args.getOrNull(0) as? String ?: return
                    val result = engine.handle(
                        io.github.kvmy666.autoexpand.hook.notif.core.CoreEvent.Cancel(key)
                    )
                    execute(result.writes)
                    NotifLog.d { "cancel observed key=$key reason=${result.reason}" }
                }
            }
        }
        if (SafeHooks.hookMethod("SystemUiAdapter.removeNotification", method, hook) != null) {
            NotifLog.i("notif cancel hook installed")
        }
    }

    private fun installHudLayoutFallback(engine: ExpandEngine) {
        val content = caps.contentViewClass
        if (content != null) {
            val visible = object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    SafeHooks.run(
                        "SystemUiAdapter.calculateVisibleType", "after",
                        enabled = { EngineGate.ready },
                    ) {
                        if ((param.result as? Int) != 2) return
                        val view = param.thisObject ?: return
                        val row = caps.fContainingNotification?.let { fieldValue(it, view, "mContainingNotification") }
                            ?: return
                        if (!boolField(caps.fIsHeadsUp, row, "mIsHeadsUp")) return
                        val key = keyOf(row) ?: return
                        if (key != fallbackKey) return
                        param.result = 1
                        NotifLog.d { "hud visible-type key=$key 2->1 reason=fallback" }
                    }
                }
            }
            val bound = SafeHooks.hookAllMethods(
                "SystemUiAdapter.calculateVisibleType", content, "calculateVisibleType", visible,
            )
            NotifLog.i("notif hud fallback visibleType=$bound")
        }

        val rowClass = caps.rowClass
        if (rowClass != null) {
            fun heightHook(name: String) = object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    SafeHooks.run(name, "after", enabled = { EngineGate.ready }) {
                        val row = param.thisObject ?: return
                        if (!boolField(caps.fIsHeadsUp, row, "mIsHeadsUp")) return
                        val key = keyOf(row) ?: return
                        if (key != fallbackKey) return
                        val layout = caps.fPrivateLayout?.let { fieldValue(it, row, "mPrivateLayout") } ?: return
                        val child = caps.fExpandedChild?.let { fieldValue(it, layout, "mExpandedChild") } as? View
                            ?: return
                        val h = child.measuredHeight
                        if (h > 0 && param.result != h) {
                            param.result = h
                            NotifLog.d { "hud fallback height key=$key h=$h" }
                        }
                    }
                }
            }
            val intrinsic = SafeHooks.hookAllMethods(
                "SystemUiAdapter.getIntrinsicHeight", rowClass, "getIntrinsicHeight",
                heightHook("SystemUiAdapter.getIntrinsicHeight"),
            )
            val pinned = SafeHooks.hookAllMethods(
                "SystemUiAdapter.getPinnedHeadsUpHeight", rowClass, "getPinnedHeadsUpHeight",
                heightHook("SystemUiAdapter.getPinnedHeadsUpHeight"),
            )
            NotifLog.i("notif hud fallback intrinsic=$intrinsic pinnedHeight=$pinned")
        }
    }

    // ── safe reflection ──────────────────────────────────────────────────────

    private fun entryOf(row: Any): Any? = callAny(caps.entryGet, row)

    private fun sbnOf(entry: Any): Any? = callAny(caps.entryGetSbn, entry)

    private fun fieldValue(field: Field, target: Any, label: String): Any? = try {
        field.get(target)
    } catch (t: Throwable) {
        logOnce("field:$label") { "read $label failed: ${t.javaClass.simpleName}" }
        null
    }

    private fun boolField(field: Field?, target: Any, label: String): Boolean {
        field ?: return false
        return try {
            field.getBoolean(target)
        } catch (t: Throwable) {
            logOnce("bool:$label") { "read $label failed: ${t.javaClass.simpleName}" }
            false
        }
    }

    private fun intField(field: Field?, target: Any, label: String): Int {
        field ?: return 0
        return try {
            field.getInt(target)
        } catch (t: Throwable) {
            logOnce("int:$label") { "read $label failed: ${t.javaClass.simpleName}" }
            0
        }
    }

    private fun longField(field: Field?, target: Any, label: String): Long {
        field ?: return 0L
        return try {
            field.getLong(target)
        } catch (t: Throwable) {
            logOnce("long:$label") { "read $label failed: ${t.javaClass.simpleName}" }
            0L
        }
    }

    private fun callAny(method: Method?, target: Any?, vararg args: Any?): Any? {
        method ?: return null
        target ?: return null
        return try {
            method.invoke(target, *args)
        } catch (t: Throwable) {
            logOnce("call:${method.declaringClass.simpleName}.${method.name}") {
                "call ${method.name} failed: ${t.javaClass.simpleName}"
            }
            null
        }
    }

    private fun callString(method: Method?, target: Any?): String? =
        callAny(method, target) as? String

    private fun callBool(method: Method?, target: Any?, vararg args: Any?): Boolean =
        (callAny(method, target, *args) as? Boolean) ?: false

    private fun callLong(method: Method?, target: Any?): Long =
        (callAny(method, target) as? Long) ?: 0L

    private fun logOnce(id: String, message: () -> String) {
        if (logged.add(id)) NotifLog.d(message)
    }
}
