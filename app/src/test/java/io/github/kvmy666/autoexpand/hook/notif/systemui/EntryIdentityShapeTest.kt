package io.github.kvmy666.autoexpand.hook.notif.systemui

import android.app.Notification
import android.os.UserHandle
import android.service.notification.StatusBarNotification
import io.github.kvmy666.autoexpand.hook.PrefsBridge
import io.github.kvmy666.autoexpand.hook.notif.core.CoreSurface
import io.github.kvmy666.autoexpand.hook.notif.core.CoreWrite
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.URL
import java.net.URLClassLoader
import java.nio.file.Files

/**
 * JVM stubs shaped exactly like the decoded churn points.
 *
 * Each shape is compiled from Java source with the class and member names quoted in MATRIX1/
 * MATRIX2: lhasa (HyperOS 4), b7s (One UI 8.5), fuxi (HyperOS 3) and aosp17. The real
 * [Capabilities] resolver and [SystemUiAdapter] run against the child-first loader; no name list
 * or brand branch lives in the test.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EntryIdentityShapeTest {

    @Test
    fun lhasaEntryAdapterShapeRegistersSnapshotsGroupsAndExpandsHud() {
        verify(Shape.lhasa(), expectRowSetHeadsUp = true, expectEntrySetHeadsUp = false,
            expectPinnedMethod = true)
    }

    @Test
    fun b7sOneUi85FieldShapeRegistersAndUsesEntrySetHeadsUp() {
        verify(Shape.b7s(), expectRowSetHeadsUp = false, expectEntrySetHeadsUp = true,
            expectPinnedMethod = false)
    }

    @Test
    fun fuxiHyperOs3HasGetKeyButReadsSbnFromTheField() {
        verify(Shape.fuxi(), expectRowSetHeadsUp = true, expectEntrySetHeadsUp = false,
            expectPinnedMethod = true)
    }

    @Test
    fun aosp17EntryAdapterShapeRegistersAndUsesAllNewShapes() {
        verify(Shape.aosp17(), expectRowSetHeadsUp = false, expectEntrySetHeadsUp = true,
            expectPinnedMethod = false)
    }

    @Test
    fun a15OneUi7UsesBaseHeadsUpManagerOneArgShowNotification() {
        val shape = Shape.a15()
        val loader = compileAndLoad(shape)
        val caps = Capabilities.buildForTest(loader)
        assertNull("no 2-arg showNotification", caps.showNotification)
        assertNotNull("1-arg BaseHeadsUpManager.showNotification", caps.showNotification1)
        verify(shape, expectRowSetHeadsUp = true, expectEntrySetHeadsUp = false,
            expectPinnedMethod = false)
    }

    @Test
    fun oos16LegacyModeNeverAsksTheAssertingAdapterGetter() {
        val shape = Shape.oos16LegacyAdapterThrows()
        val loader = compileAndLoad(shape)
        val caps = Capabilities.buildForTest(loader)
        assertTrue("legacy identity mode", !caps.identityV2)
        val row = newRow(loader, shape)
        val entry = newEntry(loader, shape)
        entry.javaClass.getField("mSbn").set(entry, statusBarNotification())
        entry.javaClass.getField("row").set(entry, row)
        row.javaClass.getField("mEntry").set(row, entry)
        val adapterCls = loader.loadClass(ADAPTER_IMPL)
        row.javaClass.getField("mEntryAdapter").set(
            row,
            adapterCls.getConstructor(loader.loadClass(ENTRY), loader.loadClass(ROW))
                .newInstance(entry, row),
        )
        val sut = SystemUiAdapter(PrefsBridge())
        sut.bindCapabilitiesForTest(caps)
        assertEquals("0|pkg|1|null|1000", sut.register(row))
        repeat(4) { sut.snapshot(row) }
        assertEquals(
            "the adapter getter must stay untouched when the legacy entry answered",
            0, row.javaClass.getField("adapterCalls").getInt(row),
        )
        row.javaClass.getField("mGroupExpansionManager").set(
            row,
            loader.loadClass(GROUP_MANAGER).getConstructor().newInstance(),
        )
        sut.executeForTest(
            listOf(CoreWrite(CoreSurface.GROUP, "0|pkg|1|null|1000", "groupExpanded", true, "shape-test"))
        )
        assertEquals(
            "the legacy setter still runs through the entry without the adapter getter",
            true, row.javaClass.getField("groupExpanded").getBoolean(row),
        )
        assertEquals(0, row.javaClass.getField("adapterCalls").getInt(row))
    }

    /**
     * Mixed A16 shape: legacy `getEntry()`/`getKey()`/`getSbn()` answer, so `identityOfRow` stays
     * in legacy mode and leaves `adapter` null, but the group manager only declares the
     * EntryAdapter-typed setter (ColorOS 17 proxy). The write must resolve the adapter lazily.
     */
    @Test
    fun legacyGettersWithAdapterOnlySetterReachTheAdapterOverload() {
        val shape = Shape.legacyGettersAdapterOnlySetter()
        val loader = compileAndLoad(shape)
        val caps = Capabilities.buildForTest(loader)
        assertTrue("legacy identity mode", !caps.identityV2)
        assertNull("legacy setter absent", caps.setGroupExpanded)
        assertNotNull("adapter setter present", caps.setGroupExpandedAdapter)
        val row = newRow(loader, shape)
        val entry = newEntry(loader, shape)
        entry.javaClass.getField("mSbn").set(entry, statusBarNotification())
        entry.javaClass.getField("row").set(entry, row)
        row.javaClass.getField("mEntry").set(row, entry)
        val adapterCls = loader.loadClass(ADAPTER_IMPL)
        row.javaClass.getField("mEntryAdapter").set(
            row,
            adapterCls.getConstructor(loader.loadClass(ENTRY), loader.loadClass(ROW))
                .newInstance(entry, row),
        )
        row.javaClass.getField("mGroupExpansionManager").set(
            row,
            loader.loadClass(GROUP_MANAGER).getConstructor().newInstance(),
        )
        val sut = SystemUiAdapter(PrefsBridge())
        sut.bindCapabilitiesForTest(caps)
        val key = sut.register(row)!!
        assertEquals(key, sut.snapshot(row)?.key)
        assertEquals(
            "the snapshot path must not resolve the adapter in legacy mode",
            0, adapterCalls(row),
        )
        sut.executeForTest(
            listOf(CoreWrite(CoreSurface.GROUP, key, "groupExpanded", true, "shape-test"))
        )
        assertEquals(
            "the adapter-typed setter reached the manager with the row's adapter",
            true, row.javaClass.getField("groupExpanded").getBoolean(row),
        )
        assertEquals("only the group write resolves the adapter", 1, adapterCalls(row))
    }

    private fun adapterCalls(row: Any): Int =
        row.javaClass.getField("adapterCalls").getInt(row)

    @Test
    fun a17AdapterModeNeverAsksTheAssertingLegacyGetter() {
        val shape = Shape.a17EntryThrows()
        val loader = compileAndLoad(shape)
        val caps = Capabilities.buildForTest(loader)
        assertTrue("adapter identity mode", caps.identityV2)
        val row = newRow(loader, shape)
        val entry = newEntry(loader, shape)
        entry.javaClass.getField("mSbn").set(entry, statusBarNotification())
        entry.javaClass.getField("row").set(entry, row)
        val adapterCls = loader.loadClass(ADAPTER_IMPL)
        row.javaClass.getField("mEntryAdapter").set(
            row,
            adapterCls.getConstructor(loader.loadClass(ENTRY), loader.loadClass(ROW))
                .newInstance(entry, row),
        )
        val sut = SystemUiAdapter(PrefsBridge())
        sut.bindCapabilitiesForTest(caps)
        assertEquals("0|pkg|1|null|1000", sut.register(row))
        repeat(4) { sut.snapshot(row) }
        assertEquals(
            "the legacy getter must stay untouched when the adapter answered",
            0, row.javaClass.getField("entryCalls").getInt(row),
        )
    }

    private fun verify(
        shape: Shape,
        expectRowSetHeadsUp: Boolean,
        expectEntrySetHeadsUp: Boolean,
        expectPinnedMethod: Boolean,
    ) {
        val loader = compileAndLoad(shape)
        val caps = Capabilities.buildForTest(loader)
        assertTrue("missing required: ${caps.missingRequired().map { it.name }}",
            caps.missingRequired().isEmpty())
        assertTrue("entryKey", caps.entryKeyAvailable)
        assertTrue("entrySbn", caps.entrySbnAvailable)
        assertTrue("group setter", caps.setGroupExpanded != null || caps.setGroupExpandedAdapter != null)
        assertTrue("HUD entry", caps.showNotification != null || caps.showNotification1 != null ||
            caps.onEntryAdded != null)
        assertEquals(expectRowSetHeadsUp, caps.setHeadsUp != null)
        assertEquals(expectEntrySetHeadsUp, caps.entrySetHeadsUp != null)
        assertEquals(expectPinnedMethod, caps.setPinnedStatus != null)
        if (shape.adapterShape) {
            assertNotNull("EntryAdapter.getKey", caps.adapterGetKey)
            assertNotNull("EntryAdapter.getSbn", caps.adapterGetSbn)
        }
        if (shape.notifyReason) {
            assertNotNull("notifyHeightChanged(String,boolean)", caps.notifyHeightChangedReason)
        } else {
            assertNotNull("notifyHeightChanged(boolean)", caps.notifyHeightChanged)
        }
        if (shape.presenter3arg) assertNotNull("onExpandClicked 3-arg", caps.onExpandClicked3)
        if (shape.binderUpdate) {
            assertNull("row update absent on A17", caps.onNotificationUpdated)
            assertNull("content update absent on A17", caps.contentOnNotificationUpdated)
            assertNotNull("binder update", caps.binderInflateViews)
            assertNotNull("entry.rowExists", caps.entryRowExists)
        } else {
            assertNotNull(
                "update entry point",
                caps.onNotificationUpdated ?: caps.contentOnNotificationUpdated,
            )
        }

        val row = newRow(loader, shape)
        val entry = newEntry(loader, shape)
        val sbn = statusBarNotification()
        entry.javaClass.getField("mSbn").set(entry, sbn)
        entry.javaClass.getField("row").set(entry, row)
        if (shape.rowHasEntryField) row.javaClass.getField("mEntry").set(row, entry)
        if (shape.rowHasAdapter) {
            val adapterCls = loader.loadClass(ADAPTER_IMPL)
            val adapter = adapterCls.getConstructor(
                loader.loadClass(ENTRY), loader.loadClass(ROW)
            ).newInstance(entry, row)
            row.javaClass.getField("mEntryAdapter").set(row, adapter)
        }
        val managerCls = loader.loadClass(GROUP_MANAGER)
        row.javaClass.getField("mGroupExpansionManager").set(row, managerCls.getConstructor().newInstance())

        val adapter = SystemUiAdapter(PrefsBridge())
        adapter.bindCapabilitiesForTest(caps)
        val key = adapter.register(row)
        assertNotNull("register", key)
        assertEquals(key, adapter.snapshot(key!!)?.key)
        val snap = adapter.snapshot(row)
        assertNotNull("snapshot", snap)
        assertEquals("pkg", snap?.pkg)
        assertEquals(1700000000000L, snap?.whenMillis)

        // Group setter reached: the manager writes the row's group state.
        adapter.executeForTest(
            listOf(CoreWrite(CoreSurface.GROUP, key, "groupExpanded", true, "shape-test"))
        )
        assertEquals(true, row.javaClass.getField("groupExpanded").getBoolean(row))

        // HUD pinned write reached: field + the shape's notifyHeightChanged.
        row.javaClass.getField("mExpandedWhenPinned").setBoolean(row, false)
        adapter.executeForTest(
            listOf(CoreWrite(CoreSurface.HUD, key, "arrowExpand", true, "shape-test"))
        )
        assertEquals(true, row.javaClass.getField("mExpandedWhenPinned").getBoolean(row))
        assertTrue(
            "notifyHeightChanged count",
            row.javaClass.getField("notifyCount").getInt(row) > 0,
        )
    }

    private fun newRow(loader: ClassLoader, shape: Shape): Any =
        loader.loadClass(ROW).getConstructor().newInstance()

    private fun newEntry(loader: ClassLoader, shape: Shape): Any =
        loader.loadClass(ENTRY).getConstructor(String::class.java)
            .newInstance("0|pkg|1|null|1000")

    private fun statusBarNotification(): StatusBarNotification {
        val notification = Notification().apply {
            `when` = 1700000000000L
            flags = 0
        }
        return StatusBarNotification(
            "pkg", "pkg", 1, null, 1000, 1000, 0, notification,
            UserHandle.getUserHandleForUid(1000), 1700000000000L,
        )
    }

    // ── shape source generation ─────────────────────────────────────────────────

    private data class Shape(
        val name: String,
        val adapterShape: Boolean,
        val rowHasGetEntry: Boolean,
        val rowHasEntryField: Boolean,
        val rowHasAdapter: Boolean,
        val entryHasGetKey: Boolean,
        val entryHasGetSbn: Boolean,
        val rowHasSetHeadsUp: Boolean,
        val entryHasSetHeadsUp: Boolean,
        val groupAdapterSig: Boolean,
        val presenter3arg: Boolean,
        val notifyReason: Boolean,
        val pinnedMethod: Boolean,
        val showNotification: String,
        val baseShowNotification: Boolean,
        val binderUpdate: Boolean,
        val removeAlt: Boolean,
        val adapterGetThrows: Boolean = false,
        val entryGetThrows: Boolean = false,
    ) {
        val entryShape: Boolean get() = !adapterShape && !entryHasGetSbn

        companion object {
            fun lhasa() = Shape(
                name = "lhasa", adapterShape = true, rowHasGetEntry = false,
                rowHasEntryField = false, rowHasAdapter = true, entryHasGetKey = false,
                entryHasGetSbn = false, rowHasSetHeadsUp = true, entryHasSetHeadsUp = false,
                groupAdapterSig = true, presenter3arg = true, notifyReason = true,
                pinnedMethod = true, showNotification = "none", baseShowNotification = false,
                binderUpdate = false, removeAlt = true,
            )

            fun b7s() = Shape(
                name = "b7s", adapterShape = true, rowHasGetEntry = false,
                rowHasEntryField = true, rowHasAdapter = true, entryHasGetKey = false,
                entryHasGetSbn = false, rowHasSetHeadsUp = false, entryHasSetHeadsUp = true,
                groupAdapterSig = true, presenter3arg = true, notifyReason = false,
                pinnedMethod = false, showNotification = "none", baseShowNotification = false,
                binderUpdate = false, removeAlt = true,
            )

            fun fuxi() = Shape(
                name = "fuxi", adapterShape = false, rowHasGetEntry = true,
                rowHasEntryField = true, rowHasAdapter = false, entryHasGetKey = true,
                entryHasGetSbn = false, rowHasSetHeadsUp = true, entryHasSetHeadsUp = false,
                groupAdapterSig = false, presenter3arg = false, notifyReason = false,
                pinnedMethod = true, showNotification = "none", baseShowNotification = false,
                binderUpdate = false, removeAlt = false,
            )

            fun aosp17() = Shape(
                name = "aosp17", adapterShape = true, rowHasGetEntry = false,
                rowHasEntryField = false, rowHasAdapter = true, entryHasGetKey = false,
                entryHasGetSbn = false, rowHasSetHeadsUp = false, entryHasSetHeadsUp = true,
                groupAdapterSig = true, presenter3arg = true, notifyReason = true,
                pinnedMethod = false, showNotification = "none", baseShowNotification = false,
                binderUpdate = true, removeAlt = true,
            )

            /** One UI 7 / HyperOS 2 / Meizu A15: 1-arg `BaseHeadsUpManager.showNotification`. */
            fun a15() = Shape(
                name = "a15", adapterShape = false, rowHasGetEntry = true,
                rowHasEntryField = true, rowHasAdapter = false, entryHasGetKey = true,
                entryHasGetSbn = false, rowHasSetHeadsUp = true, entryHasSetHeadsUp = false,
                groupAdapterSig = false, presenter3arg = false, notifyReason = false,
                pinnedMethod = false, showNotification = "none", baseShowNotification = true,
                binderUpdate = false, removeAlt = false,
            )

            /** OOS16: the legacy entry answers; `getEntryAdapter` asserts new mode on every call. */
            fun oos16LegacyAdapterThrows() = Shape(
                name = "oos16-legacy-throw", adapterShape = true, rowHasGetEntry = true,
                rowHasEntryField = true, rowHasAdapter = true, entryHasGetKey = true,
                entryHasGetSbn = true, rowHasSetHeadsUp = true, entryHasSetHeadsUp = false,
                groupAdapterSig = false, presenter3arg = false, notifyReason = false,
                pinnedMethod = true, showNotification = "none", baseShowNotification = false,
                binderUpdate = false, removeAlt = false, adapterGetThrows = true,
            )

            /**
             * Legacy identity getters answer, but the group manager only has the
             * `setGroupExpanded(EntryAdapter, boolean)` overload (mixed A16 vendor shape).
             */
            fun legacyGettersAdapterOnlySetter() = Shape(
                name = "legacy-adapter-setter", adapterShape = true, rowHasGetEntry = true,
                rowHasEntryField = true, rowHasAdapter = true, entryHasGetKey = true,
                entryHasGetSbn = true, rowHasSetHeadsUp = true, entryHasSetHeadsUp = false,
                groupAdapterSig = true, presenter3arg = false, notifyReason = false,
                pinnedMethod = true, showNotification = "none", baseShowNotification = false,
                binderUpdate = false, removeAlt = false,
            )

            /** A17: the adapter answers; legacy `getEntry` asserts new mode on every call. */
            fun a17EntryThrows() = Shape(
                name = "a17-entry-throw", adapterShape = true, rowHasGetEntry = true,
                rowHasEntryField = false, rowHasAdapter = true, entryHasGetKey = false,
                entryHasGetSbn = false, rowHasSetHeadsUp = false, entryHasSetHeadsUp = true,
                groupAdapterSig = true, presenter3arg = true, notifyReason = true,
                pinnedMethod = false, showNotification = "none", baseShowNotification = false,
                binderUpdate = true, removeAlt = true, entryGetThrows = true,
            )
        }
    }

    private fun compileAndLoad(shape: Shape): ClassLoader {
        val dir = Files.createTempDirectory("ae-${shape.name}").toFile()
        val src = File(dir, "src").apply { mkdirs() }
        val out = File(dir, "out").apply { mkdirs() }
        for ((path, code) in sources(shape)) {
            File(src, path).apply { parentFile.mkdirs() }.writeText(code)
        }
        // Compile-only Android type stubs. At runtime the child loader delegates `android.*` to
        // the parent (Robolectric), so these stubs never shadow the real classes.
        File(src, "android/service/notification/StatusBarNotification.java").apply {
            parentFile.mkdirs()
        }.writeText(
            "package android.service.notification;\n" +
                "public class StatusBarNotification { }\n"
        )
        File(src, "android/app/Notification.java").apply { parentFile.mkdirs() }.writeText(
            "package android.app;\n" +
                "public class Notification { public long when; public int flags; }\n"
        )
        File(src, "android/view/View.java").apply { parentFile.mkdirs() }.writeText(
            "package android.view;\n" +
                "public class View { }\n"
        )
        val sources = src.walkTopDown().filter { it.isFile && it.name.endsWith(".java") }.toList()
        val javac = File(System.getProperty("java.home"), "bin/javac")
        val cmd = mutableListOf(
            javac.absolutePath, "-d", out.absolutePath,
        )
        cmd += sources.map { it.absolutePath }
        val process = ProcessBuilder(cmd).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        val ok = process.waitFor() == 0
        assertTrue("javac ${shape.name}: $output", ok)
        return ShapeLoader(out.toURI().toURL(), javaClass.classLoader)
    }

    private fun sources(shape: Shape): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        fun add(fqcn: String, code: String) {
            out[fqcn.replace('.', '/') + ".java"] = code
        }

        add(PIPELINE, """
            package com.android.systemui.statusbar.notification.collection;
            public abstract class PipelineEntry {
                public final String key;
                public PipelineEntry(String key) { this.key = key; }
            }
        """)

        val entryMethods = buildString {
            if (shape.entryHasGetKey) append("public String getKey() { return key; }\n")
            if (shape.entryHasGetSbn) append("public android.service.notification.StatusBarNotification getSbn() { return mSbn; }\n")
            if (shape.entryHasSetHeadsUp) append("public void setHeadsUp(boolean up) { if (row != null) row.mIsHeadsUp = up; }\n")
        }
        add(ENTRY, """
            package com.android.systemui.statusbar.notification.collection;
            public class NotificationEntry extends PipelineEntry {
                public android.service.notification.StatusBarNotification mSbn;
                public com.android.systemui.statusbar.notification.row.ExpandableNotificationRow row;
                public NotificationEntry(String key) { super(key); }
                public boolean rowExists() { return row != null; }
                $entryMethods
            }
        """)

        add(ADAPTER, """
            package com.android.systemui.statusbar.notification.collection;
            public interface EntryAdapter {
                String getKey();
                android.service.notification.StatusBarNotification getSbn();
                NotificationEntry getEntry();
                PipelineEntry getParent();
                com.android.systemui.statusbar.notification.row.ExpandableNotificationRow getRow();
            }
        """)
        if (shape.rowHasAdapter) {
            add(ADAPTER_IMPL, """
                package com.android.systemui.statusbar.notification.collection;
                public final class NotificationEntryAdapter implements EntryAdapter {
                    public NotificationEntry entry;
                    public com.android.systemui.statusbar.notification.row.ExpandableNotificationRow row;
                    public NotificationEntryAdapter(NotificationEntry entry,
                        com.android.systemui.statusbar.notification.row.ExpandableNotificationRow row) {
                        this.entry = entry; this.row = row;
                    }
                    public String getKey() { return entry.key; }
                    public android.service.notification.StatusBarNotification getSbn() { return entry.mSbn; }
                    public NotificationEntry getEntry() { return entry; }
                    public PipelineEntry getParent() { return entry.parent; }
                    public com.android.systemui.statusbar.notification.row.ExpandableNotificationRow getRow() { return row; }
                }
            """)
            // PipelineEntry has no attachState in the stubs; the adapter parent is null.
            // Re-declare the method against a field added to NotificationEntry.
            add(PIPELINE, """
                package com.android.systemui.statusbar.notification.collection;
                public abstract class PipelineEntry {
                    public final String key;
                    public PipelineEntry parent;
                    public PipelineEntry(String key) { this.key = key; }
                }
            """)
            add(ENTRY, """
                package com.android.systemui.statusbar.notification.collection;
                public class NotificationEntry extends PipelineEntry {
                    public android.service.notification.StatusBarNotification mSbn;
                    public com.android.systemui.statusbar.notification.row.ExpandableNotificationRow row;
                    public NotificationEntry(String key) { super(key); }
                    public boolean rowExists() { return row != null; }
                    $entryMethods
                }
            """)
        }

        add(ROW, rowSource(shape))
        add(CONTENT, """
            package com.android.systemui.statusbar.notification.row;
            import com.android.systemui.statusbar.notification.collection.NotificationEntry;
            public class NotificationContentView {
                public Object mExpandedChild;
                public int calculateVisibleType() { return 1; }
                public void selectLayout(boolean a, boolean b) { }
                ${if (!shape.binderUpdate) "public void onNotificationUpdated(NotificationEntry entry) { }" else ""}
            }
        """)
        if (shape.binderUpdate) {
            add(BINDER, """
                package com.android.systemui.statusbar.notification.collection.inflation;
                import com.android.systemui.statusbar.notification.collection.NotificationEntry;
                public class NotificationRowBinderImpl {
                    public void inflateViews(NotificationEntry entry, Object params,
                        Object callback) { }
                }
            """)
        }
        add(LISTENER, """
            package com.android.systemui.statusbar.notification.row;
            public class ClickListener {
                public void onClick(android.view.View view) { }
            }
        """)
        add(GROUP_MANAGER, groupManagerSource(shape))
        add(PRESENTER, presenterSource(shape))
        if (shape.baseShowNotification) {
            // One UI 7 / HyperOS 2 / Meizu A15: no HeadsUpManagerImpl in the dex; the HUD entry,
            // createHeadsUpEntry and onEntryAdded callbacks are all on BaseHeadsUpManager.
            add(BASE_HUD, """
                package com.android.systemui.statusbar.policy;
                import com.android.systemui.statusbar.notification.collection.NotificationEntry;
                import com.android.systemui.statusbar.notification.headsup.PinnedStatus;
                public class BaseHeadsUpManager {
                    public static class HeadsUpEntry {
                        public NotificationEntry mEntry;
                    }
                    public HeadsUpEntry createHeadsUpEntry(NotificationEntry entry) {
                        HeadsUpEntry e = new HeadsUpEntry(); e.mEntry = entry; return e;
                    }
                    public void onEntryAdded(HeadsUpEntry entry, PinnedStatus status) { }
                    public void showNotification(NotificationEntry entry) { }
                    public boolean removeNotification(String a, boolean b, String c) { return true; }
                }
            """)
        } else {
            add(HUD, hudSource(shape))
        }
        add(PINNED, """
            package com.android.systemui.statusbar.notification.headsup;
            public class PinnedStatus {
                public static final PinnedStatus PINNED = new PinnedStatus(true);
                public static final PinnedStatus NOT_PINNED = new PinnedStatus(false);
                private final boolean pinned;
                private PinnedStatus(boolean pinned) { this.pinned = pinned; }
                public boolean isPinned() { return pinned; }
            }
        """)
        add(STACK, """
            package com.android.systemui.statusbar.notification.stack;
            public class NotificationStackScrollLayout {
                public void setIsExpanded(boolean expanded) { }
            }
        """)
        add(GROUP_ENTRY, """
            package com.android.systemui.statusbar.notification.collection;
            public class GroupEntry extends PipelineEntry {
                public NotificationEntry mSummary;
                public GroupEntry(String key) { super(key); }
            }
        """)
        return out
    }

    private fun rowSource(shape: Shape): String = buildString {
        append("""
            package com.android.systemui.statusbar.notification.row;
            import com.android.systemui.statusbar.notification.collection.NotificationEntry;
            import com.android.systemui.statusbar.notification.collection.EntryAdapter;
            import com.android.systemui.statusbar.notification.collection.render.GroupExpansionManagerImpl;
            import com.android.systemui.statusbar.notification.headsup.PinnedStatus;
            public class ExpandableNotificationRow {
                public boolean mIsHeadsUp;
                public boolean mOnKeyguard;
                public boolean mHasUserChangedExpansion;
                public boolean mUserExpanded;
                public boolean mExpandedWhenPinned;
                public boolean groupExpanded;
                public int notifyCount;
                public ClickListener mExpandClickListener;
                public GroupExpansionManagerImpl mGroupExpansionManager;
        """)
        if (shape.rowHasEntryField) append("    public NotificationEntry mEntry;\n")
        if (shape.rowHasAdapter) append("    public EntryAdapter mEntryAdapter;\n")
        append("""
                public boolean isExpanded(boolean z) { return false; }
                public boolean isPinned() { return true; }
                public boolean isChildInGroup() { return false; }
                public boolean isSummaryWithChildren() { return false; }
                public boolean isGroupExpanded() { return groupExpanded; }
                public void onExpansionChanged(boolean a, boolean b) { }
                public void setUserExpanded(boolean z, boolean allowChildren) { mUserExpanded = z; }
                public void setUserExpanded(boolean z) { setUserExpanded(z, false); }
                public void addChildNotification(ExpandableNotificationRow row, int i) { }
        """)
        if (shape.rowHasGetEntry) {
            if (shape.entryGetThrows) {
                append("    public int entryCalls;\n")
                append(
                    "    public NotificationEntry getEntry() { entryCalls++; " +
                        "throw new IllegalStateException(\"unsafeAssertInNewMode\"); }\n"
                )
            } else {
                append("    public NotificationEntry getEntry() { return mEntry; }\n")
            }
        }
        if (shape.rowHasAdapter) {
            if (shape.adapterGetThrows) {
                append("    public int adapterCalls;\n")
                append(
                    "    public EntryAdapter getEntryAdapter() { adapterCalls++; " +
                        "throw new IllegalStateException(\"unsafeAssertInNewMode\"); }\n"
                )
            } else {
                append("    public int adapterCalls;\n")
                append(
                    "    public EntryAdapter getEntryAdapter() { adapterCalls++; " +
                        "return mEntryAdapter; }\n"
                )
            }
        }
        if (shape.rowHasSetHeadsUp) append("    public void setHeadsUp(boolean up) { mIsHeadsUp = up; }\n")
        if (shape.pinnedMethod) append("    public void setPinnedStatus(PinnedStatus p) { }\n")
        if (shape.notifyReason) {
            append("    public void notifyHeightChanged(String reason, boolean z) { notifyCount++; }\n")
        } else {
            append("    public void notifyHeightChanged(boolean z) { notifyCount++; }\n")
        }
        append("}\n")
    }

    private fun groupManagerSource(shape: Shape): String = buildString {
        append("""
            package com.android.systemui.statusbar.notification.collection.render;
            import com.android.systemui.statusbar.notification.collection.NotificationEntry;
            import com.android.systemui.statusbar.notification.collection.EntryAdapter;
            public class GroupExpansionManagerImpl {
        """)
        if (shape.groupAdapterSig) {
            append("""
                public void setGroupExpanded(EntryAdapter adapter, boolean expanded) {
                    if (adapter.getRow() != null) adapter.getRow().groupExpanded = expanded;
                }
            """)
        } else {
            append("""
                public void setGroupExpanded(NotificationEntry entry, boolean expanded) {
                    if (entry.row != null) entry.row.groupExpanded = expanded;
                }
            """)
        }
        append("    public void collapseGroups() { }\n}\n")
    }

    private fun presenterSource(shape: Shape): String = buildString {
        append("""
            package com.android.systemui.statusbar.phone;
            import com.android.systemui.statusbar.notification.collection.NotificationEntry;
            import com.android.systemui.statusbar.notification.collection.EntryAdapter;
            import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow;
            public class StatusBarNotificationPresenter {
        """)
        if (shape.presenter3arg) {
            append("""
                public void onExpandClicked(ExpandableNotificationRow row, EntryAdapter adapter,
                    boolean expanded) { }
            """)
        } else {
            append("    public void onExpandClicked(NotificationEntry entry, boolean expanded) { }\n")
        }
        append("}\n")
    }

    private fun hudSource(shape: Shape): String = buildString {
        append("""
            package com.android.systemui.statusbar.notification.headsup;
            import com.android.systemui.statusbar.notification.collection.NotificationEntry;
            public class HeadsUpManagerImpl${if (shape.baseShowNotification) " extends BaseHeadsUpManager" else ""} {
                public static class HeadsUpEntry {
                    public NotificationEntry mEntry;
                }
                public HeadsUpEntry createHeadsUpEntry(NotificationEntry entry) {
                    HeadsUpEntry e = new HeadsUpEntry(); e.mEntry = entry; return e;
                }
                public void onEntryAdded(HeadsUpEntry entry, PinnedStatus status) { }
        """)
        if (shape.showNotification == "one") {
            append("    public void showNotification(NotificationEntry entry) { }\n")
        } else if (shape.showNotification == "two") {
            append("    public void showNotification(NotificationEntry entry, boolean pinned) { }\n")
        }
        if (shape.removeAlt) {
            append("    public boolean removeNotification(String a, String b, boolean c) { return true; }\n")
        } else {
            append("    public boolean removeNotification(String a, boolean b, String c) { return true; }\n")
        }
        append("}\n")
    }

    private class ShapeLoader(url: URL, parent: ClassLoader) : URLClassLoader(arrayOf(url), parent) {
        override fun loadClass(name: String, resolve: Boolean): Class<*> {
            synchronized(this) {
                var found = findLoadedClass(name)
                if (found == null && name.startsWith("com.android.systemui.")) {
                    found = try { findClass(name) } catch (_: ClassNotFoundException) { null }
                }
                if (found == null) return super.loadClass(name, resolve)
                if (resolve) resolveClass(found)
                return found
            }
        }
    }

    private companion object {
        const val PIPELINE = "com.android.systemui.statusbar.notification.collection.PipelineEntry"
        const val ENTRY = "com.android.systemui.statusbar.notification.collection.NotificationEntry"
        const val ADAPTER = "com.android.systemui.statusbar.notification.collection.EntryAdapter"
        const val ADAPTER_IMPL =
            "com.android.systemui.statusbar.notification.collection.NotificationEntryAdapter"
        const val ROW = "com.android.systemui.statusbar.notification.row.ExpandableNotificationRow"
        const val CONTENT =
            "com.android.systemui.statusbar.notification.row.NotificationContentView"
        const val LISTENER = "com.android.systemui.statusbar.notification.row.ClickListener"
        const val BINDER =
            "com.android.systemui.statusbar.notification.collection.inflation.NotificationRowBinderImpl"
        const val GROUP_MANAGER =
            "com.android.systemui.statusbar.notification.collection.render.GroupExpansionManagerImpl"
        const val PRESENTER =
            "com.android.systemui.statusbar.phone.StatusBarNotificationPresenter"
        const val HUD = "com.android.systemui.statusbar.notification.headsup.HeadsUpManagerImpl"
        const val BASE_HUD =
            "com.android.systemui.statusbar.policy.BaseHeadsUpManager"
        const val PINNED = "com.android.systemui.statusbar.notification.headsup.PinnedStatus"
        const val STACK =
            "com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayout"
        const val GROUP_ENTRY = "com.android.systemui.statusbar.notification.collection.GroupEntry"
    }
}
