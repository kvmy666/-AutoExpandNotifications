package io.github.kvmy666.autoexpand.ui

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.airbnb.lottie.LottieCompositionFactory
import com.airbnb.lottie.model.LottieCompositionCache
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.kvmy666.autoexpand.SettingsScreen
import io.github.kvmy666.autoexpand.ui.theme.AutoExpandTheme
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Wave-3 screenshot coverage: 5 screens x {dark, light} x {LTR, RTL} = 20 PNGs.
 *
 * Test-only harness. It does not touch production code: prefs are seeded with the values
 * MainActivity writes on first launch (so no first-run dialog covers Home), the module
 * heartbeat is published so the Home status line and the Settings probe settle without a
 * live SystemUI, and every bundled Lottie asset is loaded into Lottie's composition cache
 * so the first composition paints the real icon instead of the hairline fallback.
 *
 * Run with the record property already configured in app/build.gradle.kts:
 *   flock /tmp/autoexpand-gradle.lock ./gradlew :app:testDebugUnitTest \
 *     --tests "io.github.kvmy666.autoexpand.ui.UiScreenshotTest"
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UiScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val out = File("/home/abdulkarim/AutoExpandNotifications/.pm/out-MERGE1").apply { mkdirs() }

    private lateinit var prefs: SharedPreferences

    // Read from composition and written from the test thread between captures.
    private var dark by mutableStateOf(true)
    private var rtl by mutableStateOf(false)

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        prefs = context.getSharedPreferences("prefs", Context.MODE_PRIVATE)

        // Same defaults MainActivity writes on first launch, plus the What's New marker so
        // the dialog does not cover Home. Test-only state.
        prefs.edit()
            .clear()
            .putBoolean("expand_shade_enabled", true)
            .putBoolean("expand_headsup_enabled", true)
            .putBoolean("expand_lockscreen_enabled", true)
            .putBoolean("disable_back_haptic_enabled", true)
            .putBoolean("disable_headsup_popup_enabled", true)
            .putBoolean("expand_group_parents_enabled", true)
            .putBoolean("expand_group_children_enabled", false)
            .putBoolean("keyboard_enhancer_enabled", true)
            .putBoolean("enable_snapper_entirely", true)
            .putString("snapper_activation_method", "edge_button")
            .putString("snapper_history_limit", "50")
            .putBoolean("zones_enabled", true)
            .putInt("zones_left_width_pct", 25)
            .putInt("zones_right_width_pct", 25)
            .putBoolean("whats_new_seen_3_3_5", true)
            .putStringSet("excluded_apps", emptySet())
            .apply()

        // The consent dialog is one-time and must not cover the screenshots; the Report screen
        // reads this same store through ReportController.
        context.getSharedPreferences("ae_report", Context.MODE_PRIVATE)
            .edit()
            .putString("consent", "yes")
            .apply()

        // Synchronous module-active path: isModuleActive() accepts a heartbeat younger than
        // 3 minutes, so the probe never has to wait for a real broadcast reply.
        Settings.Global.putString(
            context.contentResolver,
            "ae_heartbeat",
            SystemClock.elapsedRealtime().toString(),
        )

        primeLottieCache(context)
    }

    // ── Tests ─────────────────────────────────────────────────────────────────

    @Test
    fun homeScreenshots() {
        launch()
        captureAll("home")
    }

    @Test
    fun notificationsScreenshots() {
        launch()
        navigate("home_notifications")
        // The section is far below the fold. Scroll the label into view, then scroll its last
        // row so the label and its four rows sit together in the viewport.
        composeRule.onNodeWithText("How it works now", ignoreCase = true, substring = true)
            .performScrollTo()
        settle()
        composeRule.onNodeWithText("Groups").performScrollTo()
        settle()
        composeRule.onNodeWithText("How it works now", ignoreCase = true, substring = true)
            .assertIsDisplayed()
        captureAll("notifications")
    }

    @Test
    fun reportScreenshots() {
        launch()
        navigate("home_report")
        composeRule.onNodeWithTag("report_screen").assertIsDisplayed()
        captureAll("report")
    }

    @Test
    fun zonesScreenshots() {
        launch()
        navigate("home_zones")
        captureAll("zones")
    }

    @Test
    fun snapperScreenshots() {
        launch()
        navigate("home_snapper")
        captureAll("snapper")
    }

    // ── Harness ───────────────────────────────────────────────────────────────

    private fun launch() {
        composeRule.setContent {
            AutoExpandTheme(darkTheme = dark) {
                CompositionLocalProvider(
                    LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                ) {
                    SettingsScreen(prefs)
                }
            }
        }
        settle()
    }

    private fun navigate(tag: String) {
        composeRule.onNodeWithTag(tag).performScrollTo().performClick()
        settle()
    }

    /** Wait for composition, then give Lottie's background hand-off a moment and settle again. */
    private fun settle() {
        composeRule.waitForIdle()
        Thread.sleep(250)
        composeRule.waitForIdle()
    }

    private fun captureAll(screen: String) {
        // Remove only this screen's stale outputs, so the per-test @Before never wipes the
        // screenshots another test already wrote.
        listOf("dark", "light").forEach { theme ->
            listOf("ltr", "rtl").forEach { dir ->
                File(out, "$screen-$theme-$dir.png").delete()
            }
        }
        capture(screen, dark = true, rtl = false)
        capture(screen, dark = true, rtl = true)
        capture(screen, dark = false, rtl = false)
        capture(screen, dark = false, rtl = true)
    }

    private fun capture(screen: String, dark: Boolean, rtl: Boolean) {
        this.dark = dark
        this.rtl = rtl
        composeRule.waitForIdle()
        val suffix = "${if (dark) "dark" else "light"}-${if (rtl) "rtl" else "ltr"}"
        composeRule.onRoot().captureRoboImage(File(out, "$screen-$suffix.png"))
    }

    /**
     * Preloads the normalized production assets (`lottie/<name>.json`) into Lottie's
     * composition cache under the same `asset_<path>` key `LottieCompositionSpec.Asset`
     * resolves. These are the files `AnimatedIcon` loads at runtime; the original `.lottie`
     * dotLottie archives are kept only for provenance because Lottie 6.6.6 cannot parse
     * their key order reliably.
     */
    private fun primeLottieCache(context: Context) {
        val failures = mutableListOf<String>()
        LOTTIE_ASSETS.forEach { name ->
            val asset = "lottie/$name.json"
            runCatching {
                val result = LottieCompositionFactory.fromAssetSync(context, asset)
                val composition = result.value
                    ?: error(result.exception?.message ?: "empty composition for $asset")
                LottieCompositionCache.getInstance().put("asset_$asset", composition)
            }.onFailure { failures += "$name: ${it.message}" }
        }
        if (failures.isNotEmpty()) {
            println("R6 Lottie preload failures: $failures")
        }
    }

    private companion object {
        val LOTTIE_ASSETS = listOf(
            "bell", "keyboard", "screenshot", "tap", "sliders",
            "report-problem", "heart", "star", "send", "lab-flask",
        )
    }
}
