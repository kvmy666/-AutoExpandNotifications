package io.github.kvmy666.autoexpand

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.produceState
import java.util.concurrent.TimeUnit
import io.github.kvmy666.autoexpand.ui.components.AppCheck
import io.github.kvmy666.autoexpand.ui.components.AppDialog
import io.github.kvmy666.autoexpand.ui.components.AppPanel
import io.github.kvmy666.autoexpand.ui.components.AppRow
import io.github.kvmy666.autoexpand.ui.components.AppSnackbarHost
import io.github.kvmy666.autoexpand.ui.components.AppSnackbarState
import io.github.kvmy666.autoexpand.ui.components.AppText
import io.github.kvmy666.autoexpand.ui.components.AppTextField
import io.github.kvmy666.autoexpand.ui.components.AppTopBar
import io.github.kvmy666.autoexpand.ui.components.Chevron
import io.github.kvmy666.autoexpand.hook.notif.diag.DiagSnapshot
import io.github.kvmy666.autoexpand.report.ConsentGate
import io.github.kvmy666.autoexpand.report.ConsentState
import io.github.kvmy666.autoexpand.report.DiagClient
import io.github.kvmy666.autoexpand.report.DiagParser
import io.github.kvmy666.autoexpand.report.ModuleLivenessHint
import io.github.kvmy666.autoexpand.report.PrefsReportStore
import io.github.kvmy666.autoexpand.report.ReportController
import io.github.kvmy666.autoexpand.ui.report.ConsentDialog
import io.github.kvmy666.autoexpand.ui.report.ReportScreen
import io.github.kvmy666.autoexpand.ui.report.SystemHealth
import io.github.kvmy666.autoexpand.ui.report.systemBehaviourUi
import io.github.kvmy666.autoexpand.ui.report.toScreenState
import io.github.kvmy666.autoexpand.ui.theme.AppTheme
import io.github.kvmy666.autoexpand.ui.theme.ProvideAreaAccent

@Composable
internal fun SettingsScreen(prefs: SharedPreferences) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { AppSnackbarState() }
    val rebootMsg = stringResource(R.string.reboot_required)

    // ── Navigation state ──────────────────────────────────────────────────────
    var selectedFeature by remember { mutableStateOf<String?>(null) }

    // ── Report backend (R5 ReportController; R6 screen consumes its state) ────
    val reportController = remember(context) { ReportController(context) }
    val reportBackend by reportController.state.collectAsState()
    var reportConsent by remember { mutableStateOf(PrefsReportStore(context).load().consent) }
    var showConsentDialog by remember {
        mutableStateOf(ConsentGate.shouldShow(reportConsent))
    }

    // ── System behaviour (live DiagDump when SystemUI answers) ───────────────
    var diagSnapshot by remember { mutableStateOf<DiagSnapshot?>(null) }
    var diagUnavailable by remember { mutableStateOf<String?>(null) }
    var diagStale by remember { mutableStateOf<String?>(null) }
    var diagLoaded by remember { mutableStateOf(false) }

    LaunchedEffect(selectedFeature) {
        if (selectedFeature != "notifications" || diagLoaded) return@LaunchedEffect
        diagLoaded = true
        val cached = withContext(Dispatchers.IO) {
            DiagClient.lastDump(context)?.let { DiagParser.parse(it) }
        }
        if (cached?.snapshot != null) diagSnapshot = cached.snapshot
        val live = withContext(Dispatchers.IO) {
            DiagClient.request(context, timeoutMs = 2_000L)
        }
        val parsed = live.text?.let { DiagParser.parse(it) }
        if (parsed?.snapshot != null) {
            diagSnapshot = parsed.snapshot
            diagUnavailable = null
            diagStale = null
        } else if (diagSnapshot != null) {
            diagStale = live.error ?: parsed?.error ?: "unavailable"
        } else {
            diagUnavailable = live.error ?: parsed?.error ?: "unavailable"
        }
    }

    // ── What's New dialog ─────────────────────────────────────────────────────
    var showWhatsNew by remember { mutableStateOf(!prefs.getBoolean("whats_new_seen_3_3_5", false)) }
    var whatsNewDontShow by remember { mutableStateOf(false) }

    // ── Notifications state ───────────────────────────────────────────────────
    var shadeEnabled       by remember { mutableStateOf(prefs.getBoolean("expand_shade_enabled", true)) }
    var headsUpEnabled     by remember { mutableStateOf(prefs.getBoolean("expand_headsup_enabled", true)) }
    var disableHeadsupHooks by remember { mutableStateOf(prefs.getBoolean("disable_headsup_hooks_enabled", false)) }
    var lockscreenEnabled  by remember { mutableStateOf(prefs.getBoolean("expand_lockscreen_enabled", true)) }
    var groupParentsEnabled  by remember { mutableStateOf(prefs.getBoolean("expand_group_parents_enabled", true)) }
    var groupChildrenEnabled by remember { mutableStateOf(prefs.getBoolean("expand_group_children_enabled", false)) }
    var backHapticEnabled  by remember { mutableStateOf(prefs.getBoolean("disable_back_haptic_enabled", true)) }

    // ── System Behavior state ─────────────────────────────────────────────────
    var keepScreenOnEnabled by remember { mutableStateOf(prefs.getBoolean("keep_screen_on_enabled", false)) }
    // Default ON: the fix treats an absent pref as enabled (it repairs a broken OEM path),
    // so the switch has to show that state rather than a misleading "off".
    var systemColorFixEnabled by remember { mutableStateOf(prefs.getBoolean("system_color_fix_enabled", true)) }
    var globalSearchEnterEnabled by remember { mutableStateOf(prefs.getBoolean("global_search_enter_launch_enabled", false)) }
    var headsupPopupEnabled by remember { mutableStateOf(prefs.getBoolean("disable_headsup_popup_enabled", true)) }
    var excludedCount      by remember { mutableIntStateOf(prefs.getStringSet("excluded_apps", emptySet())?.size ?: 0) }
    var headsUpMaxLines    by remember { mutableStateOf(prefs.getString("headsup_max_lines", "5") ?: "5") }
    var maxLinesShade      by remember { mutableStateOf(prefs.getBoolean("max_lines_shade_enabled", true)) }

    // ── Screen Snapper state ──────────────────────────────────────────────────
    var snapperMethod        by remember { val v = prefs.getString("snapper_activation_method", "edge_button") ?: "edge_button"; mutableStateOf(if (v == "qs_tile") "edge_button" else v) }
    var snapperButtonSide    by remember { mutableStateOf(prefs.getString("snapper_button_side", "right") ?: "right") }
    var snapperDoubleTap     by remember { mutableStateOf(prefs.getBoolean("snapper_double_tap_dismiss", true)) }
    var snapperHistLimit     by remember { mutableStateOf(prefs.getString("snapper_history_limit", "50") ?: "50") }
    var snapperMasterEnabled   by remember { mutableStateOf(prefs.getBoolean("enable_snapper_entirely", true)) }

    // ── Status Bar Zones state ────────────────────────────────────────────────
    var zonesEnabled      by remember { mutableStateOf(prefs.getBoolean("zones_enabled", false)) }
    var zonesLeftPct      by remember { mutableIntStateOf(prefs.getInt("zones_left_width_pct",  25)) }
    var zonesRightPct     by remember { mutableIntStateOf(prefs.getInt("zones_right_width_pct", 25)) }
    var zonesPreviewActive by remember { mutableStateOf(false) }
    // 8 gesture→action strings (side_gesture_action)
    var zLSingle  by remember { mutableStateOf(prefs.getString("zones_left_single_tap_action",  "no_action") ?: "no_action") }
    var zLDouble  by remember { mutableStateOf(prefs.getString("zones_left_double_tap_action",  "no_action") ?: "no_action") }
    var zLTriple  by remember { mutableStateOf(prefs.getString("zones_left_triple_tap_action",  "no_action") ?: "no_action") }
    var zLLong    by remember { mutableStateOf(prefs.getString("zones_left_long_press_action",   "no_action") ?: "no_action") }
    var zRSingle  by remember { mutableStateOf(prefs.getString("zones_right_single_tap_action", "no_action") ?: "no_action") }
    var zRDouble  by remember { mutableStateOf(prefs.getString("zones_right_double_tap_action", "no_action") ?: "no_action") }
    var zRTriple  by remember { mutableStateOf(prefs.getString("zones_right_triple_tap_action", "no_action") ?: "no_action") }
    var zRLong    by remember { mutableStateOf(prefs.getString("zones_right_long_press_action",  "no_action") ?: "no_action") }
    var zLAppPkg  by remember { mutableStateOf(prefs.getString("zones_left_open_app_pkg",   "") ?: "") }
    var zRAppPkg  by remember { mutableStateOf(prefs.getString("zones_right_open_app_pkg",  "") ?: "") }
    // Per-gesture shortcut bindings ("pkg::id" or "")
    var zLSingleShortcut by remember { mutableStateOf(prefs.getString("zones_left_single_tap_shortcut",  "") ?: "") }
    var zLDoubleShortcut by remember { mutableStateOf(prefs.getString("zones_left_double_tap_shortcut",  "") ?: "") }
    var zLTripleShortcut by remember { mutableStateOf(prefs.getString("zones_left_triple_tap_shortcut",  "") ?: "") }
    var zLLongShortcut   by remember { mutableStateOf(prefs.getString("zones_left_long_press_shortcut",  "") ?: "") }
    var zRSingleShortcut by remember { mutableStateOf(prefs.getString("zones_right_single_tap_shortcut", "") ?: "") }
    var zRDoubleShortcut by remember { mutableStateOf(prefs.getString("zones_right_double_tap_shortcut", "") ?: "") }
    var zRTripleShortcut by remember { mutableStateOf(prefs.getString("zones_right_triple_tap_shortcut", "") ?: "") }
    var zRLongShortcut   by remember { mutableStateOf(prefs.getString("zones_right_long_press_shortcut", "") ?: "") }

    // ── Keyboard Enhancer state ───────────────────────────────────────────────
    var kbEnhancerEnabled   by remember { mutableStateOf(prefs.getBoolean("keyboard_enhancer_enabled", true)) }
    var toolbarMultiplier   by remember { mutableFloatStateOf(prefs.getString("toolbar_height_multiplier", "1.0")?.toFloatOrNull() ?: 1.0f) }
    var buttonMultiplier    by remember { mutableFloatStateOf(prefs.getString("toolbar_button_multiplier", "1.0")?.toFloatOrNull() ?: 1.0f) }
    var shortcut1           by remember { mutableStateOf(prefs.getString("shortcut_text_1", "") ?: "") }
    var shortcut2           by remember { mutableStateOf(prefs.getString("shortcut_text_2", "") ?: "") }
    var clipboardMaxEntries by remember { mutableStateOf(prefs.getString("clipboard_max_entries", "500") ?: "500") }
    var btnClipboardEnabled by remember { mutableStateOf(prefs.getBoolean("btn_clipboard_enabled", true)) }
    var btnPasteEnabled     by remember { mutableStateOf(prefs.getBoolean("btn_paste_enabled", true)) }
    var btnSelectAllEnabled by remember { mutableStateOf(prefs.getBoolean("btn_selectall_enabled", true)) }
    var btnCursorEnabled    by remember { mutableStateOf(prefs.getBoolean("btn_cursor_enabled", false)) }   // A3: OFF by default
    var btnTrackpadEnabled  by remember { mutableStateOf(prefs.getBoolean("btn_trackpad_enabled", true)) }  // A4: ON by default
    var trackpadHaptics     by remember { mutableStateOf(prefs.getBoolean("trackpad_haptics_enabled", true)) } // A2
    var btnSelectMode       by remember { mutableStateOf(prefs.getBoolean("btn_selectmode_enabled", true)) }
    var vibStrength         by remember { mutableIntStateOf(prefs.getString("vibration_strength", "100")?.toIntOrNull() ?: 100) }
    var clipFullText        by remember { mutableStateOf(prefs.getBoolean("clip_full_text_enabled", true)) }    // A1
    var clipImages          by remember { mutableStateOf(prefs.getBoolean("clip_images_enabled", false)) }
    var clipImgMaxEntries   by remember { mutableStateOf(prefs.getString("clip_img_max_entries", "50") ?: "50") }
    var clipImgMaxMb        by remember { mutableStateOf(prefs.getString("clip_img_max_mb", "100") ?: "100") }
    var shotCapture         by remember { mutableStateOf(prefs.getBoolean("shot_capture_enabled", false)) }
    var shotToClipboard     by remember { mutableStateOf(prefs.getBoolean("shot_to_clipboard_enabled", false)) }
    var btnShortcutEnabled  by remember { mutableStateOf(prefs.getBoolean("btn_shortcut_enabled", true)) }
    // ── Undo (B2/B3/B4) ──
    val hasAccelerometer = remember {
        (context.getSystemService(Context.SENSOR_SERVICE) as? android.hardware.SensorManager)
            ?.getDefaultSensor(android.hardware.Sensor.TYPE_ACCELEROMETER) != null
    }
    var undoEnabled       by remember { mutableStateOf(prefs.getBoolean("undo_enabled", true)) }
    var undoButtonEnabled by remember { mutableStateOf(prefs.getBoolean("undo_button_enabled", false)) }
    var shakeUndoEnabled  by remember { mutableStateOf(prefs.getBoolean("shake_undo_enabled", true) && hasAccelerometer) }
    var shakeSensitivity  by remember { mutableFloatStateOf(prefs.getString("shake_sensitivity", "1.0")?.toFloatOrNull() ?: 1.0f) }

    // ── Root detection ────────────────────────────────────────────────────────
    val rootAvailable by produceState(initialValue = true) {
        value = withContext(Dispatchers.IO) {
            try {
                val p = Runtime.getRuntime().exec(arrayOf("su", "-c", "id"))
                val out = p.inputStream.bufferedReader().readText()
                p.waitFor(3, TimeUnit.SECONDS)
                p.destroy()
                out.contains("uid=0")
            } catch (_: Throwable) { false }
        }
    }

    // Module-active state. Seeded synchronously from the heartbeat so the card paints correctly on
    // the common path, then confirmed by a direct ping to the SystemUI hook — which also covers
    // ROMs where the Settings.Global heartbeat cannot be written (Pixel / One UI). Re-checked on
    // every resume so a module that wasn't reporting at first launch self-heals.
    var isActive by remember { mutableStateOf(MainActivity.isModuleActive(context)) }
    var inactiveAfterBoot by remember { mutableStateOf(ModuleLivenessHint.shouldShow(context)) }

    LaunchedEffect(Unit) {
        val active = MainActivity.probeModuleActive(context)
        isActive = active
        inactiveAfterBoot = !active && ModuleLivenessHint.shouldShow(context)
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                excludedCount = prefs.getStringSet("excluded_apps", emptySet())?.size ?: 0
                scope.launch {
                    val active = MainActivity.probeModuleActive(context)
                    isActive = active
                    inactiveAfterBoot = !active && ModuleLivenessHint.shouldShow(context)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun onToggle(key: String, value: Boolean) {
        prefs.edit().putBoolean(key, value).apply()
        MainActivity.makePrefsWorldReadable(context)
        MainActivity.broadcastPref(context, key, if (value) "1" else "0")
        scope.launch { snackbar.show(rebootMsg) }
    }

    fun onStringPref(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
        MainActivity.makePrefsWorldReadable(context)
        MainActivity.broadcastPref(context, key, value)
    }

    BackHandler(enabled = selectedFeature != null) { selectedFeature = null }

    if (showWhatsNew) {
        AppDialog(
            title = stringResource(R.string.whats_new_title),
            onDismiss = {
                if (whatsNewDontShow) prefs.edit().putBoolean("whats_new_seen_3_3_5", true).apply()
                showWhatsNew = false
            },
            dismissLabel = stringResource(R.string.whats_new_got_it),
            body = null
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                AppText(stringResource(R.string.whats_new_line_1))
                AppText(stringResource(R.string.whats_new_line_2))
                AppText(stringResource(R.string.whats_new_line_3))
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppCheck(checked = whatsNewDontShow, onCheckedChange = { whatsNewDontShow = it })
                    AppText(
                        stringResource(R.string.whats_new_dont_show),
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
            }
        }
    }

    if (showConsentDialog) {
        ConsentDialog(onAnswer = { allow ->
            reportController.setConsent(allow)
            reportConsent = if (allow) ConsentState.YES else ConsentState.NO
            showConsentDialog = false
        })
    }

    if (selectedFeature == "report") {
        // Report has its own AppScreen bar, so it takes the whole window.
        val screenState = reportBackend.toScreenState()
        ProvideAreaAccent(AppTheme.colors.accentReport) {
            ReportScreen(
                state = screenState,
                onConsentChange = {
                    reportController.setConsent(it)
                    reportConsent = if (it) ConsentState.YES else ConsentState.NO
                },
                onRunSelfTest = { reportController.runSelfTest() },
                onSend = { reportController.sendReport() },
                onCopyTicket = {
                    val ticket = screenState.ticketId
                    if (ticket != null) {
                        val clipboard =
                            context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        clipboard?.setPrimaryClip(ClipData.newPlainText("report number", ticket))
                        snackbar.show(context.getString(R.string.report_ticket_copied))
                    }
                },
                onBack = { selectedFeature = null }
            )
        }
    } else {
        Box(Modifier.fillMaxSize().background(AppTheme.colors.bg)) {
            Column(
                Modifier
                    .fillMaxSize()
                    .then(if (selectedFeature != null) Modifier.statusBarsPadding() else Modifier)
            ) {
                if (selectedFeature != null) {
                    AppTopBar(
                        title = when (selectedFeature) {
                            "notifications" -> stringResource(R.string.home_notifications_title)
                            "keyboard"      -> stringResource(R.string.home_keyboard_title)
                            "snapper"       -> stringResource(R.string.home_snapper_title)
                            "guide"         -> stringResource(R.string.home_section_help)
                            "zones"         -> stringResource(R.string.home_zones_title)
                            "system"        -> stringResource(R.string.home_system_title)
                            "testing"       -> stringResource(R.string.home_testing_title)
                            "report"        -> stringResource(R.string.report_title)
                            else            -> stringResource(R.string.app_name)
                        },
                        onBack = { selectedFeature = null }
                    )
                }
                Crossfade(
                    targetState = selectedFeature,
                    modifier = Modifier.weight(1f),
                    animationSpec = tween(260),
                    label = "screen"
                ) { feature ->
                    if (feature == null) {
                        HomeScreen(
                            isActive             = isActive,
                            inactiveAfterBoot    = inactiveAfterBoot,
                            rootAvailable        = rootAvailable,
                            shadeEnabled         = shadeEnabled,
                            snapperMasterEnabled = snapperMasterEnabled,
                            zonesEnabled         = zonesEnabled,
                            kbEnhancerEnabled    = kbEnhancerEnabled,
                            systemBehaviorEnabled = keepScreenOnEnabled || backHapticEnabled || globalSearchEnterEnabled,
                            modifier             = Modifier,
                            onNavigate           = { selectedFeature = it }
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                val screenAccent = when (feature) {
                    "notifications" -> AppTheme.colors.accentNotifications
                    "keyboard"      -> AppTheme.colors.accentKeyboard
                    "snapper"       -> AppTheme.colors.accentScreenshots
                    "zones"         -> AppTheme.colors.accentZones
                    "system"        -> AppTheme.colors.accentSystem
                    "report"        -> AppTheme.colors.accentReport
                    "guide"         -> AppTheme.colors.accentGuide
                    "testing"       -> AppTheme.colors.accentGuide
                    else            -> AppTheme.colors.ink
                }
                ProvideAreaAccent(screenAccent) {
                when (feature) {

                    // ── Notifications ─────────────────────────────────────────────
                    "notifications" -> {
                        // ── Auto-expand ──
                        SettingsCard {
                            SectionLabel(
                                stringResource(R.string.notif_section_auto),
                                icon = "bell.json",
                            )
                            ToggleRow(
                                title = stringResource(R.string.expand_shade_title),
                                description = stringResource(R.string.expand_shade_desc),
                                checked = shadeEnabled,
                                onCheckedChange = { shadeEnabled = it; onToggle("expand_shade_enabled", it) }
                            )
                            ToggleRow(
                                title = stringResource(R.string.expand_headsup_title),
                                description = stringResource(R.string.expand_headsup_desc),
                                checked = headsUpEnabled,
                                onCheckedChange = { headsUpEnabled = it; onToggle("expand_headsup_enabled", it) }
                            )
                            AppTextField(
                                value         = headsUpMaxLines,
                                onValueChange = { v ->
                                    headsUpMaxLines = v.filter { it.isDigit() }
                                    prefs.edit().putString("headsup_max_lines", headsUpMaxLines).apply()
                                    MainActivity.makePrefsWorldReadable(context)
                                },
                                label         = stringResource(R.string.headsup_max_lines_title),
                                supporting    = stringResource(R.string.headsup_max_lines_desc),
                                modifier      = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                                keyboardType  = KeyboardType.Number,
                                singleLine    = true
                            )
                            ToggleRow(
                                title = stringResource(R.string.notif_limit_lines_title),
                                description = stringResource(R.string.notif_limit_lines_desc),
                                checked = maxLinesShade,
                                onCheckedChange = { maxLinesShade = it; onToggle("max_lines_shade_enabled", it) }
                            )
                            ToggleRow(
                                title = stringResource(R.string.expand_lockscreen_title),
                                description = stringResource(R.string.expand_lockscreen_desc),
                                checked = lockscreenEnabled,
                                onCheckedChange = { lockscreenEnabled = it; onToggle("expand_lockscreen_enabled", it) }
                            )
                        }

                        // ── Grouped notifications ──
                        SettingsCard {
                            SectionLabel(stringResource(R.string.notif_section_groups))
                            ToggleRow(
                                title = stringResource(R.string.expand_group_parents_title),
                                description = stringResource(R.string.expand_group_parents_desc),
                                checked = groupParentsEnabled,
                                onCheckedChange = { groupParentsEnabled = it; onToggle("expand_group_parents_enabled", it) }
                            )
                            ToggleRow(
                                title = stringResource(R.string.expand_group_children_title),
                                description = stringResource(R.string.expand_group_children_desc),
                                checked = groupChildrenEnabled,
                                onCheckedChange = { groupChildrenEnabled = it; onToggle("expand_group_children_enabled", it) }
                            )
                        }

                        // ── Behavior ──
                        SettingsCard {
                            SectionLabel(stringResource(R.string.notif_section_popups))
                            ToggleRow(
                                title = stringResource(R.string.disable_headsup_popup_title),
                                description = stringResource(R.string.disable_headsup_popup_desc),
                                checked = headsupPopupEnabled,
                                onCheckedChange = { headsupPopupEnabled = it; onToggle("disable_headsup_popup_enabled", it) }
                            )
                        }

                        // ── Advanced (master kill-switch, set apart so it isn't toggled by mistake) ──
                        SettingsCard {
                            SectionLabel(stringResource(R.string.notif_section_advanced), color = AppTheme.colors.ink)
                            ToggleRow(
                                title = stringResource(R.string.disable_headsup_hooks_title),
                                description = stringResource(R.string.disable_headsup_hooks_desc),
                                checked = disableHeadsupHooks,
                                onCheckedChange = { disableHeadsupHooks = it; onToggle("disable_headsup_hooks_enabled", it) }
                            )
                        }

                        // ── System behaviour (live DiagDump, static fallback) ──
                        val behaviour = systemBehaviourUi(diagSnapshot, diagUnavailable, diagStale)
                        AppPanel {
                            SectionLabel(stringResource(R.string.notif_section_health))
                            AppText(
                                behaviour.headline,
                                style = AppTheme.type.bodySmall,
                                color = AppTheme.colors.muted,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                            )
                            behaviour.note?.let { note ->
                                AppText(
                                    note,
                                    style = AppTheme.type.bodySmall,
                                    color = AppTheme.colors.muted,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                                )
                            }
                            behaviour.rows.forEach { row ->
                                AppRow(
                                    title = row.title,
                                    description = row.description,
                                    trailing = {
                                        AppText(
                                            row.status,
                                            style = AppTheme.type.label,
                                            color = when (row.health) {
                                                SystemHealth.WORKING -> AppTheme.colors.statusWorking
                                                SystemHealth.PARTIAL -> AppTheme.colors.statusAttention
                                                SystemHealth.OFF -> AppTheme.colors.statusError
                                                SystemHealth.UNKNOWN -> AppTheme.colors.muted
                                            }
                                        )
                                    }
                                )
                            }
                        }

                        AppPanel {
                            AppRow(
                                title = stringResource(R.string.excluded_apps_title),
                                description = if (excludedCount == 0)
                                    stringResource(R.string.excluded_apps_desc_none)
                                else
                                    pluralStringResource(
                                        R.plurals.excluded_apps_desc_count,
                                        excludedCount,
                                        excludedCount,
                                    ),
                                trailing = { Chevron() },
                                onClick = { context.startActivity(Intent(context, AppListActivity::class.java)) }
                            )
                        }

                    }

                    // ── System Behavior ───────────────────────────────────────────
                    "system" -> {
                        // ── Gestures ──
                        SettingsCard {
                            SectionLabel(
                                stringResource(R.string.sys_section_swipe),
                                icon = "sliders.json",
                            )
                            ToggleRow(
                                title = stringResource(R.string.disable_back_haptic_title),
                                description = stringResource(R.string.disable_back_haptic_desc),
                                checked = backHapticEnabled,
                                onCheckedChange = { backHapticEnabled = it; onToggle("disable_back_haptic_enabled", it) }
                            )
                        }

                        // ── Display ──
                        SettingsCard {
                            SectionLabel(stringResource(R.string.sys_section_screen))
                            ToggleRow(
                                title = stringResource(R.string.keep_screen_on_title),
                                description = stringResource(R.string.keep_screen_on_desc),
                                checked = keepScreenOnEnabled,
                                onCheckedChange = { keepScreenOnEnabled = it; onToggle("keep_screen_on_enabled", it) }
                            )
                            AppText(
                                text = stringResource(R.string.keep_screen_on_warning),
                                style = AppTheme.type.bodySmall,
                                color = AppTheme.colors.muted,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                            )
                        }

                        // ── Colors (OxygenOS custom color fix) ──
                        SettingsCard {
                            SectionLabel(stringResource(R.string.sys_section_colours))
                            ToggleRow(
                                title = stringResource(R.string.system_color_fix_title),
                                description = stringResource(R.string.system_color_fix_desc),
                                checked = systemColorFixEnabled,
                                onCheckedChange = { systemColorFixEnabled = it; onToggle("system_color_fix_enabled", it) }
                            )
                        }

                        // ── Global Search ──
                        SettingsCard {
                            SectionLabel(stringResource(R.string.sys_section_search))
                            ToggleRow(
                                title = stringResource(R.string.global_search_enter_title),
                                description = stringResource(R.string.global_search_enter_desc),
                                checked = globalSearchEnterEnabled,
                                onCheckedChange = { globalSearchEnterEnabled = it; onToggle("global_search_enter_launch_enabled", it) }
                            )
                        }

                        // ── Privacy ──
                        SettingsCard {
                            SectionLabel(stringResource(R.string.sys_section_reports))
                            ToggleRow(
                                title = stringResource(R.string.system_reports_title),
                                description = stringResource(R.string.system_reports_desc),
                                checked = reportBackend.consent,
                                onCheckedChange = { allow ->
                                    reportController.setConsent(allow)
                                    reportConsent = if (allow) ConsentState.YES else ConsentState.NO
                                }
                            )
                        }
                    }

                    // ── Keyboard Enhancer ─────────────────────────────────────────
                    "keyboard" -> {
                        // ── Master switch ──
                        SettingsCard {
                            SectionLabel(
                                stringResource(R.string.keyboard_section_master),
                                color = AppTheme.colors.ink,
                                icon = "keyboard.json",
                            )
                            ToggleRow(
                                title = stringResource(R.string.keyboard_enhancer_enabled_title),
                                description = stringResource(R.string.keyboard_enhancer_enabled_desc),
                                checked = kbEnhancerEnabled,
                                onCheckedChange = { kbEnhancerEnabled = it; onToggle("keyboard_enhancer_enabled", it) }
                            )
                        }

                        // ── Toolbar size ──
                        SettingsCard {
                            SectionLabel(stringResource(R.string.keyboard_section_size))
                            // Height & button-size steppers: scale = 2^(step/10), 0 = default.
                            StepperRow(
                                title = stringResource(R.string.keyboard_toolbar_height_title),
                                description = stringResource(R.string.keyboard_toolbar_height_desc),
                                multiplier = toolbarMultiplier,
                                onMultiplierChange = { scale ->
                                    toolbarMultiplier = scale
                                    onStringPref("toolbar_height_multiplier", scale.toString())
                                }
                            )
                            StepperRow(
                                title = stringResource(R.string.keyboard_button_size_title),
                                description = stringResource(R.string.keyboard_button_size_desc),
                                multiplier = buttonMultiplier,
                                onMultiplierChange = { scale ->
                                    buttonMultiplier = scale
                                    onStringPref("toolbar_button_multiplier", scale.toString())
                                }
                            )
                        }

                        // ── Toolbar buttons ──
                        SettingsCard {
                            SectionLabel(stringResource(R.string.keyboard_buttons_title))
                            ToggleRow(
                                title = stringResource(R.string.btn_clipboard_title),
                                description = stringResource(R.string.btn_clipboard_desc),
                                checked = btnClipboardEnabled,
                                onCheckedChange = { btnClipboardEnabled = it; onToggle("btn_clipboard_enabled", it) }
                            )
                            ToggleRow(
                                title = stringResource(R.string.keyboard_full_text_title),
                                description = stringResource(R.string.keyboard_full_text_desc),
                                checked = clipFullText,
                                onCheckedChange = { clipFullText = it; onToggle("clip_full_text_enabled", it) }
                            )
                            ToggleRow(
                                title = stringResource(R.string.keyboard_images_title),
                                description = stringResource(R.string.keyboard_images_desc),
                                checked = clipImages,
                                onCheckedChange = { clipImages = it; onToggle("clip_images_enabled", it) }
                            )
                            AnimatedVisibility(visible = clipImages) {
                                Column {
                                    ChoiceRow(
                                        title = stringResource(R.string.keyboard_images_count_title),
                                        options = listOf("20", "50", "100"),
                                        selected = clipImgMaxEntries,
                                        onSelect = {
                                            clipImgMaxEntries = it
                                            onStringPref("clip_img_max_entries", it)
                                        }
                                    )
                                    ChoiceRow(
                                        title = stringResource(R.string.keyboard_images_mb_title),
                                        options = listOf("25", "50", "100", "200"),
                                        suffix = " MB",
                                        selected = clipImgMaxMb,
                                        onSelect = {
                                            clipImgMaxMb = it
                                            onStringPref("clip_img_max_mb", it)
                                        }
                                    )
                                    AppText(
                                        stringResource(R.string.keyboard_images_note),
                                        style = AppTheme.type.bodySmall,
                                        color = AppTheme.colors.muted,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                    )
                                }
                            }
                            ToggleRow(
                                title = stringResource(R.string.keyboard_screenshot_title),
                                description = stringResource(R.string.keyboard_screenshot_desc),
                                checked = shotCapture,
                                onCheckedChange = { shotCapture = it; onToggle("shot_capture_enabled", it) }
                            )
                            AnimatedVisibility(visible = shotCapture) {
                                Column {
                                    ToggleRow(
                                        title = stringResource(R.string.keyboard_screenshot_copy_title),
                                        description = stringResource(R.string.keyboard_screenshot_copy_desc),
                                        checked = shotToClipboard,
                                        onCheckedChange = {
                                            shotToClipboard = it; onToggle("shot_to_clipboard_enabled", it)
                                        }
                                    )
                                    AppText(
                                        stringResource(R.string.keyboard_screenshot_note),
                                        style = AppTheme.type.bodySmall,
                                        color = AppTheme.colors.muted,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                    )
                                }
                            }
                            AnimatedVisibility(visible = btnClipboardEnabled) {
                                AppTextField(
                                    value = clipboardMaxEntries,
                                    onValueChange = {
                                        clipboardMaxEntries = it.filter { c -> c.isDigit() }
                                        onStringPref("clipboard_max_entries", clipboardMaxEntries)
                                    },
                                    label = stringResource(R.string.keyboard_clipboard_max_title),
                                    supporting = stringResource(R.string.keyboard_clipboard_max_desc),
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).padding(bottom = 8.dp),
                                    keyboardType = KeyboardType.Number,
                                    singleLine = true
                                )
                            }
                            ToggleRow(
                                title = stringResource(R.string.keyboard_paste_title),
                                description = stringResource(R.string.keyboard_paste_desc),
                                checked = btnPasteEnabled,
                                onCheckedChange = { btnPasteEnabled = it; onToggle("btn_paste_enabled", it) }
                            )
                            ToggleRow(
                                title = stringResource(R.string.btn_selectall_title),
                                description = stringResource(R.string.btn_selectall_desc),
                                checked = btnSelectAllEnabled,
                                onCheckedChange = { btnSelectAllEnabled = it; onToggle("btn_selectall_enabled", it) }
                            )
                            ToggleRow(
                                title = stringResource(R.string.btn_cursor_title),
                                description = stringResource(R.string.btn_cursor_desc),
                                checked = btnCursorEnabled,
                                onCheckedChange = { btnCursorEnabled = it; onToggle("btn_cursor_enabled", it) }
                            )
                            ToggleRow(
                                title = stringResource(R.string.keyboard_trackpad_title),
                                description = stringResource(R.string.keyboard_trackpad_desc),
                                checked = btnTrackpadEnabled,
                                onCheckedChange = { btnTrackpadEnabled = it; onToggle("btn_trackpad_enabled", it) }
                            )
                            AnimatedVisibility(visible = btnTrackpadEnabled) {
                              Column {
                                ToggleRow(
                                    title = stringResource(R.string.keyboard_stick_haptics_title),
                                    description = stringResource(R.string.keyboard_stick_haptics_desc),
                                    checked = trackpadHaptics,
                                    onCheckedChange = { trackpadHaptics = it; onToggle("trackpad_haptics_enabled", it) }
                                )
                                ToggleRow(
                                    title = stringResource(R.string.btn_selectmode_title),
                                    description = stringResource(R.string.btn_selectmode_desc),
                                    checked = btnSelectMode,
                                    onCheckedChange = { btnSelectMode = it; onToggle("btn_selectmode_enabled", it) }
                                )
                              }
                            }
                            ToggleRow(
                                title = stringResource(R.string.btn_shortcut_title),
                                description = stringResource(R.string.btn_shortcut_desc),
                                checked = btnShortcutEnabled,
                                onCheckedChange = { btnShortcutEnabled = it; onToggle("btn_shortcut_enabled", it) }
                            )
                            AnimatedVisibility(visible = btnShortcutEnabled) {
                              Column {
                                AppTextField(
                                    value = shortcut1,
                                    onValueChange = { shortcut1 = it; onStringPref("shortcut_text_1", it) },
                                    label = stringResource(R.string.keyboard_shortcut1_title),
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                                    singleLine = false,
                                    maxLines = 3
                                )
                                AppTextField(
                                    value = shortcut2,
                                    onValueChange = { shortcut2 = it; onStringPref("shortcut_text_2", it) },
                                    label = stringResource(R.string.keyboard_shortcut2_title),
                                    supporting = stringResource(R.string.keyboard_shortcut2_desc),
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                                    singleLine = false,
                                    maxLines = 3
                                )
                              }
                            }
                        }

                        // ── Haptics (global: trackpad ticks + shake-undo confirm) ──
                        SettingsCard {
                            SectionLabel(stringResource(R.string.keyboard_section_haptics))
                            LabeledSlider(
                                label = if (vibStrength == 0) {
                                    stringResource(R.string.keyboard_vibration_off)
                                } else {
                                    stringResource(R.string.keyboard_vibration_value, vibStrength)
                                },
                                description = stringResource(R.string.keyboard_vibration_desc),
                                value = vibStrength.toFloat(),
                                valueRange = 0f..100f,
                                steps = 19,
                                onValueChange = { vibStrength = it.toInt().coerceIn(0, 100) },
                                onValueChangeFinished = { onStringPref("vibration_strength", vibStrength.toString()) }
                            )
                        }

                        // ── Undo ──
                        SettingsCard {
                            SectionLabel(stringResource(R.string.keyboard_section_undo))
                            ToggleRow(
                                title = stringResource(R.string.keyboard_undo_title),
                                description = stringResource(R.string.keyboard_undo_desc),
                                checked = undoEnabled,
                                onCheckedChange = { undoEnabled = it; onToggle("undo_enabled", it) }
                            )
                            if (undoEnabled) {
                                ToggleRow(
                                    title = stringResource(R.string.keyboard_undo_button_title),
                                    description = stringResource(R.string.keyboard_undo_button_desc),
                                    checked = undoButtonEnabled,
                                    onCheckedChange = { undoButtonEnabled = it; onToggle("undo_button_enabled", it) }
                                )
                                if (hasAccelerometer) {
                                    ToggleRow(
                                        title = stringResource(R.string.keyboard_shake_title),
                                        description = stringResource(R.string.keyboard_shake_desc),
                                        checked = shakeUndoEnabled,
                                        onCheckedChange = { shakeUndoEnabled = it; onToggle("shake_undo_enabled", it) }
                                    )
                                    if (shakeUndoEnabled) {
                                        LabeledSlider(
                                            label = stringResource(
                                                R.string.keyboard_shake_strength,
                                                "%.1f".format(shakeSensitivity),
                                            ),
                                            description = stringResource(R.string.keyboard_shake_strength_desc),
                                            value = shakeSensitivity,
                                            valueRange = 0.1f..2.0f,
                                            steps = 18,
                                            onValueChange = { shakeSensitivity = (Math.round(it * 10f) / 10f).coerceIn(0.1f, 2.0f) },
                                            onValueChangeFinished = { onStringPref("shake_sensitivity", shakeSensitivity.toString()) }
                                        )
                                    }
                                } else {
                                    ToggleRow(
                                        title = stringResource(R.string.keyboard_shake_title),
                                        description = stringResource(R.string.keyboard_shake_unavailable_desc),
                                        checked = false,
                                        onCheckedChange = { }
                                    )
                                }
                            }
                        }
                    }

                    // ── Screen Snapper ────────────────────────────────────────────
                    "snapper" -> {
                        SnapperSettingsCard(
                            snapperMasterEnabled = snapperMasterEnabled,
                            snapperMethod        = snapperMethod,
                            snapperButtonSide    = snapperButtonSide,
                            snapperDoubleTap     = snapperDoubleTap,
                            snapperHistLimit     = snapperHistLimit,
                            onMasterEnabledChange = { v ->
                                snapperMasterEnabled = v
                                prefs.edit().putBoolean("enable_snapper_entirely", v).apply()
                                MainActivity.makePrefsWorldReadable(context)
                                MainActivity.broadcastPref(context, "enable_snapper_entirely", if (v) "1" else "0")
                                if (!v) {
                                    // Tell the running service to tear down the edge button. It then
                                    // stops itself via stopSelfIfIdle(). Do NOT call stopService()
                                    // right after startForegroundService() — that races the service's
                                    // own startForeground() call and crashes with
                                    // ForegroundServiceDidNotStartInTimeException.
                                    val svc = Intent(context, SnapperService::class.java)
                                    svc.action = SnapperService.ACTION_HIDE_EDGE_BUTTON
                                    try { context.startForegroundService(svc) } catch (_: Throwable) {}
                                }
                            },
                            onMethodChange    = { method ->
                                snapperMethod = method
                                val edgeOn = method == "edge_button" || method == "both"
                                prefs.edit()
                                    .putString("snapper_activation_method", method)
                                    .apply()
                                MainActivity.makePrefsWorldReadable(context)
                                val svc = Intent(context, SnapperService::class.java)
                                svc.action = if (edgeOn) SnapperService.ACTION_SHOW_EDGE_BUTTON
                                             else        SnapperService.ACTION_HIDE_EDGE_BUTTON
                                context.startForegroundService(svc)
                            },
                            onSideChange      = { side ->
                                snapperButtonSide = side
                                prefs.edit().putString("snapper_button_side", side).apply()
                                if (snapperMethod == "edge_button" || snapperMethod == "both") {
                                    val svc = Intent(context, SnapperService::class.java)
                                    svc.action = SnapperService.ACTION_HIDE_EDGE_BUTTON
                                    context.startForegroundService(svc)
                                    val svc2 = Intent(context, SnapperService::class.java)
                                    svc2.action = SnapperService.ACTION_SHOW_EDGE_BUTTON
                                    context.startForegroundService(svc2)
                                }
                            },
                            onDoubleTapChange = { dt ->
                                snapperDoubleTap = dt
                                prefs.edit().putBoolean("snapper_double_tap_dismiss", dt).apply()
                            },
                            onHistLimitChange = { lim ->
                                snapperHistLimit = lim.filter { it.isDigit() }
                                prefs.edit().putString("snapper_history_limit", snapperHistLimit).apply()
                            }
                        )
                    }

                    // ── Guide ──────────────────────────────────────────────────────
                    "guide" -> { GuideScreen() }

                    // ── Testing (debug builds only) ────────────────────────────────
                    "testing" -> { TestingScreen(prefs) { k, v -> onToggle(k, v) } }

                    // ── Status Bar Zones ───────────────────────────────────────────
                    "zones" -> {
                        ZonesTab(
                            prefs           = prefs,
                            zonesEnabled    = zonesEnabled,
                            zonesPreviewActive = zonesPreviewActive,
                            zonesLeftPct    = zonesLeftPct,
                            zonesRightPct   = zonesRightPct,
                            zLSingle = zLSingle, zLDouble = zLDouble,
                            zLTriple = zLTriple, zLLong   = zLLong,
                            zRSingle = zRSingle, zRDouble = zRDouble,
                            zRTriple = zRTriple, zRLong   = zRLong,
                            zLAppPkg = zLAppPkg, zRAppPkg = zRAppPkg,
                            zLShortcuts = mapOf(
                                "single_tap_action" to zLSingleShortcut,
                                "double_tap_action" to zLDoubleShortcut,
                                "triple_tap_action" to zLTripleShortcut,
                                "long_press_action" to zLLongShortcut,
                            ),
                            zRShortcuts = mapOf(
                                "single_tap_action" to zRSingleShortcut,
                                "double_tap_action" to zRDoubleShortcut,
                                "triple_tap_action" to zRTripleShortcut,
                                "long_press_action" to zRLongShortcut,
                            ),
                            onEnabledChange = { v ->
                                zonesEnabled = v
                                prefs.edit().putBoolean("zones_enabled", v).apply()
                                MainActivity.makePrefsWorldReadable(context)
                                MainActivity.broadcastPref(context, "zones_enabled", if (v) "1" else "0")
                                val svc = Intent(context, StatusBarZonesService::class.java)
                                svc.action = if (v) StatusBarZonesService.ACTION_START
                                             else   StatusBarZonesService.ACTION_STOP
                                context.startForegroundService(svc)
                            },
                            onPreviewActiveChange = { zonesPreviewActive = it },
                            onLeftPctChange  = { v ->
                                zonesLeftPct = v
                                prefs.edit().putInt("zones_left_width_pct", v).apply()
                                MainActivity.makePrefsWorldReadable(context)
                            },
                            onRightPctChange = { v ->
                                zonesRightPct = v
                                prefs.edit().putInt("zones_right_width_pct", v).apply()
                                MainActivity.makePrefsWorldReadable(context)
                            },
                            onPreviewDone = {
                                zonesPreviewActive = false
                                MainActivity.broadcastPref(context, "zones_left_width_pct",  zonesLeftPct.toString())
                                MainActivity.broadcastPref(context, "zones_right_width_pct", zonesRightPct.toString())
                                MainActivity.writePrefsFile(context)
                            },
                            onActionChange = { prefKey, value, appPkg ->
                                prefs.edit().putString(prefKey, value).apply()
                                if (appPkg != null) {
                                    val pkgKey = if (prefKey.startsWith("zones_left")) "zones_left_open_app_pkg"
                                                 else "zones_right_open_app_pkg"
                                    prefs.edit().putString(pkgKey, appPkg).apply()
                                    if (prefKey.startsWith("zones_left")) zLAppPkg = appPkg
                                    else zRAppPkg = appPkg
                                }
                                // update local state
                                when (prefKey) {
                                    "zones_left_single_tap_action"  -> zLSingle = value
                                    "zones_left_double_tap_action"  -> zLDouble = value
                                    "zones_left_triple_tap_action"  -> zLTriple = value
                                    "zones_left_long_press_action"  -> zLLong   = value
                                    "zones_right_single_tap_action" -> zRSingle = value
                                    "zones_right_double_tap_action" -> zRDouble = value
                                    "zones_right_triple_tap_action" -> zRTriple = value
                                    "zones_right_long_press_action" -> zRLong   = value
                                }
                                MainActivity.makePrefsWorldReadable(context)
                                MainActivity.writePrefsFile(context)
                            },
                            onShortcutChange = { shortcutPrefKey, shortcutData ->
                                prefs.edit().putString(shortcutPrefKey, shortcutData).apply()
                                when (shortcutPrefKey) {
                                    "zones_left_single_tap_shortcut"  -> zLSingleShortcut = shortcutData
                                    "zones_left_double_tap_shortcut"  -> zLDoubleShortcut = shortcutData
                                    "zones_left_triple_tap_shortcut"  -> zLTripleShortcut = shortcutData
                                    "zones_left_long_press_shortcut"  -> zLLongShortcut   = shortcutData
                                    "zones_right_single_tap_shortcut" -> zRSingleShortcut = shortcutData
                                    "zones_right_double_tap_shortcut" -> zRDoubleShortcut = shortcutData
                                    "zones_right_triple_tap_shortcut" -> zRTripleShortcut = shortcutData
                                    "zones_right_long_press_shortcut" -> zRLongShortcut   = shortcutData
                                }
                                MainActivity.makePrefsWorldReadable(context)
                                MainActivity.writePrefsFile(context)
                            }
                        )
                    }
                }
                }

                Spacer(modifier = Modifier.padding(bottom = 8.dp))
                        }
                    }
                }
            }
            AppSnackbarHost(
                snackbar,
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
            )
        }
    }
}

@Composable
internal fun GuideScreen() {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        GuideCard(
            title = stringResource(R.string.guide_privacy_title),
            sections = listOf("" to stringResource(R.string.guide_privacy_desc)),
        )
        GuideCard(
            title = stringResource(R.string.guide_notifications_title),
            sections = listOf("" to stringResource(R.string.guide_notifications_desc)),
        )
        GuideCard(
            title = stringResource(R.string.guide_keyboard_title),
            sections = listOf("" to stringResource(R.string.guide_keyboard_desc)),
        )
        GuideCard(
            title = stringResource(R.string.guide_screenshots_title),
            sections = listOf("" to stringResource(R.string.guide_screenshots_desc)),
        )
        GuideCard(
            title = stringResource(R.string.guide_status_title),
            sections = listOf("" to stringResource(R.string.guide_status_desc)),
        )
        GuideCard(
            title = stringResource(R.string.guide_setup_title),
            sections = listOf("" to stringResource(R.string.guide_setup_desc)),
        )
    }
}

@Composable
internal fun GuideCard(title: String, sections: List<Pair<String, String>>) {
    var expanded by remember { mutableStateOf(false) }
    val chevron by animateFloatAsState(if (expanded) 90f else 0f, tween(220), label = "guide-chevron")
    AppPanel(modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded }) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppText(title, style = AppTheme.type.headline,
                    fontWeight = FontWeight.SemiBold,
                    color = AppTheme.colors.ink)
                Chevron(
                    modifier = Modifier.graphicsLayer { rotationZ = chevron },
                    color = AppTheme.colors.muted,
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    sections.forEach { (heading, body) ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            AppText(heading, style = AppTheme.type.label, color = AppTheme.colors.muted)
                            AppText(body, style = AppTheme.type.body, color = AppTheme.colors.ink)
                        }
                    }
                }
            }
        }
    }
}
