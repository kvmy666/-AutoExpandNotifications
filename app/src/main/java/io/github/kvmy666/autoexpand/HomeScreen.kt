package io.github.kvmy666.autoexpand

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.kvmy666.autoexpand.ui.components.AnimatedIcon
import io.github.kvmy666.autoexpand.ui.components.AppButton
import io.github.kvmy666.autoexpand.ui.components.AppButtonVariant
import io.github.kvmy666.autoexpand.ui.components.AppDialog
import io.github.kvmy666.autoexpand.ui.components.AppPanel
import io.github.kvmy666.autoexpand.ui.components.AppRow
import io.github.kvmy666.autoexpand.ui.components.AppText
import io.github.kvmy666.autoexpand.ui.components.Chevron
import io.github.kvmy666.autoexpand.ui.components.Hairline
import io.github.kvmy666.autoexpand.ui.components.SectionLabel as AppSectionLabel
import io.github.kvmy666.autoexpand.ui.theme.AppTheme

// =============================================================================
// Home Screen — a flat, rule-based index of the module's surfaces.
// =============================================================================

private const val GITHUB_URL = "https://github.com/kvmy666/-AutoExpandNotifications"
private const val TELEGRAM_APP_URL = "tg://resolve?domain=autoexpandNotification"
private const val TELEGRAM_WEB_URL = "https://t.me/autoexpandNotification"

@Composable
internal fun HomeScreen(
    isActive: Boolean,
    rootAvailable: Boolean,
    shadeEnabled: Boolean,
    snapperMasterEnabled: Boolean,
    zonesEnabled: Boolean,
    kbEnhancerEnabled: Boolean,
    systemBehaviorEnabled: Boolean,
    modifier: Modifier = Modifier,
    onNavigate: (String) -> Unit,
) {
    val context = LocalContext.current
    val colors = AppTheme.colors
    var showSupportDialog by remember { mutableStateOf(false) }

    if (showSupportDialog) {
        SupportDialog(context) { showSupportDialog = false }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .statusBarsPadding(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
    ) {
        item {
            Hero(isActive = isActive, rootAvailable = rootAvailable)
        }

        item {
            Spacer(Modifier.height(28.dp))
            AppSectionLabel("SURFACES")
            Spacer(Modifier.height(4.dp))
        }
        item {
            SurfaceRow(
                asset = "bell.json",
                title = "Notifications",
                description = "Auto-expand in shade, heads-up and lock screen",
                enabled = shadeEnabled,
                tag = "home_notifications",
                onClick = { onNavigate("notifications") },
            )
        }
        item {
            SurfaceRow(
                asset = "keyboard.json",
                title = "Keyboard",
                description = "Clipboard, shortcuts and cursor tools in Gboard",
                enabled = kbEnhancerEnabled,
                tag = "home_keyboard",
                onClick = { onNavigate("keyboard") },
            )
        }
        item {
            SurfaceRow(
                asset = "screenshot.json",
                title = "Snapper",
                description = "Pin cropped screenshots on screen",
                enabled = snapperMasterEnabled,
                tag = "home_snapper",
                onClick = { onNavigate("snapper") },
            )
        }
        item {
            SurfaceRow(
                asset = "tap.json",
                title = "Status Bar",
                description = "Tap the status bar to trigger quick actions",
                enabled = zonesEnabled,
                tag = "home_zones",
                onClick = { onNavigate("zones") },
            )
        }
        item {
            SurfaceRow(
                asset = "sliders.json",
                title = "System Behaviour",
                description = "Back gesture haptic, keep screen on",
                enabled = systemBehaviorEnabled,
                tag = "home_system",
                onClick = { onNavigate("system") },
            )
        }

        item {
            Spacer(Modifier.height(28.dp))
            AppSectionLabel("REPORT & SUPPORT")
            Spacer(Modifier.height(4.dp))
        }
        item {
            ActionRow(
                asset = "report-problem.json",
                title = "Report",
                description = "Run checks and open a ticket",
                tag = "home_report",
                onClick = { onNavigate("report") },
            )
        }
        item {
            ActionRow(
                asset = "heart.json",
                title = "Support",
                description = "Help keep the module maintained",
                onClick = { showSupportDialog = true },
            )
        }
        item {
            ActionRow(
                asset = "star.json",
                title = "GitHub",
                description = "Star the repository",
                onClick = { context.openUrl(GITHUB_URL) },
            )
        }
        item {
            ActionRow(
                asset = "send.json",
                title = "Telegram",
                description = "Join the group",
                onClick = { context.openTelegram() },
            )
        }

        if (BuildConfig.DEBUG) {
            item {
                Spacer(Modifier.height(28.dp))
                AppSectionLabel("DEBUG")
                Spacer(Modifier.height(4.dp))
            }
            item {
                ActionRow(
                    asset = "lab-flask.json",
                    title = "Testing",
                    description = "Send test notifications, restart SystemUI, toggle the probe",
                    tag = "home_testing",
                    onClick = { onNavigate("testing") },
                )
            }
            item {
                Spacer(Modifier.height(16.dp))
                DebugCard()
            }
        }

        item {
            Spacer(Modifier.height(32.dp))
            Hairline()
            Spacer(Modifier.height(16.dp))
            AppText(
                "v4.0.0 · Local only. No analytics.",
                style = AppTheme.type.label,
                color = colors.muted,
            )
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun Hero(isActive: Boolean, rootAvailable: Boolean) {
    val colors = AppTheme.colors
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            AppText("AUTOEXPAND", style = AppTheme.type.label, color = colors.muted)
            AppText("SYSTEM UI", style = AppTheme.type.label, color = colors.muted)
        }
        Spacer(Modifier.height(14.dp))
        AppText(
            "Notifications, unfolded.",
            style = AppTheme.type.display,
            color = colors.ink,
            maxLines = 2,
        )
        Spacer(Modifier.height(14.dp))
        AppText(
            "Expand bundles in the shade, keep heads-up banners readable, and make the " +
                "lock screen behave. Everything stays on this device.",
            style = AppTheme.type.body,
            color = colors.muted,
        )
        Spacer(Modifier.height(18.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (isActive) colors.ink else colors.faint),
            )
            AppText(
                if (isActive) "Module active" else "Module inactive",
                style = AppTheme.type.bodySmall,
                color = colors.ink,
            )
            AppText(
                "LSPosed · SystemUI",
                style = AppTheme.type.bodySmall,
                color = colors.muted,
            )
        }
        if (!rootAvailable) {
            Spacer(Modifier.height(22.dp))
            AppPanel {
                Column(Modifier.padding(vertical = 14.dp)) {
                    AppText(
                        "Root access not detected",
                        style = AppTheme.type.headline,
                        color = colors.ink,
                    )
                    Spacer(Modifier.height(6.dp))
                    AppText(
                        "Some features need root: zone gestures, screenshot capture and the " +
                            "lock-screen path. Grant root and reopen the app.",
                        style = AppTheme.type.bodySmall,
                        color = colors.muted,
                        maxLines = 2,
                    )
                }
            }
        }
    }
}

@Composable
private fun SurfaceRow(
    asset: String,
    title: String,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
    tag: String? = null,
) {
    var replay by remember { mutableIntStateOf(0) }
    Hairline()
    AppRow(
        title = title,
        modifier = if (tag != null) Modifier.testTag(tag) else Modifier,
        description = description,
        leading = {
            AnimatedIcon(
                asset = asset,
                modifier = Modifier
                    .size(28.dp)
                    .clickable { replay++ },
                replayKey = replay,
                tint = AppTheme.colors.ink,
            )
        },
        trailing = {
            AppText(
                if (enabled) "On" else "Off",
                style = AppTheme.type.label,
                color = AppTheme.colors.muted,
            )
        },
        onClick = {
            replay++
            onClick()
        },
    )
}

@Composable
private fun ActionRow(
    asset: String,
    title: String,
    description: String,
    onClick: () -> Unit,
    tag: String? = null,
) {
    var replay by remember { mutableIntStateOf(0) }
    Hairline()
    AppRow(
        title = title,
        modifier = if (tag != null) Modifier.testTag(tag) else Modifier,
        description = description,
        leading = {
            AnimatedIcon(
                asset = asset,
                modifier = Modifier
                    .size(28.dp)
                    .clickable { replay++ },
                replayKey = replay,
                tint = AppTheme.colors.ink,
            )
        },
        trailing = { Chevron() },
        onClick = {
            replay++
            onClick()
        },
    )
}

@Composable
private fun SupportDialog(context: Context, onDismiss: () -> Unit) {
    val colors = AppTheme.colors
    val openPayPal: (String) -> Unit = { amount ->
        onDismiss()
        context.openUrl("https://paypal.me/kroomfahd/$amount")
    }
    AppDialog(
        title = "Buy me a coffee",
        onDismiss = onDismiss,
        dismissLabel = "Close",
        body = "Pick an amount — opens PayPal.",
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AppButton(
                label = "$1.99",
                onClick = { openPayPal("1.99") },
                modifier = Modifier.weight(1f),
                variant = AppButtonVariant.Outline,
            )
            AppButton(
                label = "$5",
                onClick = { openPayPal("5") },
                modifier = Modifier.weight(1f),
                variant = AppButtonVariant.Outline,
            )
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AppButton(
                label = "$10",
                onClick = { openPayPal("10") },
                modifier = Modifier.weight(1f),
                variant = AppButtonVariant.Outline,
            )
            AppButton(
                label = "$20",
                onClick = { openPayPal("20") },
                modifier = Modifier.weight(1f),
                variant = AppButtonVariant.Outline,
            )
        }
        AppText(
            "Or send via username:",
            style = AppTheme.type.bodySmall,
            color = colors.muted,
        )
        AppButton(
            label = "@kroomfahd — tap to copy",
            onClick = {
                val clipboard =
                    context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("username", "@kroomfahd"))
                Toast.makeText(context, "Copied @kroomfahd", Toast.LENGTH_SHORT).show()
            },
            modifier = Modifier.fillMaxWidth(),
            variant = AppButtonVariant.Outline,
        )
    }
}

private fun Context.openUrl(url: String) {
    startActivity(
        Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}

private fun Context.openTelegram() {
    try {
        openUrl(TELEGRAM_APP_URL)
    } catch (_: Exception) {
        openUrl(TELEGRAM_WEB_URL)
    }
}
