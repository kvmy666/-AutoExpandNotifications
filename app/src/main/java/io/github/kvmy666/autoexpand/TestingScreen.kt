package io.github.kvmy666.autoexpand

import android.Manifest
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.widget.Toast
import io.github.kvmy666.autoexpand.debug.TestNotifier
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.kvmy666.autoexpand.ui.components.AppButton
import io.github.kvmy666.autoexpand.ui.components.AppButtonVariant
import io.github.kvmy666.autoexpand.ui.components.AppPanel
import io.github.kvmy666.autoexpand.ui.components.AppSegmented
import io.github.kvmy666.autoexpand.ui.components.AppText
import io.github.kvmy666.autoexpand.ui.theme.AppTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Debug-only harness for the notification engine.
 *
 * Three things live here, all of them iteration-speed tools rather than features:
 * a deterministic notification sender, a one-tap SystemUI restart so freshly-built hook
 * code loads without a reboot, and the switch for the read-only diagnostic probe.
 */
@Composable
internal fun TestingScreen(
    prefs: SharedPreferences,
    onToggle: (String, Boolean) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var delaySeconds by remember { mutableIntStateOf(0) }
    var probeEnabled by remember { mutableStateOf(prefs.getBoolean("notif_probe_enabled", false)) }
    var v2Logging by remember { mutableStateOf(prefs.getBoolean("notif_debug_logging", false)) }
    var restarting by remember { mutableStateOf(false) }

    var hasPermission by remember {
        mutableStateOf(
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPermission = granted
        if (!granted) {
            Toast.makeText(
                context,
                "Notification permission denied — test notifications cannot be posted",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    val delayValues = listOf(0, 5, 10, 15)
    val delayLabels = delayValues.map { if (it == 0) "Now" else "${it}s" }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {

        if (!hasPermission) {
            AppPanel {
                SectionLabel("Permission required", color = AppTheme.colors.ink)
                AppText(
                    "POST_NOTIFICATIONS has not been granted, so nothing can be posted.",
                    style = AppTheme.type.body,
                    color = AppTheme.colors.muted,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                AppButton(
                    label = "Grant permission",
                    onClick = { permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                    modifier = Modifier.fillMaxWidth().padding(16.dp)
                )
            }
        }

        // ── Delay ─────────────────────────────────────────────────────────────
        AppPanel {
            SectionLabel("Post delay")
            AppText(
                "Use a delay to lock the screen before the notification arrives — lock-screen " +
                "behaviour can only be tested with a notification that lands while locked.",
                style = AppTheme.type.bodySmall,
                color = AppTheme.colors.muted,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            AppSegmented(
                options = delayLabels,
                selectedIndex = delayValues.indexOf(delaySeconds).coerceAtLeast(0),
                onSelect = { index -> delayValues.getOrNull(index)?.let { delaySeconds = it } },
                modifier = Modifier.fillMaxWidth().padding(16.dp)
            )
        }

        // ── Senders ───────────────────────────────────────────────────────────
        AppPanel {
            SectionLabel("Send test notification", accent = true)
            TestNotifier.Kind.entries.forEach { kind ->
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    AppButton(
                        label = kind.label,
                        onClick = {
                            TestNotifier.post(context, kind, delaySeconds * 1000L)
                            if (delaySeconds > 0) {
                                Toast.makeText(
                                    context,
                                    "Posting in ${delaySeconds}s — lock the screen now",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        enabled = hasPermission,
                        modifier = Modifier.fillMaxWidth()
                    )
                    AppText(
                        kind.description,
                        style = AppTheme.type.bodySmall,
                        color = AppTheme.colors.muted,
                        modifier = Modifier.padding(top = 2.dp, bottom = 4.dp)
                    )
                }
            }
            AppButton(
                label = "Clear all test notifications",
                onClick = { TestNotifier.cancelAll(context) },
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                variant = AppButtonVariant.Outline
            )
        }

        // ── Engine selection lives in the notification settings, not here ─────
        // A second switch for the same pref would be a second source of truth: the user could
        // set Auto in Settings and Engine 1 here without noticing. The selector, its Auto rule
        // and the Apply & restart action are all in the Notifications card.

        // ── Diagnostics ───────────────────────────────────────────────────────
        AppPanel {
            SectionLabel("Diagnostics")
            ToggleRow(
                title = "Notification probe",
                description = "Read-only. Logs full row state under tag AENotifProbe. " +
                              "Changes no behaviour — leave OFF unless capturing a trace.",
                checked = probeEnabled,
                onCheckedChange = { probeEnabled = it; onToggle("notif_probe_enabled", it) }
            )
            ToggleRow(
                title = "Engine v2 verbose logging",
                description = "Logs every v2 decision (expand / already / skip reason) under AENotif.",
                checked = v2Logging,
                onCheckedChange = { v2Logging = it; onToggle("notif_debug_logging", it) }
            )
            AppText(
                "adb logcat -s AENotifProbe:D AENotif:D",
                style = AppTheme.type.bodySmall,
                color = AppTheme.colors.muted,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        // ── SystemUI restart ──────────────────────────────────────────────────
        AppPanel {
            SectionLabel("Reload module")
            AppText(
                "Restarts SystemUI so newly-installed hook code loads without a reboot. " +
                "The screen will flicker and the status bar will disappear for a second.",
                style = AppTheme.type.bodySmall,
                color = AppTheme.colors.muted,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            AppButton(
                label = if (restarting) "Restarting…" else "Restart SystemUI",
                onClick = {
                    restarting = true
                    scope.launch {
                        val result = withContext(Dispatchers.IO) { RootShell.restartSystemUi() }
                        restarting = false
                        if (!result.ok) {
                            Toast.makeText(
                                context,
                                "Restart failed — no root? ${result.output.take(80)}",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                },
                enabled = !restarting,
                modifier = Modifier.fillMaxWidth().padding(16.dp)
            )
            AppText(
                "Termux equivalent:\nsu -c 'pkill -TERM -f com.android.systemui'",
                style = AppTheme.type.bodySmall,
                color = AppTheme.colors.muted,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }
    }
}
