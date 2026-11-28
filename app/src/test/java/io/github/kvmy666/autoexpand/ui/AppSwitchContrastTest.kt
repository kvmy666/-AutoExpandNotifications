package io.github.kvmy666.autoexpand.ui

import androidx.compose.ui.graphics.Color
import io.github.kvmy666.autoexpand.ui.theme.DarkAppColors
import io.github.kvmy666.autoexpand.ui.theme.LightAppColors
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * WCAG 1.4.11 non-text contrast for the OFF switch track.
 *
 * The R6 review found the dark track (#3B3D35) below 3:1 against the background; the merged
 * UI uses the dedicated `controlTrackOff` token and this test keeps it honest.
 */
class AppSwitchContrastTest {

    @Test
    fun darkOffTrackMeetsWcagNonTextContrast() {
        assertAtLeastThree(DarkAppColors.controlTrackOff, DarkAppColors.bg, "dark/bg")
        assertAtLeastThree(DarkAppColors.controlTrackOff, DarkAppColors.surface, "dark/surface")
    }

    @Test
    fun lightOffTrackMeetsWcagNonTextContrast() {
        assertAtLeastThree(LightAppColors.controlTrackOff, LightAppColors.bg, "light/bg")
        assertAtLeastThree(LightAppColors.controlTrackOff, LightAppColors.surface, "light/surface")
    }

    private fun assertAtLeastThree(foreground: Color, background: Color, label: String) {
        val ratio = contrast(foreground, background)
        assertTrue(
            "$label OFF-track contrast %.2f:1 is below 3:1".format(ratio),
            ratio >= 3.0,
        )
    }

    private fun contrast(a: Color, b: Color): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    private fun luminance(color: Color): Double =
        0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)

    private fun channel(value: Float): Double {
        val v = value.toDouble()
        return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }
}
