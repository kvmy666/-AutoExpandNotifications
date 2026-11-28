package io.github.kvmy666.autoexpand.hook.notif.systemui

import io.github.kvmy666.autoexpand.hook.notif.HookTargetResolver
import io.github.kvmy666.autoexpand.hook.notif.HookTargets
import io.github.kvmy666.autoexpand.hook.notif.NotifLog
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * One capability the adapter measured on this process's SystemUI classes.
 *
 * A missing *required* piece stops the engine from installing; a missing optional piece only
 * disables the feature that needs it. [triedNames] is kept so a `caps` line tells a user exactly
 * which class/method/field the ROM does not declare.
 */
data class Piece(
    val name: String,
    val required: Boolean,
    val present: Boolean,
    val triedNames: List<String>,
)

/** How far the lazy `GroupEntry.ROOT_ENTRY` read has progressed. */
enum class RootEntryState { MISSING, DEFERRED, PRESENT, UNAVAILABLE }

/**
 * Presence-only handle for `GroupEntry.ROOT_ENTRY`.
 *
 * Constructing this never reads the field. On OxygenOS the `GroupEntry` class initializer calls
 * into SystemUI's dependency graph, which does not exist yet when the module installs; reading
 * the field then poisons the class and later fails with `NoClassDefFoundError`. The first
 * [resolve] — after `Application.onCreate` — performs the single read and caches the outcome.
 */
class DeferredRootEntry private constructor(
    private val field: Field?,
    initial: RootEntryState,
) {
    @Volatile
    var state: RootEntryState = initial
        private set

    private var value: Any? = null

    /** Idempotent read. Returns null when the field is absent or the read threw; never throws. */
    fun resolve(): Any? {
        if (state == RootEntryState.PRESENT) return value
        if (state != RootEntryState.DEFERRED) return null
        return synchronized(this) {
            when (state) {
                RootEntryState.DEFERRED -> read()
                RootEntryState.PRESENT -> value
                else -> null
            }
        }
    }

    private fun read(): Any? {
        val f = field
        if (f == null) {
            state = RootEntryState.MISSING
            return null
        }
        return try {
            val read = f.apply { isAccessible = true }.get(null)
            value = read
            state = RootEntryState.PRESENT
            NotifLog.i("caps rootEntry resolved")
            read
        } catch (t: Throwable) {
            state = RootEntryState.UNAVAILABLE
            NotifLog.i("caps rootEntry unavailable: ${t.javaClass.name}")
            null
        }
    }

    companion object {
        /** Presence-only inspection: no `Field.get`, no static access, no class initialization. */
        fun inspect(cls: Class<*>?): DeferredRootEntry {
            if (cls == null) return DeferredRootEntry(null, RootEntryState.MISSING)
            val fields = try {
                cls.declaredFields
            } catch (t: Throwable) {
                NotifLog.d { "caps rootEntry field inspect failed: ${t.javaClass.simpleName}" }
                return DeferredRootEntry(null, RootEntryState.MISSING)
            }
            // `ROOT_ENTRY` by name when R8 kept it, otherwise the unique static field of the
            // declaring type. Both are presence checks; nothing is read here.
            val byName = fields.firstOrNull {
                Modifier.isStatic(it.modifiers) && it.name == "ROOT_ENTRY"
            }
            val byType = fields.firstOrNull {
                Modifier.isStatic(it.modifiers) && cls.isAssignableFrom(it.type)
            }
            val f = byName ?: byType ?: return DeferredRootEntry(null, RootEntryState.MISSING)
            return DeferredRootEntry(f, RootEntryState.DEFERRED)
        }
    }
}

/**
 * Resolved once per SystemUI process from class/method/field presence.
 *
 * Nothing here reads a brand string, a model name or an OEM prop: a handle exists or it does not.
 * The only brand-shaped value is [family], a diagnostic label derived from which handles
 * resolved, never a gate.
 */
class Capabilities private constructor(
    val rowClass: Class<*>?,
    val notificationEntryClass: Class<*>?,
    val entryAdapterClass: Class<*>?,
    val contentViewClass: Class<*>?,
    val groupExpansionManagerClass: Class<*>?,
    val headsUpManagerClass: Class<*>?,
    val groupEntryClass: Class<*>?,
    val childrenContainerClasses: List<Class<*>>,
    val messagingTextClass: Class<*>?,
    val oplusTouchHelperClass: Class<*>?,
    val activityStarterClass: Class<*>?,
    val presenterClass: Class<*>?,

    val isExpandedArg: Method?,
    val isExpandedNoArg: Method?,
    val setSystemExpanded: Method?,
    val setUserExpanded2: Method?,
    val setUserExpanded1: Method?,
    val setHeadsUp: Method?,
    val setPinnedStatus: Method?,
    val isPinned: Method?,
    val isChildInGroup: Method?,
    val isSummaryWithChildren: Method?,
    val isGroupExpanded: Method?,
    val pinnedStatusIsPinned: Method?,
    val getIntrinsicHeight: Method?,
    val getPinnedHeadsUpHeight: Method?,
    val resetUserExpansion: Method?,
    val onExpansionChanged: Method?,
    val notifyHeightChanged: Method?,
    val notifyHeightChangedReason: Method?,
    val expansionListenerOnChanged: Method?,
    val entryGet: Method?,
    val onNotificationUpdated: Method?,
    val contentOnNotificationUpdated: Method?,
    val binderInflateViews: Method?,
    val entryRowExists: Method?,

    // ── one entry-identity primitive: method shapes, raw fields, then EntryAdapter ──
    val entryGetAdapter: Method?,
    val fEntryAdapter: Field?,
    val fRowEntry: Field?,
    val entryKeyField: Field?,
    val entrySbnField: Field?,
    val entryRowField: Field?,
    val adapterGetEntry: Method?,
    val adapterGetKey: Method?,
    val adapterGetSbn: Method?,
    val adapterGetRow: Method?,
    val adapterGetParent: Method?,
    val fAttachState: Field?,
    val fAttachParent: Field?,
    val entrySetHeadsUp: Method?,

    val fIsHeadsUp: Field?,
    val fOnKeyguard: Field?,
    val fUserExpanded: Field?,
    val fHasUserChangedExpansion: Field?,
    val fExpandedWhenPinned: Field?,
    val fExpansionChangedListener: Field?,
    val fExpandClickListener: Field?,
    val arrowOnClick: Method?,
    val fChildrenContainer: Field?,
    val fNotificationParent: Field?,
    val fGroupParentWhenDismissed: Field?,
    val fAttachedChildren: Field?,
    val capsAttachedChildren: Method?,
    val fGroupExpansionManager: Field?,
    val fPrivateLayout: Field?,
    val fExpandedChild: Field?,
    val fContainingNotification: Field?,

    val calculateVisibleType: Method?,
    val selectLayout: Method?,

    val shadeSetExpanded: Method?,

    val setGroupExpanded: Method?,
    val setGroupExpandedAdapter: Method?,
    val collapseGroups: Method?,
    val getParent: Method?,
    val getGroupSummary: Method?,
    val fGroupSummary: Field?,
    val rootEntry: DeferredRootEntry,

    val showNotification: Method?,
    val showNotification1: Method?,
    val onEntryAdded: Method?,
    val createHeadsUpEntry: Method?,
    val removeNotification: Method?,
    val removeNotificationAlt: Method?,
    val onExpandClicked: Method?,
    val onExpandClicked3: Method?,

    val addNotification: Method?,
    val addChildNotification: Method?,
    val setMaxDisplayedLines: Method?,

    val entryGetKey: Method?,
    val entryGetSbn: Method?,
    val entryGetRow: Method?,
    val sbnKey: Method?,
    val sbnPackage: Method?,
    val sbnGroupKey: Method?,
    val sbnNotification: Method?,
    val sbnPostTime: Method?,

    val pieces: List<Piece>,
    val family: String,
    val familyVia: String,
) {

    val arrowCapable: Boolean get() = fExpandClickListener != null && arrowOnClick != null

    val expansionReadCapable: Boolean get() = isExpandedArg != null || isExpandedNoArg != null

    val expansionWriteCapable: Boolean
        get() = setSystemExpanded != null || setUserExpanded2 != null || setUserExpanded1 != null

    /** Group parents/children need the row's group flags and a group setter. */
    val groupCapable: Boolean
        get() = isSummaryWithChildren != null && isGroupExpanded != null &&
            (setGroupExpanded != null || setGroupExpandedAdapter != null || setUserExpanded2 != null)

    /**
     * A key/SBN can be read through at least one shape: the entry methods (Oplus/A15), the raw
     * `PipelineEntry.key` / `NotificationEntry.mSbn` fields, or the A16/17 `EntryAdapter`.
     */
    val entryKeyAvailable: Boolean
        get() = entryGetKey != null || entryKeyField != null || adapterGetKey != null
    val entrySbnAvailable: Boolean
        get() = entryGetSbn != null || entrySbnField != null || adapterGetSbn != null

    /**
     * True on the A16/17 identity migration: a legacy entry method is missing, so the adapter
     * reads the newer shape. OxygenOS 16 resolves both legacy methods and keeps its old path.
     */
    val identityV2: Boolean
        get() = entryGetKey == null || entryGetSbn == null

    fun missingRequired(): List<Piece> = pieces.filter { it.required && !it.present }

    fun capsLine(): String {
        val sb = StringBuilder("caps ")
        for (p in pieces) {
            sb.append(p.name).append('=').append(if (p.present) 1 else 0).append(' ')
        }
        sb.append("rootEntry=").append(rootEntry.state.name).append(' ')
        sb.append("family=").append(family)
        for (p in pieces) {
            if (p.present) continue
            sb.append(' ').append(p.name).append("(tried:")
                .append(p.triedNames.joinToString("|")).append(')')
        }
        return sb.toString()
    }

    /**
     * The frozen dump view: every piece with its status, the concrete member that resolved, the
     * names that were tried, and any alternate path that supplied it. No brand gate: this is the
     * measured truth of the process.
     */
    fun diagCapabilities(): List<io.github.kvmy666.autoexpand.hook.notif.diag.CapsRow> =
        pieces.map { p ->
            val resolved = resolvedFor(p.name)
            io.github.kvmy666.autoexpand.hook.notif.diag.CapsRow(
                name = p.name,
                required = p.required,
                present = p.present,
                resolved = resolved.first,
                tried = p.triedNames,
                fallback = resolved.second,
            )
        }

    private fun resolvedFor(name: String): Pair<String?, String?> = when (name) {
        "row" -> rowClass?.name to null
        "expansionRead" -> (member(isExpandedArg) ?: member(isExpandedNoArg)) to
            (if (isExpandedArg == null && isExpandedNoArg != null) "isExpanded\$1" else null)
        "expansionWrite" -> (member(setSystemExpanded) ?: member(setUserExpanded2)
            ?: member(setUserExpanded1)) to
            (if (setSystemExpanded == null) "setUserExpanded" else null)
        "arrowField" -> fExpandClickListener?.name to null
        "arrowOnClick" -> member(arrowOnClick) to null
        "setHeadsUp" -> (member(setHeadsUp) ?: member(entrySetHeadsUp)) to
            (if (setHeadsUp == null) "NotificationEntry.setHeadsUp" else null)
        "setPinnedStatus" -> member(setPinnedStatus) to null
        "pinnedStatus" -> member(pinnedStatusIsPinned) to null
        "expandedWhenPinnedField" -> fExpandedWhenPinned?.name to null
        "getIntrinsicHeight" -> member(getIntrinsicHeight) to null
        "getPinnedHeadsUpHeight" -> member(getPinnedHeadsUpHeight) to
            (getPinnedHeadsUpHeight?.takeIf { it.parameterTypes.isNotEmpty() }?.let { "shape-match" })
        "contentView" -> contentViewClass?.name to null
        "calculateVisibleType" -> member(calculateVisibleType) to null
        "selectLayout" -> member(selectLayout) to null
        "isPinned" -> member(isPinned) to null
        "isChildInGroup" -> member(isChildInGroup) to null
        "isSummaryWithChildren" -> member(isSummaryWithChildren) to null
        "isGroupExpanded" -> member(isGroupExpanded) to
            isGroupExpanded?.name?.takeIf { it.contains("\$1") }?.let { "isGroupExpanded\$1" }
        "onExpansionChanged" -> member(onExpansionChanged) to null
        "groupExpansionManager" -> fGroupExpansionManager?.name to null
        "setGroupExpanded" -> (member(setGroupExpanded) ?: member(setGroupExpandedAdapter)) to
            (if (setGroupExpanded == null) "EntryAdapter signature" else null)
        "presenterOnExpandClicked" -> (member(onExpandClicked) ?: member(onExpandClicked3)) to
            (if (onExpandClicked == null) "row,EntryAdapter,boolean" else null)
        "showNotification" -> (member(showNotification) ?: member(showNotification1)) to
            (if (showNotification == null) "NotificationEntry" else null)
        "onEntryAdded" -> member(onEntryAdded) to null
        "createHeadsUpEntry" -> member(createHeadsUpEntry) to null
        "removeNotification" -> (member(removeNotification) ?: member(removeNotificationAlt)) to
            (if (removeNotification == null) "String,String,boolean" else null)
        "childrenContainer" -> childrenContainerClasses.joinToString(",") { it.name } to null
        "addNotification" -> member(addNotification) to
            addNotification?.declaringClass?.name
                ?.takeIf { it.startsWith("com.oplus.") }?.let { "oplus-override" }
        "addChildNotification" -> member(addChildNotification) to null
        "messagingText" -> messagingTextClass?.name to null
        "setMaxDisplayedLines" -> member(setMaxDisplayedLines) to null
        "oplusTouchHelper" -> oplusTouchHelperClass?.name to null
        "activityStarter" -> activityStarterClass?.name to null
        "groupEntrySummary" -> (member(getGroupSummary) ?: fGroupSummary?.name) to
            (if (getGroupSummary == null && fGroupSummary != null) "GroupEntry.mSummary" else null)
        "entryGetParent" -> member(getParent) to null
        "entryKey" -> (member(entryGetKey) ?: entryKeyField?.name ?: member(adapterGetKey)) to
            (if (entryGetKey == null) {
                if (entryKeyField != null) "PipelineEntry.key" else "EntryAdapter.getKey"
            } else null)
        "entrySbn" -> (member(entryGetSbn) ?: entrySbnField?.name ?: member(adapterGetSbn)) to
            (if (entryGetSbn == null) {
                if (entrySbnField != null) "NotificationEntry.mSbn" else "EntryAdapter.getSbn"
            } else null)
        "notifyHeightChanged" -> (member(notifyHeightChanged) ?: member(notifyHeightChangedReason)) to
            (if (notifyHeightChanged == null) "String,boolean" else null)
        "sbnKey" -> member(sbnKey) to null
        "sbnPackage" -> member(sbnPackage) to null
        "sbnGroupKey" -> member(sbnGroupKey) to null
        "sbnNotification" -> member(sbnNotification) to null
        "sbnPostTime" -> member(sbnPostTime) to null
        else -> null to null
    }

    private fun member(method: Method?): String? =
        method?.let { "${it.declaringClass.simpleName}.${it.name}" }

    companion object {
        @Volatile private var cached: Capabilities? = null

        /** Resolve once per process; a fully resolved answer is reused. */
        fun resolve(classLoader: ClassLoader): Capabilities {
            cached?.let { return it }
            return synchronized(this) {
                cached ?: build(classLoader).also { built ->
                    if (built.missingRequired().isEmpty()) cached = built
                    log(built)
                }
            }
        }

        fun peek(): Capabilities? = cached

        /** Install-time resolution for JVM tests, without touching the process cache. */
        internal fun buildForTest(cl: ClassLoader): Capabilities = build(cl)

        private fun build(cl: ClassLoader): Capabilities {
            val row = HookTargets.row(cl)
            val entry = load(cl, "com.android.systemui.statusbar.notification.collection.NotificationEntry")
            val entryAdapter = load(
                cl, "com.android.systemui.statusbar.notification.collection.EntryAdapter"
            )
            val content = HookTargets.contentView(cl)
            val groupManager = HookTargets.groupExpansionManager(cl)
            val headsUp = HookTargets.headsUpManager(cl)
            val groupEntry = load(cl, "com.android.systemui.statusbar.notification.collection.GroupEntry")
            val containers = HookTargets.childrenContainers(cl)
            val messaging = HookTargets.messagingText(cl)
            val oplusTouch = HookTargets.oplusTouchHelper(cl)
            val activity = HookTargets.activityStarter(cl)
            val presenter = HookTargets.presenter(cl)

            val isExpandedArg = method(
                row, listOf("isExpanded"), listOf(java.lang.Boolean.TYPE),
                java.lang.Boolean.TYPE, listOf("isexpanded"),
            )
            val isExpandedNoArg = method(
                row, listOf("isExpanded\$1"), emptyList(),
                java.lang.Boolean.TYPE, listOf("isexpanded"),
            )
            val setSystemExpanded = method(
                row, listOf("setSystemExpanded"), listOf(java.lang.Boolean.TYPE),
                java.lang.Void.TYPE, listOf("setsystemexpanded"),
            )
            val setUserExpanded2 = method(
                row, listOf("setUserExpanded"),
                listOf(java.lang.Boolean.TYPE, java.lang.Boolean.TYPE),
                java.lang.Void.TYPE, listOf("setuserexpanded"),
            )
            val setUserExpanded1 = method(
                row, listOf("setUserExpanded"), listOf(java.lang.Boolean.TYPE),
                java.lang.Void.TYPE, listOf("setuserexpanded"),
            )
            // Exact only: the A16/17 AOSP row has no setHeadsUp; a shape hint here resolved
            // `setHeadsUpAnimatingAway` and hid the real absence (MATRIX1 §2, bound=0).
            val setHeadsUp = method(
                row, listOf("setHeadsUp"), listOf(java.lang.Boolean.TYPE),
                java.lang.Void.TYPE, emptyList(),
            )
            val entrySetHeadsUp = method(
                entry, listOf("setHeadsUp"), listOf(java.lang.Boolean.TYPE),
                java.lang.Void.TYPE, emptyList(),
            )
            val setPinnedStatus = anyMethod(row, "setPinnedStatus", 1)
            val isPinned = method(
                row, listOf("isPinned"), emptyList(),
                java.lang.Boolean.TYPE, listOf("ispinned"),
            )
            val isChildInGroup = method(
                row, listOf("isChildInGroup"), emptyList(),
                java.lang.Boolean.TYPE, listOf("ischildingroup"),
            )
            val isSummaryWithChildren = method(
                row, listOf("isSummaryWithChildren"), emptyList(),
                java.lang.Boolean.TYPE, listOf("issummarywithchildren"),
            )
            val isGroupExpanded = method(
                row, listOf("isGroupExpanded", "isGroupExpanded\$1"), emptyList(),
                java.lang.Boolean.TYPE, listOf("isgroupexpanded"),
            )
            val getIntrinsicHeight = method(
                row, listOf("getIntrinsicHeight"), emptyList(),
                java.lang.Integer.TYPE, listOf("getintrinsicheight"),
            )
            val getPinnedHeadsUpHeight = method(
                row, listOf("getPinnedHeadsUpHeight"), emptyList(),
                java.lang.Integer.TYPE, listOf("getpinnedheadsupheight"),
            ) ?: anyMethod(row, "getPinnedHeadsUpHeight", 1)
            val resetUserExpansion = anyMethod(row, "resetUserExpansion", 0)
            // Native user-open notification: `onExpansionChanged(true, wasGroupExpanded)`.
            val onExpansionChanged = method(
                row, listOf("onExpansionChanged"),
                listOf(java.lang.Boolean.TYPE, java.lang.Boolean.TYPE),
                java.lang.Void.TYPE, listOf("onexpansionchanged"),
            )
            // OOS16 `notifyHeightChanged(boolean)`; A17 `notifyHeightChanged(String, boolean)`
            // (lhasa ExpandableNotificationRow.java:2163).
            val notifyHeightChanged = method(
                row, listOf("notifyHeightChanged"), listOf(java.lang.Boolean.TYPE),
                java.lang.Void.TYPE, emptyList(),
            )
            val notifyHeightChangedReason = method(
                row, listOf("notifyHeightChanged"),
                listOf(String::class.java, java.lang.Boolean.TYPE),
                java.lang.Void.TYPE, emptyList(),
            )
            // ExpandableNotificationRow.java:168/296-299: the field and its listener call.
            val fExpansionChangedListener = field(row, listOf("mExpansionChangedListener"))
            val expansionListenerOnChanged = fExpansionChangedListener?.type?.let {
                method(it, listOf("onExpansionChanged"), listOf(java.lang.Boolean.TYPE),
                    java.lang.Void.TYPE, listOf("onexpansionchanged"))
            }
            val pinnedStatusIsPinned = load(
                cl, "com.android.systemui.statusbar.notification.headsup.PinnedStatus"
            )?.let { anyMethod(it, "isPinned", 0) }
            val entryGet = method(
                row, listOf("getEntry", "getEntryLegacy"), emptyList(), null, emptyList(),
            )
            // Walks the hierarchy: on A17 the method is final on the base row while the
            // concrete row class is a vendor subclass, so a name-only hookAllMethods binds 0.
            val onNotificationUpdated = method(
                row, listOf("onNotificationUpdated"), emptyList(), java.lang.Void.TYPE, emptyList(),
            )
            // A16/17 removed the row method; NotificationRowContentBinderImpl calls
            // NotificationContentView.onNotificationUpdated(NotificationEntry) instead
            // (google-pixel-a16 NotificationRowContentBinderImpl.java:321).
            val contentOnNotificationUpdated = if (content != null && entry != null) {
                method(
                    content, listOf("onNotificationUpdated"), listOf(entry),
                    java.lang.Void.TYPE, emptyList(),
                )
            } else null
            // A17 removed the row/content update callback; the same-key re-post path is
            // NotificationRowBinderImpl.inflateViews(NotificationEntry, …, …) and
            // NotificationEntry.rowExists() tells an update from first inflation.
            val rowBinder = load(
                cl, "com.android.systemui.statusbar.notification.collection.inflation.NotificationRowBinderImpl"
            )
            val binderInflateViews = if (rowBinder != null && entry != null) {
                HookTargetResolver.findByNameHint(rowBinder, "inflateViews", 3)
                    .firstOrNull {
                        it.parameterTypes.firstOrNull()?.name?.contains("NotificationEntry") == true
                    }
            } else null
            val entryRowExists = method(
                entry, listOf("rowExists"), emptyList(), java.lang.Boolean.TYPE, emptyList(),
            )

            val fExpandClickListener = field(row, listOf("mExpandClickListener"))
            val arrowOnClick = fExpandClickListener?.type?.let {
                method(it, listOf("onClick"), listOf(android.view.View::class.java),
                    java.lang.Void.TYPE, listOf("onclick"))
            }
            val fChildrenContainer = field(row, listOf("mChildrenContainer"))
            val fNotificationParent = field(row, listOf("mNotificationParent"))
            val fGroupParentWhenDismissed = field(row, listOf("mGroupParentWhenDismissed"))
            val fAttachedChildren = fChildrenContainer?.type?.let {
                field(it, listOf("mAttachedChildren"))
            }
            val capsAttachedChildren = fChildrenContainer?.type?.let {
                anyMethod(it, "getAttachedChildren", 0)
            }
            val fGroupExpansionManager = field(row, listOf("mGroupExpansionManager"))
            val fPrivateLayout = field(row, listOf("mPrivateLayout"))
                ?: content?.let { HookTargetResolver.findUniqueFieldOfType(row, it, "private") }
            val fExpandedChild = field(content, listOf("mExpandedChild"))
            val fContainingNotification = field(content, listOf("mContainingNotification"))

            val calculateVisibleType = anyMethod(content, "calculateVisibleType", 0)
            val selectLayout = anyMethod(content, "selectLayout", 2)
            val shadeSetExpanded = method(
                load(
                    cl,
                    "com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayout",
                ),
                listOf("setIsExpanded"), listOf(java.lang.Boolean.TYPE),
                java.lang.Void.TYPE, listOf("setisexpanded"),
            )

            val setGroupExpanded = if (groupManager != null && entry != null) {
                method(groupManager, listOf("setGroupExpanded"), listOf(entry, java.lang.Boolean.TYPE),
                    java.lang.Void.TYPE, emptyList())
            } else null
            // A16/17: GroupExpansionManagerImpl.setGroupExpanded(EntryAdapter, boolean)
            // (lhasa .../collection/render/GroupExpansionManagerImpl.java:125).
            val setGroupExpandedAdapter = if (groupManager != null && entryAdapter != null) {
                method(
                    groupManager, listOf("setGroupExpanded"),
                    listOf(entryAdapter, java.lang.Boolean.TYPE),
                    java.lang.Void.TYPE, emptyList(),
                )
            } else null
            val collapseGroups = method(
                groupManager, listOf("collapseGroups"), emptyList(),
                java.lang.Void.TYPE, listOf("collapsegroups"),
            )
            val getParent = (load(cl, "com.android.systemui.statusbar.notification.collection.PipelineEntry")
                ?: load(cl, "com.android.systemui.statusbar.notification.collection.ListEntry"))
                ?.let { anyMethod(it, "getParent", 0) }
            val getGroupSummary = anyMethod(groupEntry, "getSummary", 0)
            val fGroupSummary = field(groupEntry, listOf("mSummary"))
            val rootEntry = DeferredRootEntry.inspect(groupEntry)

            // Some A15 UIs (One UI 7, HyperOS 2, Meizu) have no HeadsUpManagerImpl at all; the
            // 1-arg HUD entry lives on BaseHeadsUpManager (samsung-oneui7-a15 :838,
            // HyperOS 2 :737, Meizu :130). Resolve the same piece against both hosts.
            val baseHeadsUp = load(cl, "com.android.systemui.statusbar.policy.BaseHeadsUpManager")
            val hudHosts = listOfNotNull(headsUp, baseHeadsUp)
            val showNotification = if (entry != null) hudHosts.firstNotNullOfOrNull { host ->
                method(host, listOf("showNotification"), listOf(entry, java.lang.Boolean.TYPE),
                    java.lang.Void.TYPE, emptyList())
            } else null
            // At most one HUD entry signature is bound: the 2-arg form wins when both exist, so a
            // 2-arg method that delegates to the 1-arg form cannot deliver every offer twice.
            val showNotification1 = if (showNotification == null && entry != null) {
                hudHosts.firstNotNullOfOrNull { host ->
                    method(host, listOf("showNotification"), listOf(entry),
                        java.lang.Void.TYPE, emptyList())
                }
            } else null
            val onEntryAdded = hudHosts.firstNotNullOfOrNull { host ->
                HookTargetResolver.findByNameHint(host, "onEntryAdded", 2)
                    .firstOrNull {
                        it.parameterTypes.firstOrNull()?.name?.contains("HeadsUpEntry") == true
                    }
            }
            val createHeadsUpEntry = hudHosts.firstNotNullOfOrNull {
                anyMethod(it, "createHeadsUpEntry", 1)
            }
            val removeNotification = hudHosts.firstNotNullOfOrNull { host ->
                method(
                    host, listOf("removeNotification"),
                    listOf(String::class.java, java.lang.Boolean.TYPE, String::class.java),
                    java.lang.Boolean.TYPE, emptyList(),
                )
            }
            // A16/17 swapped the last two parameters (lhasa HeadsUpManagerImpl.java:759).
            val removeNotificationAlt = hudHosts.firstNotNullOfOrNull { host ->
                method(
                    host, listOf("removeNotification"),
                    listOf(String::class.java, String::class.java, java.lang.Boolean.TYPE),
                    java.lang.Boolean.TYPE, emptyList(),
                )
            }
            val onExpandClicked = anyMethod(presenter, "onExpandClicked", 2)
            // A16/17: presenter.onExpandClicked(row, EntryAdapter, boolean)
            // (lhasa StatusBarNotificationPresenter.java:68).
            val onExpandClicked3 = if (presenter != null && row != null && entryAdapter != null) {
                method(
                    presenter, listOf("onExpandClicked"),
                    listOf(row, entryAdapter, java.lang.Boolean.TYPE),
                    java.lang.Void.TYPE, emptyList(),
                )
            } else null

            val addNotification = containers.firstNotNullOfOrNull { anyMethod(it, "addNotification", 2) }
            val addChildNotification = anyMethod(row, "addChildNotification", 2)
            val setMaxDisplayedLines = method(
                messaging, listOf("setMaxDisplayedLines"), listOf(java.lang.Integer.TYPE),
                java.lang.Void.TYPE, listOf("setmaxdisplayedlines"),
            )

            val entryGetKey = method(entry, listOf("getKey"), emptyList(), null, emptyList())
            val entryGetSbn = method(entry, listOf("getSbn"), emptyList(), null, emptyList())
            val entryGetRow = method(entry, listOf("getRow"), emptyList(), null, emptyList())
            val entryGetAdapter = if (row != null && entryAdapter != null) {
                method(row, listOf("getEntryAdapter"), emptyList(), entryAdapter, emptyList())
            } else null
            val fEntryAdapter = field(row, listOf("mEntryAdapter"))
            val fRowEntry = field(row, listOf("mEntry"))
            // PipelineEntry.key / NotificationEntry.mSbn / NotificationEntry.row.
            val entryKeyField = field(entry, listOf("key"))
            val entrySbnField = field(entry, listOf("mSbn"))
            val entryRowField = field(entry, listOf("row"))
            val adapterGetEntry = method(entryAdapter, listOf("getEntry"), emptyList(), entry, emptyList())
            val adapterGetKey = method(entryAdapter, listOf("getKey"), emptyList(), String::class.java, emptyList())
            val adapterGetSbn = method(
                entryAdapter, listOf("getSbn"), emptyList(),
                load(cl, "android.service.notification.StatusBarNotification"), emptyList(),
            )
            val adapterGetRow = method(entryAdapter, listOf("getRow"), emptyList(), row, emptyList())
            val adapterGetParent = method(entryAdapter, listOf("getParent"), emptyList(), null, emptyList())
            val pipelineEntry = load(
                cl, "com.android.systemui.statusbar.notification.collection.PipelineEntry"
            )
            val fAttachState = field(pipelineEntry, listOf("attachState"))
            val fAttachParent = fAttachState?.type?.let { field(it, listOf("parent")) }
            val sbn = load(cl, "android.service.notification.StatusBarNotification")
            val sbnKey = method(sbn, listOf("getKey"), emptyList(), null, listOf("getkey"))
            val sbnPackage = method(sbn, listOf("getPackageName"), emptyList(), null, listOf("getpackagename"))
            val sbnGroupKey = method(sbn, listOf("getGroupKey"), emptyList(), null, listOf("getgroupkey"))
            val sbnNotification = method(sbn, listOf("getNotification"), emptyList(), null, listOf("getnotification"))
            val sbnPostTime = method(sbn, listOf("getPostTime"), emptyList(), java.lang.Long.TYPE, listOf("getposttime"))

            val pieces = listOf(
                Piece("row", true, row != null, listOf("ExpandableNotificationRow")),
                Piece("expansionRead", true, isExpandedArg != null || isExpandedNoArg != null,
                    listOf("isExpanded(boolean)", "isExpanded\$1()")),
                Piece("expansionWrite", true,
                    setSystemExpanded != null || setUserExpanded2 != null || setUserExpanded1 != null,
                    listOf("setSystemExpanded", "setUserExpanded(boolean,boolean)", "setUserExpanded(boolean)")),
                Piece("arrowField", false, fExpandClickListener != null, listOf("mExpandClickListener")),
                Piece("arrowOnClick", false, arrowOnClick != null, listOf("onClick(View)")),
                Piece("setHeadsUp", false, setHeadsUp != null || entrySetHeadsUp != null,
                    listOf("ExpandableNotificationRow.setHeadsUp(boolean)", "NotificationEntry.setHeadsUp(boolean)")),
                Piece("setPinnedStatus", false, setPinnedStatus != null, listOf("setPinnedStatus(PinnedStatus)")),
                Piece("pinnedStatus", false, pinnedStatusIsPinned != null, listOf("PinnedStatus.isPinned()")),
                Piece("expandedWhenPinnedField", false, field(row, listOf("mExpandedWhenPinned")) != null,
                    listOf("mExpandedWhenPinned")),
                Piece("notifyHeightChanged", false,
                    notifyHeightChanged != null || notifyHeightChangedReason != null,
                    listOf("notifyHeightChanged(boolean)", "notifyHeightChanged(String,boolean)")),
                Piece("expansionChangedListener", false, fExpansionChangedListener != null,
                    listOf("mExpansionChangedListener")),
                Piece("expansionListenerOnChanged", false, expansionListenerOnChanged != null,
                    listOf("OnExpansionChangedListener.onExpansionChanged(boolean)")),
                Piece("getIntrinsicHeight", false, getIntrinsicHeight != null, listOf("getIntrinsicHeight()")),
                Piece("getPinnedHeadsUpHeight", false, getPinnedHeadsUpHeight != null,
                    listOf("getPinnedHeadsUpHeight()", "getPinnedHeadsUpHeight(boolean)")),
                Piece("contentView", false, content != null, listOf("NotificationContentView")),
                Piece("calculateVisibleType", false, calculateVisibleType != null, listOf("calculateVisibleType()")),
                Piece("selectLayout", false, selectLayout != null, listOf("selectLayout(boolean,boolean)")),
                Piece("shadeSetExpanded", false, shadeSetExpanded != null,
                    listOf("NotificationStackScrollLayout.setIsExpanded(boolean)")),
                Piece("isPinned", false, isPinned != null, listOf("isPinned()")),
                Piece("isChildInGroup", false, isChildInGroup != null, listOf("isChildInGroup()")),
                Piece("isSummaryWithChildren", false, isSummaryWithChildren != null, listOf("isSummaryWithChildren()")),
                Piece("isGroupExpanded", false, isGroupExpanded != null,
                    listOf("isGroupExpanded()", "isGroupExpanded\$1()")),
                Piece("onExpansionChanged", false, onExpansionChanged != null,
                    listOf("onExpansionChanged(boolean,boolean)")),
                Piece("groupExpansionManager", false,
                    groupManager != null && fGroupExpansionManager != null, listOf("GroupExpansionManagerImpl", "mGroupExpansionManager")),
                Piece("setGroupExpanded", false,
                    setGroupExpanded != null || setGroupExpandedAdapter != null,
                    listOf(
                        "setGroupExpanded(NotificationEntry,boolean)",
                        "setGroupExpanded(EntryAdapter,boolean)",
                    )),
                Piece("collapseGroups", false, collapseGroups != null,
                    listOf("collapseGroups()")),
                Piece("presenterOnExpandClicked", false,
                    onExpandClicked != null || onExpandClicked3 != null,
                    listOf(
                        "onExpandClicked(NotificationEntry,boolean)",
                        "onExpandClicked(ExpandableNotificationRow,EntryAdapter,boolean)",
                    )),
                Piece("showNotification", false,
                    showNotification != null || showNotification1 != null,
                    listOf(
                        "showNotification(NotificationEntry,boolean)",
                        "showNotification(NotificationEntry)",
                    )),
                Piece("onEntryAdded", false, onEntryAdded != null, listOf("onEntryAdded(HeadsUpEntry,PinnedStatus)")),
                Piece("createHeadsUpEntry", false, createHeadsUpEntry != null, listOf("createHeadsUpEntry(NotificationEntry)")),
                Piece("removeNotification", false,
                    removeNotification != null || removeNotificationAlt != null,
                    listOf(
                        "removeNotification(String,boolean,String)",
                        "removeNotification(String,String,boolean)",
                    )),
                Piece("childrenContainer", false, containers.isNotEmpty(),
                    listOf("NotificationChildrenContainer", "OplusNotificationChildrenContainer")),
                Piece("addNotification", false, addNotification != null,
                    listOf("addNotification(ExpandableNotificationRow,int)")),
                Piece("addChildNotification", false, addChildNotification != null,
                    listOf("addChildNotification(ExpandableNotificationRow,int)")),
                Piece("messagingText", false, messaging != null, listOf("MessagingTextMessage")),
                Piece("setMaxDisplayedLines", false, setMaxDisplayedLines != null,
                    listOf("setMaxDisplayedLines(int)")),
                Piece("oplusTouchHelper", false, oplusTouch != null,
                    listOf("OplusHeadsUpTouchHelper")),
                Piece("activityStarter", false, activity != null,
                    listOf("StatusBarNotificationActivityStarter")),
                Piece("groupEntrySummary", false, getGroupSummary != null || fGroupSummary != null,
                    listOf("GroupEntry.getSummary()", "GroupEntry.mSummary")),
                Piece("entryGetParent", false, getParent != null,
                    listOf("PipelineEntry.getParent()", "ListEntry.getParent()")),
                Piece("entryKey", false,
                    entryGetKey != null || entryKeyField != null || adapterGetKey != null,
                    listOf("NotificationEntry.getKey()", "PipelineEntry.key", "EntryAdapter.getKey()")),
                Piece("entrySbn", false,
                    entryGetSbn != null || entrySbnField != null || adapterGetSbn != null,
                    listOf("NotificationEntry.getSbn()", "NotificationEntry.mSbn", "EntryAdapter.getSbn()")),
                Piece("sbnKey", false, sbnKey != null, listOf("StatusBarNotification.getKey()")),
                Piece("sbnPackage", false, sbnPackage != null, listOf("StatusBarNotification.getPackageName()")),
                Piece("sbnGroupKey", false, sbnGroupKey != null, listOf("StatusBarNotification.getGroupKey()")),
                Piece("sbnNotification", false, sbnNotification != null, listOf("StatusBarNotification.getNotification()")),
                Piece("sbnPostTime", false, sbnPostTime != null, listOf("StatusBarNotification.getPostTime()")),
            )

            val oplusClass = containers.firstOrNull { it.name.startsWith("com.oplus.") }
                ?: oplusTouch?.takeIf { it.name.startsWith("com.oplus.") }
                ?: headsUp?.takeIf { it.name.startsWith("com.oplus.") }
            val family: String
            val via: String
            when {
                oplusClass != null -> {
                    family = "oplus"; via = oplusClass.simpleName
                }
                getGroupSummary == null && fGroupSummary != null -> {
                    family = "hyperos"; via = "GroupEntry.mSummary"
                }
                showNotification == null && showNotification1 == null && onEntryAdded != null -> {
                    family = "hyperos"; via = "HeadsUpManagerImpl.onEntryAdded"
                }
                isExpandedArg == null && isExpandedNoArg != null -> {
                    family = "vivo"; via = "isExpanded\$1"
                }
                row != null -> {
                    family = "aosp"; via = row.simpleName
                }
                else -> {
                    family = "unknown"; via = "no signature"
                }
            }

            return Capabilities(
                rowClass = row, notificationEntryClass = entry, entryAdapterClass = entryAdapter,
                contentViewClass = content,
                groupExpansionManagerClass = groupManager, headsUpManagerClass = headsUp,
                groupEntryClass = groupEntry, childrenContainerClasses = containers,
                messagingTextClass = messaging, oplusTouchHelperClass = oplusTouch,
                activityStarterClass = activity, presenterClass = presenter,
                isExpandedArg = isExpandedArg, isExpandedNoArg = isExpandedNoArg,
                setSystemExpanded = setSystemExpanded, setUserExpanded2 = setUserExpanded2,
                setUserExpanded1 = setUserExpanded1, setHeadsUp = setHeadsUp,
                setPinnedStatus = setPinnedStatus, isPinned = isPinned,
                isChildInGroup = isChildInGroup, isSummaryWithChildren = isSummaryWithChildren,
                isGroupExpanded = isGroupExpanded, pinnedStatusIsPinned = pinnedStatusIsPinned,
                getIntrinsicHeight = getIntrinsicHeight,
                getPinnedHeadsUpHeight = getPinnedHeadsUpHeight, resetUserExpansion = resetUserExpansion,
                onExpansionChanged = onExpansionChanged,
                notifyHeightChanged = notifyHeightChanged,
                notifyHeightChangedReason = notifyHeightChangedReason,
                expansionListenerOnChanged = expansionListenerOnChanged,
                entryGet = entryGet,
                onNotificationUpdated = onNotificationUpdated,
                contentOnNotificationUpdated = contentOnNotificationUpdated,
                binderInflateViews = binderInflateViews,
                entryRowExists = entryRowExists,
                entryGetAdapter = entryGetAdapter,
                fEntryAdapter = fEntryAdapter,
                fRowEntry = fRowEntry,
                entryKeyField = entryKeyField,
                entrySbnField = entrySbnField,
                entryRowField = entryRowField,
                adapterGetEntry = adapterGetEntry,
                adapterGetKey = adapterGetKey,
                adapterGetSbn = adapterGetSbn,
                adapterGetRow = adapterGetRow,
                adapterGetParent = adapterGetParent,
                fAttachState = fAttachState,
                fAttachParent = fAttachParent,
                entrySetHeadsUp = entrySetHeadsUp,
                fIsHeadsUp = field(row, listOf("mIsHeadsUp")),
                fOnKeyguard = field(row, listOf("mOnKeyguard")),
                fUserExpanded = field(row, listOf("mUserExpanded")),
                fHasUserChangedExpansion = field(row, listOf("mHasUserChangedExpansion")),
                fExpandedWhenPinned = field(row, listOf("mExpandedWhenPinned")),
                fExpansionChangedListener = fExpansionChangedListener,
                fExpandClickListener = fExpandClickListener, arrowOnClick = arrowOnClick,
                fChildrenContainer = fChildrenContainer,
                fNotificationParent = fNotificationParent,
                fGroupParentWhenDismissed = fGroupParentWhenDismissed,
                fAttachedChildren = fAttachedChildren,
                capsAttachedChildren = capsAttachedChildren,
                fGroupExpansionManager = fGroupExpansionManager, fPrivateLayout = fPrivateLayout,
                fExpandedChild = fExpandedChild, fContainingNotification = fContainingNotification,
                calculateVisibleType = calculateVisibleType,
                selectLayout = selectLayout, shadeSetExpanded = shadeSetExpanded,
                setGroupExpanded = setGroupExpanded,
                setGroupExpandedAdapter = setGroupExpandedAdapter,
                collapseGroups = collapseGroups, getParent = getParent,
                getGroupSummary = getGroupSummary, fGroupSummary = fGroupSummary, rootEntry = rootEntry,
                showNotification = showNotification, showNotification1 = showNotification1,
                onEntryAdded = onEntryAdded,
                createHeadsUpEntry = createHeadsUpEntry, removeNotification = removeNotification,
                removeNotificationAlt = removeNotificationAlt,
                onExpandClicked = onExpandClicked, onExpandClicked3 = onExpandClicked3,
                addNotification = addNotification,
                addChildNotification = addChildNotification, setMaxDisplayedLines = setMaxDisplayedLines,
                entryGetKey = entryGetKey, entryGetSbn = entryGetSbn, entryGetRow = entryGetRow,
                sbnKey = sbnKey, sbnPackage = sbnPackage, sbnGroupKey = sbnGroupKey,
                sbnNotification = sbnNotification, sbnPostTime = sbnPostTime,
                pieces = pieces, family = family, familyVia = via,
            )
        }

        private fun log(c: Capabilities) {
            NotifLog.i(c.capsLine())
            for (p in c.missingRequired()) {
                NotifLog.e("caps required missing: ${p.name} tried=${p.triedNames.joinToString(",")}")
            }
            NotifLog.i("family=${c.family} via ${c.familyVia}")
        }

        private fun method(
            cls: Class<*>?,
            names: List<String>,
            params: List<Class<*>>,
            ret: Class<*>?,
            hints: List<String>,
        ): Method? = if (cls == null) null else
            HookTargetResolver.findMethod(cls, names, params, ret, hints)

        private fun anyMethod(cls: Class<*>?, name: String, paramCount: Int): Method? =
            HookTargetResolver.findByNameHint(cls, name, paramCount).firstOrNull()

        private fun field(cls: Class<*>?, names: List<String>): Field? =
            if (cls == null) null else HookTargetResolver.findField(cls, names)

        private fun load(cl: ClassLoader, name: String): Class<*>? = HookTargetResolver.load(cl, name)
    }
}
