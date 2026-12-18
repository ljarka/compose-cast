package io.composecast.compat

import android.graphics.Bitmap
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import io.composecast.android.ComposeCastScreen
import io.composecast.android.ScreenDocument
import io.composecast.protocol.Action
import io.composecast.protocol.Semantics
import io.composecast.server.sdk.RenderContext
import io.composecast.server.sdk.composeCast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit
import io.composecast.protocol.Modifier as CcModifier

/**
 * Verifies on-device state transitions for T-017 controls (`switch` + `Action.Event` value delivery)
 * with zero network requests.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = RobolectricDeviceQualifiers.Pixel7)
class StatefulControlsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `toggling a switch updates its bound screen value and delivers it on submit`() {
        val registry = composeCast {
            screen("prefs") {
                value("alerts", default = 1f, min = 0f, max = 1f)
                switch("Push notifications", checked = true, controls = "alerts")
                button(
                    "Save",
                    Action.Event("save", value = "{{values.alerts}}"),
                    modifier = CcModifier(semantics = Semantics(description = "Save")),
                )
            }
        }
        val rendered = registry.render("prefs", RenderContext())!!
        val doc = ScreenDocument.fromBytes(rendered.id, rendered.title, rendered.document)
        val received = mutableListOf<Pair<Action, Any?>>()

        compose.setContent {
            ComposeCastScreen(
                screen = doc,
                modifier = Modifier.fillMaxSize(),
                onActionValue = { action, value -> received += action to value },
            )
        }
        compose.waitForIdle()
        compose.onRoot().captureToImage()

        fun center(desc: String): Offset {
            val n = doc.layoutNodes().first { it.contentDescription == desc }
            return Offset((n.left + n.right) / 2f, (n.top + n.bottom) / 2f)
        }

        // Tap Save before toggling → delivers initial value 1.0f.
        compose.onRoot().performTouchInput { click(center("Save")) }
        compose.waitForIdle()
        assertEquals(1, received.size)
        assertEquals(1f, (received[0].second as Number).toFloat(), 0.01f)

        // Toggle switch → flips alerts from 1f to 0f locally on device.
        compose.onRoot().performTouchInput { click(center("Push notifications")) }
        compose.waitForIdle()

        // Tap Save again → delivers updated value 0.0f.
        compose.onRoot().performTouchInput { click(center("Save")) }
        compose.waitForIdle()
        assertTrue("expected 2 events, got $received", received.size >= 2)
        assertEquals(0f, (received.last().second as Number).toFloat(), 0.01f)
    }

    /**
     * The thumb slides: right after the tap it passes positions between start and end (behavior 33:
     * `anim()` on a bare variable jumps). Measured as the thumb's right edge (first white pixel
     * from the track's end in the row's middle line), so the row's ripple does not count as
     * movement. Robolectric frames follow the looper clock, so the frames are deterministic.
     */
    @Test
    fun `switch thumb slides between states`() {
        val doc = render { switch("Push notifications", checked = true) }
        val node = doc.layoutNodes().first { it.contentDescription == "Push notifications" }
        val thumbX = { b: Bitmap ->
            val y = (node.top + node.bottom) / 2
            // From the track's end leftwards: track color, then the thumb's right edge.
            (node.right - 2 downTo b.width / 2).firstOrNull { b.getPixel(it, y) == WHITE } ?: -1
        }

        val start = thumbX(capture())
        compose.onRoot().performTouchInput { click(node.center()) }
        val positions = (1..20).map {
            ShadowLooper.idleMainLooper(FRAME_MS, TimeUnit.MILLISECONDS)
            thumbX(capture())
        }
        val end = positions.last()
        assertTrue("thumb did not move: $start -> $end", start > end && end >= 0)
        assertTrue(
            "no in-between position, the thumb jumped: $positions",
            positions.any {
                it in (end + 1) until start
            },
        )
    }

    /** The checkbox fills gradually: the box center passes colors between empty and checked. */
    @Test
    fun `checkbox fills gradually`() {
        val doc = render { checkbox("Beta features") }
        assertControlAnimates(doc, tap = "Beta features", sample = "Beta features")
    }

    /**
     * The newly selected radio's dot grows: its width (pixels of the final dot color on the middle
     * line, inside the ring) passes values between 0 and full.
     */
    @Test
    fun `radio dot grows gradually`() {
        val doc = render { radioGroup(listOf("Standard", "Express"), selected = 0) }
        val nodes = doc.layoutNodes()
        val row = nodes.first { it.contentDescription == "Express" }
        val density = compose.density.density
        val cx = row.left + (CONTROL_CENTER_DP * density).toInt()
        val y = (row.top + row.bottom) / 2
        val inner = (RADIO_INSIDE_RING_DP * density).toInt()
        val dotWidth = { b: Bitmap, color: Int -> (cx - inner..cx + inner).count { b.getPixel(it, y) == color } }

        compose.onRoot().performTouchInput { click(row.center()) }
        val frames = (1..20).map {
            ShadowLooper.idleMainLooper(FRAME_MS, TimeUnit.MILLISECONDS)
            capture()
        }
        val dotColor = frames.last().getPixel(cx, y)
        val widths = frames.map { dotWidth(it, dotColor) }
        val full = widths.last()
        assertTrue("no dot after selecting: $widths", full > 0)
        assertTrue("no in-between dot size, it jumped: $widths", widths.any { it in 1 until full })
    }

    /** The tab indicator slides: its left edge passes positions between the old and the new tab. */
    @Test
    fun `tab indicator slides to the selected tab`() {
        val doc = render {
            tabs {
                tab("Overview") { text("One") }
                tab("Specs") { text("Two") }
                tab("Reviews") { text("Three") }
            }
        }
        val nodes = doc.layoutNodes()
        val reviews = nodes.first { it.contentDescription == "Reviews" }
        // Inside the 2 dp indicator strip, below the 1 dp idle line.
        val y = reviews.bottom + (INDICATOR_SAMPLE_DP * compose.density.density).toInt()
        assertLeftEdgeSlides(tap = reviews, y = y, fromX = 0)
    }

    /** The segmented control's pill slides: its left edge passes positions between the segments. */
    @Test
    fun `segmented pill slides to the selected segment`() {
        val doc = render { segmented(listOf("Day", "Week", "Month"), selected = 0) }
        val nodes = doc.layoutNodes()
        val day = nodes.first { it.contentDescription == "Day" }
        val month = nodes.first { it.contentDescription == "Month" }
        // The pill's top band (above the labels' text) on the segmented control's middle line.
        assertLeftEdgeSlides(
            tap = month,
            y = day.top + (PILL_SAMPLE_DP * compose.density.density).toInt(),
            fromX = day.left,
        )
    }

    /**
     * Taps [tap], then tracks the left edge of the color that ends up under [tap]'s center at line
     * [y] (first pixel of that color from [fromX]); some frame must be between start and end.
     */
    private fun assertLeftEdgeSlides(tap: io.composecast.android.LayoutNodeBounds, y: Int, fromX: Int) {
        val before = capture()
        compose.onRoot().performTouchInput { click(tap.center()) }
        val frames = (1..20).map {
            ShadowLooper.idleMainLooper(FRAME_MS, TimeUnit.MILLISECONDS)
            capture()
        }
        val color = frames.last().getPixel((tap.left + tap.right) / 2, y)
        val edge = { b: Bitmap -> (fromX until b.width).firstOrNull { b.getPixel(it, y) == color } ?: -1 }
        val start = edge(before)
        val edges = frames.map(edge)
        val end = edges.last()
        assertTrue("edge did not move: $start -> $end", start in 0 until end)
        assertTrue("no in-between position, it jumped: $start $edges", edges.any { it in (start + 1) until end })
    }

    /**
     * Taps [tap] and samples the pixel at the center of [sample]'s control (11 dp from the row's
     * start: checkbox and radio are 22 dp) every frame; some frame must be neither the start nor the
     * end color (behavior 33).
     */
    private fun assertControlAnimates(doc: ScreenDocument, tap: String, sample: String) {
        val nodes = doc.layoutNodes()
        val row = nodes.first { it.contentDescription == sample }
        val density = compose.density.density
        val x = row.left + (CONTROL_CENTER_DP * density).toInt()
        val y = (row.top + row.bottom) / 2
        val start = capture().getPixel(x, y)
        compose.onRoot().performTouchInput { click(nodes.first { it.contentDescription == tap }.center()) }
        val colors = (1..20).map {
            ShadowLooper.idleMainLooper(FRAME_MS, TimeUnit.MILLISECONDS)
            capture().getPixel(x, y)
        }
        val end = colors.last()
        val hex = colors.joinToString { Integer.toHexString(it) }
        assertTrue("control did not change: ${Integer.toHexString(start)}", start != end)
        assertTrue("no in-between color, it jumped: $hex", colors.any { it != start && it != end })
    }

    /**
     * Toggling a control must not move or resize anything else. With `animationId = 0` on every
     * branch (T-084 regression, behavior 32) the controls shared one measure and a toggle grew the
     * segmented control and collapsed the button below.
     */
    @Test
    fun `toggling a switch keeps the rest of the layout`() {
        val doc = render {
            segmented(listOf("Day", "Week", "Month"), selected = 1)
            switch("Push notifications", checked = true)
            checkbox("Beta features")
            button("Save", Action.Event("save"), modifier = CcModifier(semantics = Semantics(description = "Save")))
        }
        val save = doc.layoutNodes().first { it.contentDescription == "Save" }
        val sw = doc.layoutNodes().first { it.contentDescription == "Push notifications" }
        val below = { b: Bitmap -> Bitmap.createBitmap(b, 0, sw.bottom, b.width, save.bottom - sw.bottom) }
        val above = { b: Bitmap -> Bitmap.createBitmap(b, 0, 0, b.width, sw.top) }

        val before = capture()
        compose.onRoot().performTouchInput { click(sw.center()) }
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS)
        val after = capture()
        assertTrue("controls above the switch changed", above(before).sameAs(above(after)))
        assertTrue("controls below the switch changed", below(before).sameAs(below(after)))
    }

    private fun render(content: io.composecast.server.sdk.ScreenBuilder.() -> Unit): ScreenDocument {
        val rendered = composeCast { screen("s", content) }.render("s", RenderContext())!!
        val doc = ScreenDocument.fromBytes(rendered.id, rendered.title, rendered.document)
        compose.setContent { ComposeCastScreen(screen = doc, modifier = Modifier.fillMaxSize()) }
        compose.waitForIdle()
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS)
        compose.onRoot().captureToImage()
        return doc
    }

    private fun io.composecast.android.LayoutNodeBounds.center() = Offset((left + right) / 2f, (top + bottom) / 2f)

    private fun capture(): Bitmap = compose.onRoot().captureToImage().asAndroidBitmap()

    private companion object {
        const val FRAME_MS = 20L
        const val WHITE = 0xFFFFFFFF.toInt()
        const val CONTROL_CENTER_DP = 11f
        const val RADIO_INSIDE_RING_DP = 8f
        const val INDICATOR_SAMPLE_DP = 1.5f
        const val PILL_SAMPLE_DP = 2f
    }
}
