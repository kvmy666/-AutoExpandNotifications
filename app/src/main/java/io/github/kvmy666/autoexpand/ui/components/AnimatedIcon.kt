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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.airbnb.lottie.LottieProperty
import com.airbnb.lottie.SimpleColorFilter
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.rememberLottieComposition
import com.airbnb.lottie.compose.rememberLottieDynamicProperties
import com.airbnb.lottie.compose.rememberLottieDynamicProperty
import com.airbnb.lottie.compose.rememberLottiePainter
import io.github.kvmy666.autoexpand.ui.theme.AppTheme
import io.github.kvmy666.autoexpand.ui.theme.animationsEnabled

/**
 * Plays a bundled Lottie icon once on first composition and again whenever [replayKey]
 * changes. [asset] is a normalized JSON file in `assets/lottie/` (for example `bell.json`);
 * the dotLottie sources are kept only for provenance and are not loaded at runtime.
 * Icons are tinted with the caller's area accent through Lottie dynamic properties
 * (`COLOR_FILTER` on `"**"`), never by editing the JSON. Under reduce-motion the first
 * frame is frozen instead of animated. When the asset cannot be loaded a hairline square
 * is drawn — never a fabricated icon.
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
        // Tint through Lottie's own property system so every layer and shape uses the
        // area accent. The JSON assets stay untouched.
        val dynamicProperties = rememberLottieDynamicProperties(
            rememberLottieDynamicProperty(
                property = LottieProperty.COLOR_FILTER,
                value = SimpleColorFilter(tint.toArgb()),
                keyPath = arrayOf("**"),
            ),
        )
        val painter = rememberLottiePainter(
            composition = loaded,
            progress = progress.value,
            dynamicProperties = dynamicProperties,
        )
        Image(
            painter = painter,
            contentDescription = contentDescription,
            modifier = modifier,
        )
    }
}
