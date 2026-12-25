package io.composecast.compat

import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import io.composecast.android.ComposeCastScreen
import io.composecast.android.ScreenDocument
import io.composecast.protocol.Action
import io.composecast.protocol.Dimension
import io.composecast.protocol.Padding
import io.composecast.server.sdk.ComponentsBuilder
import io.composecast.server.sdk.DataLoader
import io.composecast.server.sdk.RenderContext
import io.composecast.server.sdk.composeCast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import io.composecast.protocol.Modifier as CcModifier

/**
 * `carousel` (T-106) on the real player: a swipe brings a page to rest exactly at the left edge, a short
 * one brings it back, a second carousel stays put, and a tap reaches the page that is in view.
 * Pages are single-color boxes, so the page at a point is its color.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = RobolectricDeviceQualifiers.Pixel7)
class CarouselTest {
    @get:Rule
    val compose = createComposeRule()

    private val actions = mutableListOf<Action>()

    @Test
    fun `a swipe moves to the next page and stops exactly on it`() {
        show { pages() }
        assertEquals(COLORS[0], leftEdge(50f))
        repeat(COLORS.size - 1) { i ->
            swipe(from = 0.75f, to = 0.15f)
            assertEquals("page ${i + 1} starts at the left edge", COLORS[i + 1], leftEdge(50f))
            assertEquals("page ${i + 1} reaches the right edge", COLORS[i + 1], rightEdge(50f))
        }
        swipe(from = 0.75f, to = 0.15f)
        assertEquals("the last page stays", COLORS.last(), leftEdge(50f))
        swipe(from = 0.2f, to = 0.8f)
        assertEquals("and back", COLORS[COLORS.size - 2], leftEdge(50f))
    }

    @Test
    fun `the content of a page is as wide as the page, also in a card`() {
        val screen = composeCast {
            screen("test") {
                card(modifier = CcModifier(padding = Padding(20))) {
                    carousel(pageFraction = 0.8f, spacing = 10) {
                        repeat(3) { card { button("Go", Action.Event("go$it")) } }
                    }
                }
            }
        }.get("test")!!
        val document = ScreenDocument.fromBytes("test", "t", screen.document!!)
        compose.setContent { ComposeCastScreen(document, Modifier.fillMaxSize(), onAction = { actions += it }) }
        settle()
        val density = compose.density.density
        val width = compose.onRoot().captureToImage().width / density
        val page = (width - 40) * 0.8f
        // Just inside and outside the button's right edge (16 dp card padding), then the next page's button.
        for (x in listOf(20 + page - 20, 20 + page - 8, 20 + page + 10 + 20)) {
            compose.onRoot().performTouchInput { click(Offset(x * density, 60f * density)) }
            settle(millis = 80)
        }
        assertEquals(listOf<Action>(Action.Event("go0"), Action.Event("go1")), actions)
    }

    @Test
    fun `the carousel is as high as its highest page, and no higher`() {
        val long = "A text that needs more than one line, however wide the phone is in the hand. ".repeat(3)
        show {
            page(COLORS[0])
            text(long)
            page(COLORS[1])
            carousel(indicator = false) { listOf("Short", long, "Short").forEach { text(it) } }
            page(COLORS[2])
            text("Tip 1 of 3")
            page(COLORS[0])
            carousel(pageFraction = 0.8f, indicator = false) { repeat(3) { text("Tip $it of 3") } }
            page(COLORS[1])
        }
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        val bands = (0 until image.height).filter { image.getPixel(image.width - 3, it) in COLORS }
        val gaps = bands.zipWithNext { a, b -> b - a - 1 }.filter { it > 0 }
        assertEquals("$gaps", 4, gaps.size)
        assertEquals("long texts", gaps[0].toFloat(), gaps[1].toFloat(), 1f)
        assertEquals("one line each", gaps[2].toFloat(), gaps[3].toFloat(), 1f)
    }

    @Test
    fun `a short slow drag goes back to the page`() {
        show { pages() }
        swipe(from = 0.6f, to = 0.35f, millis = 2000)
        assertEquals(COLORS[0], leftEdge(50f))
        assertEquals(COLORS[0], rightEdge(50f))
    }

    @Test
    fun `peeking pages keep their gap and the last one ends at the right edge`() {
        show { pages(pageFraction = 0.8f, spacing = 20) }
        assertEquals("the next page peeks in", COLORS[1], rightEdge(50f))
        swipe(from = 0.75f, to = 0.25f)
        assertEquals("the gap is not in view", COLORS[1], leftEdge(50f))
        assertEquals(COLORS[2], rightEdge(50f))
        repeat(3) { swipe(from = 0.75f, to = 0.15f) }
        assertEquals(COLORS.last(), rightEdge(50f))
    }

    @Test
    fun `a page caught while it moves still comes to rest on a page`() {
        show { pages() }
        gesture(from = 0.75f, to = 0.15f)
        // No frame in between: the second finger is down while the page is still on its way.
        gesture(from = 0.75f, to = 0.3f)
        settle()
        assertTrue(leftEdge(50f) in COLORS)
        assertEquals(leftEdge(50f), rightEdge(50f))
    }

    @Test
    fun `another carousel and a gallery stay where they are`() {
        show {
            pages()
            pages()
            gallery(spacing = 0) { COLORS.forEach { page(it, CcModifier(width = Dimension.Dp(300))) } }
        }
        swipe(from = 0.75f, to = 0.15f)
        assertEquals(COLORS[1], leftEdge(50f))
        assertEquals(COLORS[0], leftEdge(170f))
        assertEquals(COLORS[0], leftEdge(290f))
    }

    @Test
    fun `an upward drag scrolls the screen and not the carousel`() {
        show {
            pages()
            spacer(2000)
        }
        compose.onRoot().performTouchInput {
            swipe(Offset(width / 2f, 90f * density), Offset(width / 2f, 60f * density), durationMillis = 400)
        }
        settle()
        assertEquals("the page is still at the left edge", COLORS[0], leftEdge(30f))
        assertEquals(COLORS[0], rightEdge(30f))
        assertTrue("the screen has moved up", leftEdge(98f) !in COLORS)
    }

    @Test
    fun `a tap reaches the page in view and a swipe is not a tap`() {
        show {
            carousel {
                COLORS.forEachIndexed { i, color ->
                    page(color, CcModifier(action = Action.Event("page", mapOf("i" to "$i"))))
                }
            }
        }
        swipe(from = 0.75f, to = 0.15f)
        assertEquals(emptyList<Action>(), actions)
        compose.onRoot().performTouchInput { click(Offset(width / 2f, 50f * density)) }
        compose.waitForIdle()
        assertEquals(listOf<Action>(Action.Event("page", mapOf("i" to "1"))), actions)
    }

    @Test
    fun `new live data keeps the page`() {
        var tick = 0
        val registry = composeCast(dataLoader = DataLoader { """{"n": ${++tick}}""" }) {
            screen("test") {
                live(everyMs = 1000)
                data("m", url = "https://example.com/m", cacheSeconds = 0)
                pages()
                text("{{m.n}}")
            }
        }
        val first = registry.render("test", RenderContext())!!
        var document by mutableStateOf(ScreenDocument.fromBytes("test", "t", first.document))
        compose.setContent { ComposeCastScreen(document, Modifier.fillMaxSize()) }
        settle()
        swipe(from = 0.75f, to = 0.15f)
        val next = registry.render("test", RenderContext())!!
        document = ScreenDocument.fromBytes("test", "t", registry.dataUpdate(next, RenderContext()))
        settle()
        assertEquals(COLORS[1], leftEdge(50f))
    }

    private fun ComponentsBuilder.pages(pageFraction: Float = 1f, spacing: Int = 8) =
        carousel(pageFraction = pageFraction, spacing = spacing) { COLORS.forEach { page(it) } }

    private fun ComponentsBuilder.page(color: Int, modifier: CcModifier = CcModifier.NONE) =
        box(modifier.copy(height = Dimension.Dp(100), background = "#%06X".format(color and 0xFFFFFF))) {}

    private fun show(content: ComponentsBuilder.() -> Unit) {
        val screen = composeCast { screen("test") { content() } }.get("test")!!
        val document = ScreenDocument.fromBytes("test", "t", screen.document!!)
        compose.setContent {
            ComposeCastScreen(document, Modifier.fillMaxSize(), onAction = { actions += it })
        }
        settle()
    }

    private fun swipe(from: Float, to: Float, millis: Long = 200) {
        gesture(from, to, millis)
        settle()
    }

    /** A finger moving in [millis], with the frames drawn in between (the page's bounds follow the frames). */
    private fun gesture(from: Float, to: Float, millis: Long = 200) {
        val y = 50f * compose.density.density
        compose.onRoot().performTouchInput { down(Offset(width * from, y)) }
        for (i in 1..STEPS) {
            compose.onRoot().performTouchInput {
                moveTo(Offset(width * (from + (to - from) * i / STEPS), y), delayMillis = millis / STEPS)
            }
            frame()
        }
        compose.onRoot().performTouchInput { up() }
    }

    /** Draws the page's way to rest: the player's time is the wall clock and the looper's (behavior 39). */
    private fun settle(millis: Int = 800) = repeat(millis / FRAME_MS) {
        Thread.sleep(FRAME_MS.toLong())
        frame()
    }

    private fun frame() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(FRAME_MS.toLong()))
        compose.onRoot().captureToImage()
    }

    private fun leftEdge(yDp: Float) = pixel(yDp) { 2 }

    private fun rightEdge(yDp: Float) = pixel(yDp) { it.width - 3 }

    private fun pixel(yDp: Float, x: (Bitmap) -> Int): Int {
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        return image.getPixel(x(image), (yDp * compose.density.density).toInt())
    }

    private companion object {
        const val FRAME_MS = 40
        const val STEPS = 8
        val COLORS = listOf(0xFFFF0000, 0xFF00FF00, 0xFF0000FF, 0xFFFFFF00).map { it.toInt() }
    }
}
