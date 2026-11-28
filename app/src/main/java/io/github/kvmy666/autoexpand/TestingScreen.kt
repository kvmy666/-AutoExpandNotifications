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
import androidx.compose.ui.res.stringResource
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
                context.getString(R.string.testing_permission_denied),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    val delayValues = listOf(0, 5, 10, 15)
    val delayLabels = delayValues.map {
        if (it == 0) context.getString(R.string.testing_delay_now)
        else context.getString(R.string.testing_delay_value, it)
    }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {

        if (!hasPermission) {
            AppPanel {
                SectionLabel(stringResource(R.string.testing_permission_title), color = AppTheme.colors.ink)
                AppText(
                    stringResource(R.string.testing_permission_desc),
                    style = AppTheme.type.body,
                    color = AppTheme.colors.muted,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                AppButton(
                    label = stringResource(R.string.testing_grant),
                    onClick = { permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                    modifier = Modifier.fillMaxWidth().padding(16.dp)
                )
            }
        }

        // ── Delay ─────────────────────────────────────────────────────────────
        AppPanel {
            SectionLabel(
                stringResource(R.string.testing_delay_section),
                icon = "lab-flask.json",
            )
            AppText(
                stringResource(R.string.testing_delay_desc),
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
            SectionLabel(stringResource(R.string.testing_send_section), accent = true)
            TestNotifier.Kind.entries.forEach { kind ->
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    AppButton(
                        label = kind.label,
                        onClick = {
                            TestNotifier.post(context, kind, delaySeconds * 1000L)
                            if (delaySeconds > 0) {
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.testing_posted_delay, delaySeconds),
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
                label = stringResource(R.string.testing_clear),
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
            SectionLabel(stringResource(R.string.testing_diagnostics_section))
            ToggleRow(
                title = stringResource(R.string.testing_probe_title),
                description = stringResource(R.string.testing_probe_desc),
                checked = probeEnabled,
                onCheckedChange = { probeEnabled = it; onToggle("notif_probe_enabled", it) }
            )
            ToggleRow(
                title = stringResource(R.string.testing_verbose_title),
                description = stringResource(R.string.testing_verbose_desc),
                checked = v2Logging,
                onCheckedChange = { v2Logging = it; onToggle("notif_debug_logging", it) }
            )
        }

        // ── Module reload ─────────────────────────────────────────────────────
        AppPanel {
            SectionLabel(stringResource(R.string.testing_reload_section))
            AppText(
                stringResource(R.string.testing_reload_desc),
                style = AppTheme.type.bodySmall,
                color = AppTheme.colors.muted,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            AppButton(
                label = if (restarting) {
                    stringResource(R.string.testing_reloading)
                } else {
                    stringResource(R.string.testing_reload_button)
                },
                onClick = {
                    restarting = true
                    scope.launch {
                        val result = withContext(Dispatchers.IO) { RootShell.restartSystemUi() }
                        restarting = false
                        if (!result.ok) {
                            Toast.makeText(
                                context,
                                context.getString(R.string.testing_reload_failed),
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                },
                enabled = !restarting,
                modifier = Modifier.fillMaxWidth().padding(16.dp)
            )
        }
    }
}
