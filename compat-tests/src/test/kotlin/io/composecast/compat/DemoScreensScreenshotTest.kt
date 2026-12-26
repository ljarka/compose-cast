package io.composecast.compat

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import io.composecast.android.ComposeCastScreen
import io.composecast.android.ScreenDocument
import io.composecast.protocol.Padding
import io.composecast.server.demoScreens
import io.composecast.server.sdk.DataLoader
import io.composecast.server.sdk.DataRequest
import io.composecast.server.sdk.ImageLoader
import io.composecast.server.sdk.RenderContext
import io.composecast.server.sdk.ScreenRegistry
import io.composecast.server.sdk.composeCast
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.awt.Color
import java.awt.GradientPaint
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import javax.imageio.ImageIO

/**
 * End to end, without network or emulator: the server's demo screens are rendered to Remote
 * Compose documents by sdk-server and played by sdk-android's player (Robolectric native
 * graphics). The screenshots are golden files and are shown in the README.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = RobolectricDeviceQualifiers.Pixel7)
class DemoScreensScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    private val registry = demoScreens(imageLoader = GeneratedImage, dataLoader = FixtureForecast)

    @Test
    fun main() = capture("main")

    @Test
    fun onboarding() = capture("onboarding")

    @Test
    fun actions() = capture("actions")

    /** Containers and modifiers (T-012): weighted cards, spaceBetween, circle, bordered box. */
    @Test
    fun layouts() = capture("layouts")

    /** Text/image options, Icon, Divider, Card and button variants (T-013). */
    @Test
    fun components() = capture("components")

    /** Scrolling gallery, Flow chips, 2- and 3-column grids (T-014). */
    @Test
    fun collections() = capture("collections")

    /** Snapping carousels (T-106): full width, with a peek of the next page, many pages. */
    @Test
    fun carousel() = capture("carousel")

    /** Layers and a card that follow the phone (T-107), here without a sensor: everything in its place. */
    @Test
    fun tilt() = capture("tilt")

    @Test
    fun reactions() = capture("reactions")

    @Test
    fun include() = capture("include")

    /** Adaptive layouts on a phone width (T-015): compact FitBox + collapsed row. */
    @Test
    fun adaptivePhone() = capture("adaptive", file = "adaptive-phone")

    /** Adaptive layouts on a tablet width (T-015): wide FitBox + all 3 row items. */
    @Test
    @Config(sdk = [35], qualifiers = RobolectricDeviceQualifiers.MediumTablet)
    fun adaptiveTablet() = capture("adaptive", file = "adaptive-tablet")

    /** Dashboard components on an RC canvas (T-047): gauges, key figures, sparkline. */
    @Test
    fun dashboard() = capture("dashboard")

    /** The same dashboard on a tablet width: canvases scale with the component size. */
    @Test
    @Config(sdk = [35], qualifiers = RobolectricDeviceQualifiers.MediumTablet)
    fun dashboardTablet() = capture("dashboard", file = "dashboard-tablet")

    /** Charts and indicators on an RC canvas (T-018): progress bars, bar/area charts, rating. */
    @Test
    fun charts() = capture("charts")

    /** The same charts on a tablet width: they scale with the component width. */
    @Test
    @Config(sdk = [35], qualifiers = RobolectricDeviceQualifiers.MediumTablet)
    fun chartsTablet() = capture("charts", file = "charts-tablet")

    /** The same charts in dark theme: themed brand stops in gradients + components switch locally. */
    @Test
    fun chartsDark() = capture("charts", file = "charts-dark", darkTheme = true)

    /** On-device stateful controls (T-017): tabs, segmented, switch, checkbox, radioGroup. */
    @Test
    fun controls() = capture("controls")

    /** The same stateful controls in dark theme. */
    @Test
    fun controlsDark() = capture("controls", file = "controls-dark", darkTheme = true)

    /** On-device dynamic values (T-020): live clock, countdown, formatted numbers, themed colors, showIf. */
    @Test
    fun dynamic() = capture("dynamic", clock = FIXED_CLOCK)

    /** The same dynamic values screen in dark theme: custom light/dark color pairs switch locally. */
    @Test
    fun dynamicDark() = capture("dynamic", file = "dynamic-dark", darkTheme = true, clock = FIXED_CLOCK)

    /** The same dynamic values screen on a tablet width: showIf swaps phone badge for tablet panel. */
    @Test
    @Config(sdk = [35], qualifiers = RobolectricDeviceQualifiers.MediumTablet)
    fun dynamicTablet() = capture("dynamic", file = "dynamic-tablet", clock = FIXED_CLOCK)

    /** Gestures, haptics, ripple opt-out and visual effects (T-019): alpha, rotation, scale, offset, translate, zIndex. */
    @Test
    fun effects() = capture("effects")

    /** The same effects screen in dark theme. */
    @Test
    fun effectsDark() = capture("effects", file = "effects-dark", darkTheme = true)

    /** Native RC text input (T-021): search field, live mirror, keyboard & filter options. */
    @Test
    fun search() = capture("search")

    /** The same text input screen in dark theme. */
    @Test
    fun searchDark() = capture("search", file = "search-dark", darkTheme = true)

    /** Interactive on-device sliders driving gauges, KPIs and text with no server round-trip. */
    @Test
    fun interactive() = capture("interactive")

    /** Custom components in raw RC JSON (T-049, ADR 0033): four `parcel-tile`s with vector icons. */
    @Test
    fun custom() = capture("custom")

    /** A 3D model (T-105): textured body with an F that reads normally, glossy handle on its right side. */
    @Test
    fun model3d() = capture("model3d")

    /** Mixed-app bridge (T-068, ADR 0042): host-owned variables with defaults + typed app event. */
    @Test
    fun host() = capture("host")

    /** Address book (T-085): a host list before the app fills it (count 0 → the repeat's `empty`). */
    @Test
    fun contacts() = capture("contacts")

    /** Address book (T-085): the Dutch add-contact form, postal field rules per country, no errors yet. */
    @Test
    fun contactForm() = capture("contact-new-nl")

    /** A dynamic screen, rendered from query parameters (T-003). */
    @Test
    fun echo() = capture("echo", mapOf("word" to "zażółć gęślą jaźń"))

    /** Data sources and bindings (T-006) with fixture data: current conditions + a zipped repeat. */
    @Test
    fun data() = capture("data")

    /** The same screen when its data source fails: the screen's `error` components. */
    @Test
    fun dataError() = capture(
        "data",
        file = "data-error",
        registry = demoScreens(imageLoader = GeneratedImage, dataLoader = { error("HTTP 503") }),
    )

    /** Brand surface, text and outline colors (T-040) replace the default purple-tinted look. */
    @Test
    fun brandColors() = capture(
        "brand",
        file = "brand-colors",
        registry = composeCast(GeneratedImage) {
            brand(
                name = "Weather",
                primaryColor = "#1565C0",
                secondaryColor = "#90CAF9",
                backgroundColor = "#F4F8FC",
                surfaceColor = "#FFFFFF",
                textColor = "#0D2A4A",
                outlineColor = "#BBDEFB",
            )
            screen("brand") {
                title = "Brand colors"
                padding = Padding(16)
                card(spacing = 8) {
                    text("Warsaw", style = "h2")
                    text("Partly cloudy, 21°")
                }
                divider()
                expandable("Details") { text("Wind 12 km/h") }
                button("Refresh", io.composecast.protocol.Action.Reload)
            }
        },
    )

    @OptIn(ExperimentalMaterial3Api::class)
    private fun capture(
        id: String,
        params: Map<String, String> = emptyMap(),
        file: String = id,
        registry: ScreenRegistry = this.registry,
        darkTheme: Boolean = false,
        clock: Clock? = null,
    ) {
        val screen = requireNotNull(registry.render(id, RenderContext(params))) { "no demo screen '$id'" }
        val document = ScreenDocument.fromBytes(screen.id, screen.title, screen.document, clock = clock)
        compose.setContent {
            // Same frame as app-template: top app bar with the screen title + the player.
            MaterialTheme {
                Scaffold(topBar = { TopAppBar(title = { Text(document.title) }) }) { padding ->
                    ComposeCastScreen(document, Modifier.fillMaxSize().padding(padding), darkTheme = darkTheme)
                }
            }
        }
        // A device player always paints more than one frame; Robolectric captures the first. RC
        // alpha25 reads zIndex and expression-valued graphicsLayer attributes (translate) from the
        // previous paint (docs/remote-compose.md, behavior 37), and the alpha26 player draws its first
        // frame before the measured layout is applied (behavior 39), so paint once more like the device.
        compose.onRoot().captureToImage()
        compose.onRoot().captureRoboImage("src/test/screenshots/$file.png", roborazziOptions = OPTIONS)
    }

    private companion object {
        val FIXED_CLOCK: Clock = Clock.fixed(Instant.parse("2026-12-18T14:35:42Z"), ZoneOffset.UTC)

        /**
         * Goldens are recorded on macOS, CI verifies on Linux. Tolerate up to 0.02% of pixels
         * differing (edge anti-aliasing); changing two words on a button is ~0.14%.
         */
        val OPTIONS = RoborazziOptions(
            compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.0002f),
        )
    }

    /** An Open-Meteo-shaped response, so the screenshot never depends on the network or the weather. */
    private object FixtureForecast : DataLoader {
        override fun load(request: DataRequest): String = """
            {"current":{"temperature_2m":21.4,"weather_code":2},
             "current_units":{"temperature_2m":"°C"},
             "daily":{"time":["2026-11-08","2026-11-09","2026-11-10"],
                      "temperature_2m_max":[22.1,18.5,16.0],"temperature_2m_min":[11.2,9.6,7.0]}}
        """.trimIndent()
    }
}
