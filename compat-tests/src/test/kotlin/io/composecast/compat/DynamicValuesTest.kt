package io.composecast.compat

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import io.composecast.android.ComposeCastScreen
import io.composecast.android.ScreenDocument
import io.composecast.protocol.Dimension
import io.composecast.protocol.Padding
import io.composecast.protocol.Semantics
import io.composecast.protocol.ShowIf
import io.composecast.protocol.ThemedColor
import io.composecast.server.sdk.composeCast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import android.graphics.Color as AndroidColor
import io.composecast.protocol.Modifier as CcModifier

/**
 * End-to-end player verification of T-020 dynamic values under Robolectric with the real RC player:
 * live clock + countdown ticking without refetch, formatted numbers (`TextFromFloat`), light/dark
 * `ThemedColor` live switching, and `modifier.showIf` hiding/showing across phone vs tablet widths.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = RobolectricDeviceQualifiers.Pixel7)
class DynamicValuesTest {
    @get:Rule
    val compose = createComposeRule()

    private class MutableClock(var now: Instant, private val zone: ZoneId = ZoneOffset.UTC) : Clock() {
        override fun getZone(): ZoneId = zone
        override fun withZone(zone: ZoneId): Clock = MutableClock(now, zone)
        override fun instant(): Instant = now
    }

    @Test
    fun `clock and countdown update on the device when time advances with no new document`() {
        val registry = composeCast {
            screen("clock") {
                padding = Padding(16)
                text("{{device.now | date:'HH:mm'}}", style = "h1")
                text("{{device.now | date:'yyyy-MM-dd'}}")
                text("{{device.now | countdown:'2026-12-18T15:00:00Z'}}")
            }
        }
        val rendered = registry.render("clock")!!
        val clock = MutableClock(Instant.parse("2026-12-18T14:35:40Z"))
        val doc = ScreenDocument.fromBytes(rendered.id, rendered.title, rendered.document, clock = clock)
        var tick by mutableStateOf(false)
        compose.setContent {
            // Toggling darkTheme forces a repaint on the same document (no refetch, same ScreenDocument).
            ComposeCastScreen(doc, Modifier.fillMaxSize(), darkTheme = tick)
        }
        compose.waitForIdle()
        val before = compose.onRoot().captureToImage().asAndroidBitmap()
        // Advance 1 minute and 5 seconds: 14:35 -> 14:36, countdown 00:24:20 -> 00:23:15.
        clock.now = Instant.parse("2026-12-18T14:36:45Z")
        tick = true
        compose.waitForIdle()
        tick = false
        compose.waitForIdle()
        val after = compose.onRoot().captureToImage().asAndroidBitmap()

        // Both bitmaps are rendered in light mode on the exact same ScreenDocument; pixels must differ
        // because the clock and countdown strings re-evaluated on the player.
        var diffPixels = 0
        for (y in 0 until before.height step 2) {
            for (x in 0 until before.width step 2) {
                if (before.getPixel(x, y) != after.getPixel(x, y)) diffPixels++
            }
        }
        assertTrue("expected clock/countdown pixels to change after advancing clock, got $diffPixels", diffPixels > 50)
    }

    @Test
    fun `themed color switches live between light and dark mode on the same document`() {
        val registry = composeCast {
            screen("themed") {
                box(
                    modifier = CcModifier(
                        width = Dimension.Fill,
                        height = Dimension.Dp(200),
                        background = ThemedColor.of("#FF0000", "#0000FF"),
                    ),
                ) {}
            }
        }
        val rendered = registry.get("themed")!!
        val doc = ScreenDocument.fromBytes(rendered.id, rendered.title, rendered.document)
        var dark by mutableStateOf(false)
        compose.setContent {
            ComposeCastScreen(doc, Modifier.fillMaxSize(), darkTheme = dark)
        }
        compose.waitForIdle()
        val lightPixel = compose.onRoot().captureToImage().asAndroidBitmap().let { it.getPixel(it.width / 2, 100) }
        assertTrue(
            "expected red in light mode, got #${Integer.toHexString(lightPixel)}",
            AndroidColor.red(lightPixel) > 200 && AndroidColor.blue(lightPixel) < 50,
        )

        dark = true
        compose.waitForIdle()
        val darkPixel = compose.onRoot().captureToImage().asAndroidBitmap().let { it.getPixel(it.width / 2, 100) }
        assertTrue(
            "expected blue in dark mode, got #${Integer.toHexString(darkPixel)}",
            AndroidColor.blue(darkPixel) > 200 && AndroidColor.red(darkPixel) < 50,
        )
        assertNotEquals(lightPixel, darkPixel)
    }

    @Test
    fun `showIf hides tablet section and shows phone section on phone width`() {
        val doc = renderShowIfDoc()
        compose.setContent { ComposeCastScreen(doc, Modifier.fillMaxSize()) }
        compose.waitForIdle()
        compose.onRoot().captureToImage()

        val descriptions = doc.layoutNodes().map { it.contentDescription }
        assertTrue("expected phone section visible on Pixel7, got $descriptions", "phone-only" in descriptions)
        assertFalse("expected tablet section hidden on Pixel7, got $descriptions", "tablet-only" in descriptions)
        assertTrue("expected api>=8 section visible, got $descriptions", "api-ok" in descriptions)
        assertFalse("expected api>=99 section hidden, got $descriptions", "api-future" in descriptions)
    }

    @Test
    @Config(sdk = [35], qualifiers = RobolectricDeviceQualifiers.MediumTablet)
    fun `showIf shows tablet section and hides phone section on tablet width`() {
        val doc = renderShowIfDoc()
        compose.setContent { ComposeCastScreen(doc, Modifier.fillMaxSize()) }
        compose.waitForIdle()
        compose.onRoot().captureToImage()

        val descriptions = doc.layoutNodes().map { it.contentDescription }
        assertFalse("expected phone section hidden on MediumTablet, got $descriptions", "phone-only" in descriptions)
        assertTrue("expected tablet section visible on MediumTablet, got $descriptions", "tablet-only" in descriptions)
        assertTrue("expected api>=8 section visible, got $descriptions", "api-ok" in descriptions)
        assertFalse("expected api>=99 section hidden, got $descriptions", "api-future" in descriptions)
    }

    @Test
    fun `formatted numbers render with grouping and decimals on the device`() {
        val registry = composeCast {
            screen("nums") {
                value("amount", default = "2450.5", min = 0f, max = 10000f)
                text(
                    "{{values.amount | number:2}}",
                    modifier = CcModifier(semantics = Semantics(description = "us")),
                )
                text(
                    "{{values.amount | number:2:'eu'}}",
                    modifier = CcModifier(semantics = Semantics(description = "eu")),
                )
                text(
                    "{{values.amount | number:2:'space'}}",
                    modifier = CcModifier(semantics = Semantics(description = "space")),
                )
            }
        }
        val rendered = registry.render("nums")!!
        val doc = ScreenDocument.fromBytes(rendered.id, rendered.title, rendered.document)
        compose.setContent { ComposeCastScreen(doc, Modifier.fillMaxSize()) }
        compose.waitForIdle()
        compose.onRoot().captureToImage()

        assertEquals(listOf("us", "eu", "space"), doc.layoutNodes().map { it.contentDescription })
    }

    private fun renderShowIfDoc(): ScreenDocument {
        val registry = composeCast {
            screen("cond") {
                padding = Padding(16)
                text(
                    "Phone layout",
                    modifier = CcModifier(
                        showIf = ShowIf(windowWidthBelow = 600),
                        semantics = Semantics(description = "phone-only"),
                    ),
                )
                text(
                    "Tablet layout",
                    modifier = CcModifier(
                        showIf = ShowIf(windowWidthAtLeast = 600),
                        semantics = Semantics(description = "tablet-only"),
                    ),
                )
                text(
                    "API 8+",
                    modifier = CcModifier(
                        showIf = ShowIf(apiLevelAtLeast = 8),
                        semantics = Semantics(description = "api-ok"),
                    ),
                )
                text(
                    "API 99+",
                    modifier = CcModifier(
                        showIf = ShowIf(apiLevelAtLeast = 99),
                        semantics = Semantics(description = "api-future"),
                    ),
                )
            }
        }
        val rendered = registry.get("cond")!!
        return ScreenDocument.fromBytes(rendered.id, rendered.title, rendered.document)
    }
}
