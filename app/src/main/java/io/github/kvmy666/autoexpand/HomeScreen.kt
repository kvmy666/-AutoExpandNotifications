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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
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
import io.github.kvmy666.autoexpand.ui.theme.AppTheme
import io.github.kvmy666.autoexpand.ui.theme.ProvideAreaAccent

// =============================================================================
// Home Screen — a flat, rule-based index of the module's surfaces.
// =============================================================================

private const val GITHUB_URL = "https://github.com/kvmy666/-AutoExpandNotifications"
private const val TELEGRAM_APP_URL = "tg://resolve?domain=autoexpandNotification"
private const val TELEGRAM_WEB_URL = "https://t.me/autoexpandNotification"

@Composable
internal fun HomeScreen(
    isActive: Boolean,
    inactiveAfterBoot: Boolean,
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

    ProvideAreaAccent(colors.accentGuide) {
        LazyColumn(
            modifier = modifier
                .fillMaxSize()
                .background(colors.bg)
                .statusBarsPadding(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        ) {
            item {
                Hero(
                    isActive = isActive,
                    inactiveAfterBoot = inactiveAfterBoot,
                    rootAvailable = rootAvailable,
                )
            }

            item {
                Spacer(Modifier.height(28.dp))
                SectionLabel(stringResource(R.string.home_section_areas))
                Spacer(Modifier.height(4.dp))
            }
            item {
                SurfaceRow(
                    asset = "bell.json",
                    title = stringResource(R.string.home_notifications_title),
                    description = stringResource(R.string.home_notifications_desc),
                    accent = colors.accentNotifications,
                    enabled = shadeEnabled,
                    tag = "home_notifications",
                    onClick = { onNavigate("notifications") },
                )
            }
            item {
                SurfaceRow(
                    asset = "keyboard.json",
                    title = stringResource(R.string.home_keyboard_title),
                    description = stringResource(R.string.home_keyboard_desc),
                    accent = colors.accentKeyboard,
                    enabled = kbEnhancerEnabled,
                    tag = "home_keyboard",
                    onClick = { onNavigate("keyboard") },
                )
            }
            item {
                SurfaceRow(
                    asset = "screenshot.json",
                    title = stringResource(R.string.home_snapper_title),
                    description = stringResource(R.string.home_snapper_desc),
                    accent = colors.accentScreenshots,
                    enabled = snapperMasterEnabled,
                    tag = "home_snapper",
                    onClick = { onNavigate("snapper") },
                )
            }
            item {
                SurfaceRow(
                    asset = "tap.json",
                    title = stringResource(R.string.home_zones_title),
                    description = stringResource(R.string.home_zones_desc),
                    accent = colors.accentZones,
                    enabled = zonesEnabled,
                    tag = "home_zones",
                    onClick = { onNavigate("zones") },
                )
            }
            item {
                SurfaceRow(
                    asset = "sliders.json",
                    title = stringResource(R.string.home_system_title),
                    description = stringResource(R.string.home_system_desc),
                    accent = colors.accentSystem,
                    enabled = systemBehaviorEnabled,
                    tag = "home_system",
                    onClick = { onNavigate("system") },
                )
            }

            item {
                Spacer(Modifier.height(28.dp))
                SectionLabel(stringResource(R.string.home_section_help))
                Spacer(Modifier.height(4.dp))
            }
            item {
                ActionRow(
                    asset = "report-problem.json",
                    title = stringResource(R.string.home_report_title),
                    description = stringResource(R.string.home_report_desc),
                    accent = colors.accentReport,
                    tag = "home_report",
                    onClick = { onNavigate("report") },
                )
            }
            item {
                ActionRow(
                    asset = "heart.json",
                    title = stringResource(R.string.home_support_title),
                    description = stringResource(R.string.home_support_desc),
                    accent = colors.accentGuide,
                    onClick = { showSupportDialog = true },
                )
            }
            item {
                ActionRow(
                    asset = "star.json",
                    title = stringResource(R.string.home_github_title),
                    description = stringResource(R.string.home_github_desc),
                    accent = colors.accentGuide,
                    onClick = { context.openUrl(GITHUB_URL) },
                )
            }
            item {
                ActionRow(
                    asset = "send.json",
                    title = stringResource(R.string.home_telegram_title),
                    description = stringResource(R.string.home_telegram_desc),
                    accent = colors.accentGuide,
                    onClick = { context.openTelegram() },
                )
            }

            if (BuildConfig.DEBUG) {
                item {
                    Spacer(Modifier.height(28.dp))
                    SectionLabel(stringResource(R.string.home_section_debug))
                    Spacer(Modifier.height(4.dp))
                }
                item {
                    ActionRow(
                        asset = "lab-flask.json",
                        title = stringResource(R.string.home_testing_title),
                        description = stringResource(R.string.home_testing_desc),
                        accent = colors.accentGuide,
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
                    stringResource(R.string.home_version),
                    style = AppTheme.type.label,
                    color = colors.muted,
                )
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun Hero(isActive: Boolean, inactiveAfterBoot: Boolean, rootAvailable: Boolean) {
    val colors = AppTheme.colors
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            AppText(
                stringResource(R.string.hero_label_left),
                style = AppTheme.type.label,
                color = colors.muted,
            )
            AppText(
                stringResource(R.string.hero_label_right),
                style = AppTheme.type.label,
                color = colors.muted,
            )
        }
        Spacer(Modifier.height(14.dp))
        AppText(
            stringResource(R.string.hero_title),
            style = AppTheme.type.display,
            color = colors.ink,
            maxLines = 2,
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
                    .background(if (isActive) colors.statusWorking else colors.statusError),
            )
            AppText(
                stringResource(
                    if (isActive) R.string.hero_status_active else R.string.hero_status_inactive,
                ),
                style = AppTheme.type.bodySmall,
                color = colors.ink,
            )
        }
        if (!isActive) {
            Spacer(Modifier.height(6.dp))
            AppText(
                stringResource(
                    if (inactiveAfterBoot) R.string.module_inactive_after_boot
                    else R.string.module_inactive_hint,
                ),
                style = AppTheme.type.bodySmall,
                color = colors.muted,
            )
        }
        if (!rootAvailable) {
            Spacer(Modifier.height(22.dp))
            AppPanel {
                Column(Modifier.padding(vertical = 14.dp)) {
                    AppText(
                        stringResource(R.string.root_title),
                        style = AppTheme.type.headline,
                        color = colors.ink,
                    )
                    Spacer(Modifier.height(6.dp))
                    AppText(
                        stringResource(R.string.root_desc),
                        style = AppTheme.type.bodySmall,
                        color = colors.muted,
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
    accent: Color,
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
        leading = { AreaIcon(asset = asset, accent = accent, replay = replay, onReplay = { replay++ }) },
        trailing = {
            AppText(
                stringResource(if (enabled) R.string.common_on else R.string.common_off),
                style = AppTheme.type.label,
                color = if (enabled) accent else AppTheme.colors.muted,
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
    accent: Color,
    onClick: () -> Unit,
    tag: String? = null,
) {
    var replay by remember { mutableIntStateOf(0) }
    Hairline()
    AppRow(
        title = title,
        modifier = if (tag != null) Modifier.testTag(tag) else Modifier,
        description = description,
        leading = { AreaIcon(asset = asset, accent = accent, replay = replay, onReplay = { replay++ }) },
        trailing = { Chevron() },
        onClick = {
            replay++
            onClick()
        },
    )
}

/** A rounded tile in the area colour, so the eye can find the area without reading. */
@Composable
private fun AreaIcon(
    asset: String,
    accent: Color,
    replay: Int,
    onReplay: () -> Unit,
) {
    val colors = AppTheme.colors
    Box(
        Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(accent.copy(alpha = if (colors.isDark) 0.16f else 0.10f)),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedIcon(
            asset = asset,
            modifier = Modifier
                .size(22.dp)
                .clickable(onClick = onReplay),
            replayKey = replay,
            tint = accent,
        )
    }
}

@Composable
private fun SupportDialog(context: Context, onDismiss: () -> Unit) {
    val colors = AppTheme.colors
    val openPayPal: (String) -> Unit = { amount ->
        onDismiss()
        context.openUrl("https://paypal.me/kroomfahd/$amount")
    }
    AppDialog(
        title = stringResource(R.string.support_title),
        onDismiss = onDismiss,
        dismissLabel = stringResource(R.string.common_close),
        body = stringResource(R.string.support_body),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AppButton(
                label = stringResource(R.string.support_amount_1),
                onClick = { openPayPal("1.99") },
                modifier = Modifier.weight(1f),
                variant = AppButtonVariant.Outline,
            )
            AppButton(
                label = stringResource(R.string.support_amount_2),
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
                label = stringResource(R.string.support_amount_3),
                onClick = { openPayPal("10") },
                modifier = Modifier.weight(1f),
                variant = AppButtonVariant.Outline,
            )
            AppButton(
                label = stringResource(R.string.support_amount_4),
                onClick = { openPayPal("20") },
                modifier = Modifier.weight(1f),
                variant = AppButtonVariant.Outline,
            )
        }
        AppText(
            stringResource(R.string.support_or_username),
            style = AppTheme.type.bodySmall,
            color = colors.muted,
        )
        AppButton(
            label = stringResource(R.string.support_username),
            onClick = {
                val clipboard =
                    context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("username", "@kroomfahd"))
                Toast.makeText(
                    context,
                    context.getString(R.string.support_copied),
                    Toast.LENGTH_SHORT,
                ).show()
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
