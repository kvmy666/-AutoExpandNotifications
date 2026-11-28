package io.github.kvmy666.autoexpand

import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.kvmy666.autoexpand.ui.components.AppButton
import io.github.kvmy666.autoexpand.ui.components.AppDialog
import io.github.kvmy666.autoexpand.ui.components.AppPanel
import io.github.kvmy666.autoexpand.ui.components.AppProgress
import io.github.kvmy666.autoexpand.ui.components.AppRow
import io.github.kvmy666.autoexpand.ui.components.AppSegmented
import io.github.kvmy666.autoexpand.ui.components.AppText
import io.github.kvmy666.autoexpand.ui.components.AppTextField
import io.github.kvmy666.autoexpand.ui.components.Chevron
import io.github.kvmy666.autoexpand.ui.theme.AppTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
internal fun SnapperSettingsCard(
    snapperMasterEnabled : Boolean,
    snapperMethod        : String,
    snapperButtonSide    : String,
    snapperDoubleTap     : Boolean,
    snapperHistLimit     : String,
    onMasterEnabledChange: (Boolean) -> Unit,
    onMethodChange       : (String)  -> Unit,
    onSideChange         : (String)  -> Unit,
    onDoubleTapChange    : (Boolean) -> Unit,
    onHistLimitChange    : (String)  -> Unit,
) {
    val context = LocalContext.current
    var hasOverlayPermission by remember { mutableStateOf(android.provider.Settings.canDrawOverlays(context)) }

    // Re-check when user returns from system overlay permission screen
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasOverlayPermission = android.provider.Settings.canDrawOverlays(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val grantOverlayIntent = android.content.Intent(
        android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
        android.net.Uri.parse("package:${context.packageName}")
    ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)

    val methodValues = listOf("qs_tile", "edge_button", "both")
    val methodLabels = listOf(
        stringResource(R.string.snapper_method_qs),
        stringResource(R.string.snapper_method_edge),
        stringResource(R.string.snapper_method_both),
    )
    val sideValues = listOf("left", "right")
    val sideLabels = listOf(
        stringResource(R.string.snapper_side_left),
        stringResource(R.string.snapper_side_right),
    )

    AppPanel(modifier = Modifier.fillMaxWidth()) {
        SectionLabel(
            stringResource(R.string.snapper_section_title),
            accent = true,
            icon = "screenshot.json",
        )

        // ── Overlay permission warning ────────────────────────────────────────
        if (!hasOverlayPermission) {
            AppRow(
                title = stringResource(R.string.snapper_overlay_title),
                description = stringResource(R.string.snapper_overlay_desc),
                trailing = { Chevron() },
                onClick = { context.startActivity(grantOverlayIntent) }
            )
        }

        ToggleRow(
            title           = stringResource(R.string.snapper_master_toggle_title),
            description     = if (hasOverlayPermission) stringResource(R.string.snapper_master_toggle_desc)
                              else stringResource(R.string.snapper_overlay_needed),
            checked         = snapperMasterEnabled && hasOverlayPermission,
            onCheckedChange = { v ->
                if (v && !hasOverlayPermission) {
                    context.startActivity(grantOverlayIntent)
                } else {
                    onMasterEnabledChange(v)
                }
            }
        )

        // Activation method: QS tile | Edge button | Both.
        // The Power + Volume-Down chord was removed in 3.2.2 — it had to block the
        // system screenshot before it knew whether Snapper would replace it, which
        // broke screenshots outright on some devices. Snapper no longer touches
        // hardware keys at all.
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            AppText(stringResource(R.string.snapper_activation_title), style = AppTheme.type.body)
            AppSegmented(
                options = methodLabels,
                selectedIndex = methodValues.indexOf(snapperMethod).coerceAtLeast(0),
                onSelect = { index -> methodValues.getOrNull(index)?.let(onMethodChange) },
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        AnimatedVisibility(visible = snapperMethod == "edge_button" || snapperMethod == "both") {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                AppText(stringResource(R.string.snapper_button_side_title), style = AppTheme.type.body)
                AppSegmented(
                    options = sideLabels,
                    selectedIndex = sideValues.indexOf(snapperButtonSide).coerceAtLeast(0),
                    onSelect = { index -> sideValues.getOrNull(index)?.let(onSideChange) },
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }

        ToggleRow(
            title           = stringResource(R.string.snapper_double_tap_title),
            description     = stringResource(R.string.snapper_double_tap_desc),
            checked         = snapperDoubleTap,
            onCheckedChange = onDoubleTapChange
        )

        AppTextField(
            value = snapperHistLimit,
            onValueChange = onHistLimitChange,
            label = stringResource(R.string.snapper_history_limit_title),
            supporting = stringResource(R.string.snapper_history_limit_desc),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            keyboardType = KeyboardType.Number,
            singleLine = true
        )

        AppButton(
            label = stringResource(R.string.snapper_view_history),
            onClick = { context.startActivity(Intent(context, SnapHistoryActivity::class.java)) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).padding(bottom = 8.dp)
        )
    }
}


@Composable
internal fun DebugCard() {
    val context = LocalContext.current
    var showDialog by remember { mutableStateOf(false) }
    var isCapturing by remember { mutableStateOf(false) }
    var countdown by remember { mutableStateOf(30) }

    // Countdown + capture runs while isCapturing is true
    LaunchedEffect(isCapturing) {
        if (!isCapturing) return@LaunchedEffect
        for (i in 30 downTo 1) { countdown = i; delay(1000) }
        val file = withContext(Dispatchers.IO) { DebugLogHelper.capture(context) }
        isCapturing = false; countdown = 30
        if (file != null) {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            context.startActivity(Intent.createChooser(
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }, context.getString(R.string.testing_debug_chooser)
            ))
        } else {
            Toast.makeText(
                context,
                context.getString(R.string.testing_debug_failed),
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    if (showDialog) {
        AppDialog(
            title = stringResource(R.string.testing_debug_title),
            onDismiss = { showDialog = false },
            confirmLabel = stringResource(R.string.testing_debug_start),
            onConfirm = { showDialog = false; isCapturing = true },
            dismissLabel = stringResource(R.string.common_cancel),
            body = stringResource(R.string.testing_debug_desc)
        )
    }

    AppPanel {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AppText(
                stringResource(R.string.testing_debug_title),
                style = AppTheme.type.headline,
                color = AppTheme.colors.ink,
            )
            AppText(
                text = stringResource(R.string.testing_debug_desc),
                style = AppTheme.type.body,
                color = AppTheme.colors.muted,
            )
            if (isCapturing) {
                AppText(
                    stringResource(R.string.testing_debug_recording, countdown),
                    style = AppTheme.type.bodySmall,
                    color = AppTheme.colors.ink,
                )
                AppProgress((30 - countdown) / 30f)
            } else {
                AppButton(
                    label = stringResource(R.string.testing_debug_capture),
                    onClick = { showDialog = true },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
