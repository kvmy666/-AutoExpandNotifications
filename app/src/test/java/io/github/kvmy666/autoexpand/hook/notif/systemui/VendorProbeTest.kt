package io.github.kvmy666.autoexpand.hook.notif.systemui

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.URL
import java.net.URLClassLoader

/**
 * Vendor-static probe: feeds decoded vendor SystemUI jars to the real resolver.
 *
 * The brief for TASK MATRIX1 requires every vendor UI to be measured by the **same**
 * capability-resolution code the engine runs (`Capabilities.kt`), not by a copy of the
 * class/method names. This test therefore calls [Capabilities.buildForTest] on a class loader
 * built from dex2jar output; no name list lives here.
 *
 * Hard rules copied from the install path:
 *  - classes are loaded with `ClassLoader.loadClass` / `getDeclaredMethod` / `getDeclaredField`
 *    only, so no `<clinit>` runs (the crash that poisoned `GroupEntry` on OxygenOS);
 *  - `GroupEntry.ROOT_ENTRY` is never read: the dump prints `rootEntry=DEFERRED` exactly as the
 *    install-time log does;
 *  - a missing framework jar is visible as a piece=0 row, never silently emulated.
 *
 * Input (outside the repo, never committed):
 * ```
 * $AE_VENDOR_PROBE_DIR/<ui>/jars/<name>.jar     # dex2jar of SystemUI + framework jars (+ plugins)
 * $AE_VENDOR_PROBE_DIR/<ui>/meta.txt       # optional key=value evidence lines
 * ```
 * Output: `$AE_VENDOR_PROBE_OUT` (default `<dir>/probe-output.md`).
 *
 * Without `AE_VENDOR_PROBE_DIR` the test is skipped, so the normal JVM gate does not depend on a
 * machine-local vendor corpus. Run the probe with:
 * ```
 * AE_VENDOR_PROBE_DIR=/home/abdulkarim/vendor-sysui/probe \
 * AE_VENDOR_PROBE_OUT=... md \
 *   ./gradlew :app:testDebugUnitTest --tests '*VendorProbeTest*'
 * ```
 */
class VendorProbeTest {

    @Test
    fun `vendor SystemUI jars resolve through the engine capability code`() {
        val corpus = (System.getProperty("ae.vendor.probe.dir")
            ?: System.getenv("AE_VENDOR_PROBE_DIR"))?.let(::File)
        assumeTrue(
            "ae.vendor.probe.dir is not set; vendor probe skipped",
            corpus != null && corpus.isDirectory,
        )
        val dir = corpus ?: return
        val out = (System.getProperty("ae.vendor.probe.out")
            ?: System.getenv("AE_VENDOR_PROBE_OUT"))?.let(::File)
            ?: File(dir, "probe-output.md")

        val uiDirs = dir.listFiles { f -> f.isDirectory && File(f, "jars").isDirectory }
            ?.sortedBy { it.name }
            .orEmpty()
        assumeTrue("no <ui>/jars directory under $dir", uiDirs.isNotEmpty())

        val report = StringBuilder()
        report.append("# Vendor SystemUI capability probe\n\n")
        report.append("Resolver: `Capabilities.buildForTest` — the engine's presence-only resolver; ")
        report.append("no `<clinit>`, no field reads.\n\n")

        for (ui in uiDirs) {
            val jars = File(ui, "jars").listFiles { f -> f.isFile && f.name.endsWith(".jar") }
                ?.sortedBy { it.name }
                .orEmpty()
            report.append("## ").append(ui.name).append("\n\n")
            File(ui, "meta.txt").takeIf { it.isFile }?.readLines()?.forEach {
                if (it.isNotBlank()) report.append("- ").append(it).append('\n')
            }
            if (jars.isEmpty()) {
                report.append("\nPROBE: FAIL — no jars\n\n")
                continue
            }

            val loader = VendorClassLoader(
                jars.map { it.toURI().toURL() }.toTypedArray(),
                javaClass.classLoader,
            )
            val caps = try {
                Capabilities.buildForTest(loader)
            } catch (t: Throwable) {
                report.append("\nPROBE: FAIL — resolver threw ")
                    .append(t.javaClass.name).append(": ").append(t.message).append("\n\n")
                continue
            }

            report.append("\n`").append(caps.capsLine()).append("`\n\n")
            report.append("family=").append(caps.family)
                .append(" via ").append(caps.familyVia).append("\n\n")
            report.append("| piece | req | present | resolved | fallback | tried |\n")
            report.append("|---|---|---|---|---|---|\n")
            for (row in caps.diagCapabilities()) {
                report.append("| ").append(cell(row.name))
                    .append(" | ").append(if (row.required) "Y" else "")
                    .append(" | ").append(if (row.present) "1" else "0")
                    .append(" | ").append(cell(row.resolved ?: ""))
                    .append(" | ").append(cell(row.fallback ?: ""))
                    .append(" | ").append(cell(row.tried.joinToString(", ")))
                    .append(" |\n")
            }
            report.append("\n### Engine path\n\n")
            for (line in enginePath(caps)) {
                report.append("- ").append(line).append('\n')
            }
            report.append('\n')
        }

        out.parentFile?.mkdirs()
        out.writeText(report.toString())
        println(report)
    }

    /**
     * The feature gates as `NotifHooks` / `SystemUiAdapter` apply them. Only the resolved
     * booleans/members from [Capabilities] are consulted; this is a presentation of the same
     * handles, not a second capability table.
     */
    private fun enginePath(c: Capabilities): List<String> {
        val out = mutableListOf<String>()
        val missing = c.missingRequired()
        if (missing.isNotEmpty()) {
            out += "INSTALL: REFUSED — missing required: " +
                missing.joinToString(", ") { it.name }
            return out
        }
        out += "INSTALL: notif engine installs (missingRequired=0)"

        out += when {
            c.showNotification != null && c.onEntryAdded != null ->
                "HUD entry: showNotification present (stale-sibling substitution); " +
                    "onEntryAdded also present as the missing-method fallback"
            c.showNotification != null -> "HUD entry: showNotification present"
            c.showNotification1 != null -> "HUD entry: BaseHeadsUpManager.showNotification 1-arg (A15)"
            c.onEntryAdded != null -> "HUD entry: onEntryAdded only (showNotification absent)"
            else -> "HUD entry: OFF (neither showNotification nor onEntryAdded)"
        }
        out += when {
            c.arrowCapable ->
                "HUD expand: arrow field + onClick resolved — 0 ms pinned path"
            c.fExpandClickListener != null && !c.arrowCapable ->
                "HUD expand: arrow field present, onClick unresolved — height/visible-type fallback only"
            c.getIntrinsicHeight != null || c.getPinnedHeadsUpHeight != null ->
                "HUD expand: no arrow — height/visible-type fallback"
            else -> "HUD expand: OFF (no arrow and no height fallback)"
        }
        out += if (c.onExpandClicked != null || c.onExpandClicked3 != null) {
            "HUD auto-dismiss: presenter.onExpandClicked suppression installable " +
                if (c.onExpandClicked == null) "(row,EntryAdapter,boolean)" else "(NotificationEntry,boolean)"
        } else {
            "HUD auto-dismiss: OFF (presenter.onExpandClicked missing)"
        }

        out += when {
            c.setGroupExpanded != null && c.fGroupExpansionManager != null ->
                "Group setter: GroupExpansionManagerImpl.setGroupExpanded"
            c.setGroupExpandedAdapter != null && c.fGroupExpansionManager != null ->
                "Group setter: setGroupExpanded(EntryAdapter,boolean)"
            c.setUserExpanded2 != null ->
                "Group setter: setUserExpanded fallback (group manager/setter missing)"
            else -> "Group setter: OFF (no group write)"
        }
        out += if (c.groupCapable) {
            "Group parents/children: capable"
        } else {
            "Group parents/children: OFF (isSummaryWithChildren/isGroupExpanded/setter incomplete)"
        }
        out += if (c.shadeSetExpanded != null) {
            "Shade-open session: NotificationStackScrollLayout.setIsExpanded present"
        } else {
            "Shade-open session: OFF (no setIsExpanded signal)"
        }
        out += if (c.collapseGroups != null) {
            "Shade-close session end: GroupExpansionManagerImpl.collapseGroups present"
        } else {
            "Shade-close session end: OFF (collapseGroups missing)"
        }
        out += if (c.selectLayout != null && c.fPrivateLayout != null) {
            "Group child layout repair: selectLayout + mPrivateLayout present"
        } else {
            "Group child layout repair: OFF (selectLayout/mPrivateLayout missing)"
        }
        out += if (c.getGroupSummary != null || c.fGroupSummary != null) {
            "Group summary identity: present"
        } else {
            "Group summary identity: OFF"
        }
        out += if (c.isChildInGroup != null) {
            "Group child detection: isChildInGroup present"
        } else {
            "Group child detection: OFF (isChildInGroup missing)"
        }
        out += if (c.sbnGroupKey != null && c.sbnNotification != null && c.sbnPostTime != null) {
            "Freshness/group key reads: SBN.getGroupKey/getNotification/getPostTime present"
        } else {
            "Freshness/group key reads: partial (some SBN reads missing)"
        }
        out += if (c.entryKeyAvailable && c.entrySbnAvailable) {
            "Entry identity: key=" + (c.entryGetKey != null || c.entryKeyField != null) +
                " sbn=" + (c.entryGetSbn != null || c.entrySbnField != null) +
                " adapter=" + (c.entryGetAdapter != null || c.fEntryAdapter != null)
        } else {
            "Entry identity: OFF (entryKey=${c.entryKeyAvailable} entrySbn=${c.entrySbnAvailable})"
        }
        out += "rootEntry=" + c.rootEntry.state.name + " (presence only; never read by this probe)"

        val hudEntry = c.showNotification != null || c.showNotification1 != null ||
            c.onEntryAdded != null
        val hudExpand = c.arrowCapable ||
            c.getIntrinsicHeight != null || c.getPinnedHeadsUpHeight != null
        val hudDismiss = c.onExpandClicked != null || c.onExpandClicked3 != null
        val groupWrite = c.setGroupExpanded != null || c.setGroupExpandedAdapter != null ||
            c.setUserExpanded2 != null
        val hudEntryFallback = c.showNotification == null && c.showNotification1 == null &&
            c.onEntryAdded != null
        val full = missing.isEmpty() && hudEntry && hudExpand && hudDismiss && groupWrite &&
            c.shadeSetExpanded != null && c.collapseGroups != null && !hudEntryFallback
        out += if (full) {
            "ENGINE PATH: full"
        } else {
            val reasons = ArrayList<String>()
            if (c.showNotification == null && c.showNotification1 == null && c.onEntryAdded != null) {
                reasons += "hud-entry=onEntryAdded"
            }
            if (!hudEntry) reasons += "hud-entry=missing"
            if (!hudExpand) reasons += "hud-expand=missing"
            if (!hudDismiss) reasons += "hud-dismiss=missing"
            if (!groupWrite) reasons += "group=missing"
            if (c.shadeSetExpanded == null) reasons += "shade-open=missing"
            if (c.collapseGroups == null) reasons += "shade-close=missing"
            "ENGINE PATH: fallback (" + reasons.joinToString(",") + ")"
        }
        return out
    }

    private fun cell(value: String): String =
        value.replace('|', '/').replace('\n', ' ').ifEmpty { "—" }

    /**
     * Child-first for vendor namespaces so the test-source AOSP stubs (`GroupEntry`) cannot shadow
     * the decoded vendor class. `android.*` stays parent-first so the row's `View` identity is the
     * same class the resolver asks for.
     */
    private class VendorClassLoader(
        urls: Array<URL>,
        parent: ClassLoader,
    ) : URLClassLoader(urls, parent) {

        override fun loadClass(name: String, resolve: Boolean): Class<*> {
            // One coarse lock is enough for a static probe and avoids the protected
            // `ClassLoader.getClassLoadingLock` that Kotlin cannot call on this target.
            synchronized(this) {
                var found = findLoadedClass(name)
                if (found == null && isVendor(name)) {
                    found = try {
                        findClass(name)
                    } catch (_: ClassNotFoundException) {
                        null
                    }
                }
                if (found == null) return super.loadClass(name, resolve)
                if (resolve) resolveClass(found)
                return found
            }
        }

        private fun isVendor(name: String): Boolean =
            VENDOR_PREFIXES.any { name.startsWith(it) }

        private companion object {
            val VENDOR_PREFIXES = listOf(
                "com.android.systemui.",
                "com.android.internal.",
                "com.oplus.",
                "com.miui.",
                "miui.",
                "com.sec.",
                "com.samsung.",
            )
        }
    }
}
