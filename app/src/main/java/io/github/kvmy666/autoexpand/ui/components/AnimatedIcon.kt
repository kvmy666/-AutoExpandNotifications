package io.github.kvmy666.autoexpand.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.unit.dp
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.rememberLottieComposition
import com.airbnb.lottie.compose.rememberLottiePainter
import io.github.kvmy666.autoexpand.ui.theme.AppTheme
import io.github.kvmy666.autoexpand.ui.theme.animationsEnabled

/**
 * Plays a bundled Lottie icon once on first composition and again whenever [replayKey]
 * changes. [asset] is a normalized JSON file in `assets/lottie/` (for example `bell.json`);
 * the dotLottie sources are kept only for provenance and are not loaded at runtime.
 * Icons are tinted flat ink (no colour); under reduce-motion the first frame is frozen
 * instead of animated. When the asset cannot be loaded a hairline square is drawn — never
 * a fabricated icon.
 */
@Composable
fun AnimatedIcon(
    asset: String,
    modifier: Modifier = Modifier,
    tint: Color = AppTheme.colors.ink,
    replayKey: Int = 0,
    contentDescription: String? = null,
) {
    val composition by rememberLottieComposition(
        LottieCompositionSpec.Asset("lottie/$asset"),
    )
    val progress = remember { Animatable(0f) }
    val motion = animationsEnabled()

    LaunchedEffect(composition, replayKey) {
        val loaded = composition ?: return@LaunchedEffect
        if (!motion) {
            progress.snapTo(0f)
            return@LaunchedEffect
        }
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = loaded.duration.toInt().coerceIn(1, 10_000),
                easing = LinearEasing,
            ),
        )
    }

    val loaded = composition
    if (loaded == null) {
        Box(modifier.border(1.dp, AppTheme.colors.hairline))
    } else {
        // lottie-compose 6.6.6's manual-progress LottieAnimation has no colorFilter param;
        // the painter + Image path applies the same SrcIn tint to the drawn frames.
        val painter = rememberLottiePainter(
            composition = loaded,
            progress = progress.value,
        )
        Image(
            painter = painter,
            contentDescription = contentDescription,
            modifier = modifier,
            colorFilter = ColorFilter.tint(tint, BlendMode.SrcIn),
        )
    }
}
