@file:OptIn(ExperimentalTextApi::class)

package io.github.kvmy666.autoexpand.ui.theme

import android.content.Context
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.alexzhirkevich.cupertino.ExperimentalCupertinoApi
import io.github.alexzhirkevich.cupertino.theme.CupertinoTheme
import io.github.alexzhirkevich.cupertino.theme.Shapes
import io.github.alexzhirkevich.cupertino.theme.Typography
import io.github.alexzhirkevich.cupertino.theme.darkColorScheme
import io.github.alexzhirkevich.cupertino.theme.lightColorScheme
import io.github.kvmy666.autoexpand.R

// =============================================================================
// AutoExpand design system — a flat, rule-based visual language with one accent
// per area. No shadows, no gradients, no Material defaults. Base surfaces stay
// black/white; the accent appears only on the area icon tile, the section rule and
// the switch ON track. Status colours mean working / attention / error everywhere.
// =============================================================================

@Immutable
data class AppColorTokens(
    val bg: Color,
    val surface: Color,
    val elevated: Color,
    val ink: Color,
    val muted: Color,
    val faint: Color,
    val hairline: Color,
    val hairlineStrong: Color,
    /** Track of an OFF switch; kept >= 3:1 against bg/surface (WCAG 1.4.11). */
    val controlTrackOff: Color,
    // One accent per area. Used only for that area's icon tile, section rule and
    // the ON track of its switches. Never for body text.
    val accentNotifications: Color,
    val accentKeyboard: Color,
    val accentScreenshots: Color,
    val accentZones: Color,
    val accentSystem: Color,
    val accentReport: Color,
    val accentGuide: Color,
    // Status colours are the same meaning everywhere.
    val statusWorking: Color,
    val statusAttention: Color,
    val statusError: Color,
    val isDark: Boolean,
)

val DarkAppColors = AppColorTokens(
    bg = Color(0xFF0C0D0B),
    surface = Color(0xFF141512),
    elevated = Color(0xFF1B1C18),
    ink = Color(0xFFE9E6DC),
    muted = Color(0xFF9C9B92),
    faint = Color(0xFF6E6D65),
    hairline = Color(0xFF2A2C26),
    hairlineStrong = Color(0xFF3B3D35),
    controlTrackOff = Color(0xFF64675C),
    accentNotifications = Color(0xFF7FB2FF),
    accentKeyboard = Color(0xFFC4A2FF),
    accentScreenshots = Color(0xFFFFB86B),
    accentZones = Color(0xFF6FE39A),
    accentSystem = Color(0xFF5EEAD4),
    accentReport = Color(0xFFFF8A80),
    accentGuide = Color(0xFF9C9B92),
    statusWorking = Color(0xFF6FE39A),
    statusAttention = Color(0xFFFFCC66),
    statusError = Color(0xFFFF8A80),
    isDark = true,
)

val LightAppColors = AppColorTokens(
    bg = Color(0xFFF5F4EF),
    surface = Color(0xFFFBFBF7),
    elevated = Color(0xFFFFFFFF),
    ink = Color(0xFF14150F),
    muted = Color(0xFF6F6E64),
    faint = Color(0xFF9B9A8F),
    hairline = Color(0xFFDAD7CC),
    hairlineStrong = Color(0xFFC3C0B3),
    controlTrackOff = Color(0xFF6F6E64),
    accentNotifications = Color(0xFF1F5FBF),
    accentKeyboard = Color(0xFF6B3FA0),
    accentScreenshots = Color(0xFFB45309),
    accentZones = Color(0xFF1F7A3D),
    accentSystem = Color(0xFF0F766E),
    accentReport = Color(0xFFB3261E),
    accentGuide = Color(0xFF6F6E64),
    statusWorking = Color(0xFF1F7A3D),
    statusAttention = Color(0xFF8A5A00),
    statusError = Color(0xFFB3261E),
    isDark = false,
)

/**
 * The accent of the area currently on screen. Components such as [AppSwitch] and the
 * section rule read it; a screen sets it once, so no colour literal lives in a screen.
 */
val LocalAreaAccent = staticCompositionLocalOf { Color.Unspecified }

@Composable
@ReadOnlyComposable
fun areaAccent(): Color {
    val accent = LocalAreaAccent.current
    return if (accent == Color.Unspecified) AppTheme.colors.ink else accent
}

@Composable
fun ProvideAreaAccent(accent: Color, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalAreaAccent provides accent, content = content)
}

@Immutable
data class AppTypographyTokens(
    val display: TextStyle,
    val title: TextStyle,
    val headline: TextStyle,
    val body: TextStyle,
    val bodySmall: TextStyle,
    val label: TextStyle,
    val numeric: TextStyle,
)

/** Archivo is a variable font; each [Font] binds a real weight axis. */
private val ArchivoFamily = FontFamily(
    archivo(FontWeight.Normal, 400),
    archivo(FontWeight.Medium, 500),
    archivo(FontWeight.SemiBold, 600),
    archivo(FontWeight.Bold, 700),
)

private fun archivo(weight: FontWeight, axis: Int) = Font(
    resId = R.font.archivo,
    weight = weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(axis)),
)

private val IbmPlexSansArabicFamily = FontFamily(
    Font(R.font.ibm_plex_sans_arabic_regular, FontWeight.Normal),
    Font(R.font.ibm_plex_sans_arabic_medium, FontWeight.Medium),
    Font(R.font.ibm_plex_sans_arabic_semibold, FontWeight.SemiBold),
    Font(R.font.ibm_plex_sans_arabic_bold, FontWeight.Bold),
)

private fun buildTypography(arabic: Boolean): AppTypographyTokens {
    val family = if (arabic) IbmPlexSansArabicFamily else ArchivoFamily
    val extraLine = if (arabic) 2f else 0f
    val labelTracking = if (arabic) 0f else 1.2f
    return AppTypographyTokens(
        display = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.SemiBold,
            fontSize = 42.sp,
            lineHeight = (46f + extraLine).sp,
        ),
        title = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.SemiBold,
            fontSize = 28.sp,
            lineHeight = (34f + extraLine).sp,
        ),
        headline = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.SemiBold,
            fontSize = 20.sp,
            lineHeight = (26f + extraLine).sp,
        ),
        body = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Normal,
            fontSize = 16.sp,
            lineHeight = (24f + extraLine).sp,
        ),
        bodySmall = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Normal,
            fontSize = 14.sp,
            lineHeight = (20f + extraLine).sp,
        ),
        label = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Medium,
            fontSize = 11.sp,
            lineHeight = (14f + extraLine).sp,
            letterSpacing = labelTracking.sp,
        ),
        numeric = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.SemiBold,
            fontSize = 28.sp,
            lineHeight = (32f + extraLine).sp,
        ),
    )
}

private val BaseTypography: AppTypographyTokens = buildTypography(arabic = false)

val LocalAppColors = staticCompositionLocalOf { DarkAppColors }
val LocalAppTypography = staticCompositionLocalOf { BaseTypography }
private val LocalAnimationsEnabled = staticCompositionLocalOf { true }

object AppTheme {
    val colors: AppColorTokens
        @Composable @ReadOnlyComposable
        get() = LocalAppColors.current

    val type: AppTypographyTokens
        @Composable @ReadOnlyComposable
        get() = LocalAppTypography.current
}

/** True when the platform animation scale allows motion (reduce-motion shows first frames). */
@Composable
fun animationsEnabled(): Boolean = LocalAnimationsEnabled.current

private fun animatorScale(context: Context): Float = try {
    Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f,
    )
} catch (_: Throwable) {
    1f
}

@OptIn(ExperimentalCupertinoApi::class)
@Composable
fun AutoExpandTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val arabic = configuration.locales.size() > 0 &&
        configuration.locales[0]?.language == "ar"
    val colors = if (darkTheme) DarkAppColors else LightAppColors
    val type = remember(arabic) { buildTypography(arabic) }
    val motion = remember(context) { animatorScale(context) > 0f }

    val cupertinoColors = if (darkTheme) {
        darkColorScheme(
            accent = colors.ink,
            label = colors.ink,
            secondaryLabel = colors.muted,
            tertiaryLabel = colors.faint,
            quaternaryLabel = colors.faint.copy(alpha = 0.7f),
            systemFill = colors.hairline.copy(alpha = 0.35f),
            secondarySystemFill = colors.hairline.copy(alpha = 0.25f),
            tertiarySystemFill = colors.hairline.copy(alpha = 0.18f),
            quaternarySystemFill = colors.hairline.copy(alpha = 0.35f),
            placeholderText = colors.muted,
            separator = colors.hairline,
            opaqueSeparator = colors.hairlineStrong,
            link = colors.ink,
            systemGroupedBackground = colors.bg,
            secondarySystemGroupedBackground = colors.surface,
            tertiarySystemGroupedBackground = colors.elevated,
            systemBackground = colors.bg,
            secondarySystemBackground = colors.surface,
            tertiarySystemBackground = colors.elevated,
        )
    } else {
        lightColorScheme(
            accent = colors.ink,
            label = colors.ink,
            secondaryLabel = colors.muted,
            tertiaryLabel = colors.faint,
            quaternaryLabel = colors.faint.copy(alpha = 0.7f),
            systemFill = colors.hairline.copy(alpha = 0.35f),
            secondarySystemFill = colors.hairline.copy(alpha = 0.25f),
            tertiarySystemFill = colors.hairline.copy(alpha = 0.18f),
            quaternarySystemFill = colors.hairline.copy(alpha = 0.35f),
            placeholderText = colors.muted,
            separator = colors.hairline,
            opaqueSeparator = colors.hairlineStrong,
            link = colors.ink,
            systemGroupedBackground = colors.bg,
            secondarySystemGroupedBackground = colors.surface,
            tertiarySystemGroupedBackground = colors.elevated,
            systemBackground = colors.bg,
            secondarySystemBackground = colors.surface,
            tertiarySystemBackground = colors.elevated,
        )
    }

    val cupertinoType = Typography(
        largeTitle = type.display,
        title1 = type.title,
        title2 = type.headline,
        title3 = type.headline,
        headline = type.headline,
        body = type.body,
        callout = type.bodySmall,
        subhead = type.bodySmall,
        footnote = type.bodySmall,
        caption1 = type.label,
        caption2 = type.label,
    )

    val shapes = Shapes(
        extraSmall = RoundedCornerShape(8.dp),
        small = RoundedCornerShape(10.dp),
        medium = RoundedCornerShape(12.dp),
        large = RoundedCornerShape(14.dp),
        extraLarge = RoundedCornerShape(18.dp),
    )

    CompositionLocalProvider(
        LocalAppColors provides colors,
        LocalAppTypography provides type,
        LocalAnimationsEnabled provides motion,
    ) {
        CupertinoTheme(
            colorScheme = cupertinoColors,
            shapes = shapes,
            typography = cupertinoType,
            content = content,
        )
    }
}
