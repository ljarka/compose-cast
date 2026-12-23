package io.composecast.compat

import android.graphics.Bitmap
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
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
import io.composecast.server.sdk.DataLoader
import io.composecast.server.sdk.RemoteScreen
import io.composecast.server.sdk.RenderContext
import io.composecast.server.sdk.ScreenBuilder
import io.composecast.server.sdk.composeCast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import io.composecast.protocol.Modifier as CcModifier

/**
 * `model3d` (T-105, ADR 0070) in the real player; how it looks is the golden `model3d.png`
 * ([DemoScreensScreenshotTest]). The model is [GeneratedModel].
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = RobolectricDeviceQualifiers.Pixel7)
class Model3dTest {
    @get:Rule
    val compose = createComposeRule()

    private var shown by mutableStateOf<ScreenDocument?>(null)

    private fun show(screen: RemoteScreen, document: ByteArray = screen.document) {
        val start = shown == null
        shown = ScreenDocument.fromBytes(screen.id, screen.title, document)
        if (start) compose.setContent { shown?.let { ComposeCastScreen(it, Modifier.fillMaxSize()) } }
        compose.waitForIdle()
    }

    /** What is on the screen after a second paint, like on a device (remote-compose.md behavior 39). */
    private fun capture(): Bitmap {
        compose.onRoot().captureToImage()
        compose.mainClock.advanceTimeBy(100)
        compose.waitForIdle()
        return compose.onRoot().captureToImage().asAndroidBitmap()
    }

    private fun render(block: ScreenBuilder.() -> Unit): RemoteScreen =
        composeCast(GeneratedImage) { screen("m", block) }.render("m", RenderContext())!!

    /** The box around everything that is not background, in px of the top-left [width] × [height] dp. */
    private fun Bitmap.drawn(width: Int, height: Int): Bounds {
        val density = compose.density.density
        val (w, h) = (width * density).toInt() to (height * density).toInt()
        val pixels = IntArray(w * h).also { getPixels(it, 0, w, 0, 0, w, h) }
        val background = getPixel(getWidth() - 1, getHeight() - 1)
        val drawn = pixels.indices.filter { pixels[it] != background }
        assertTrue("nothing was drawn", drawn.isNotEmpty())
        return Bounds(
            left = drawn.minOf { it % w } / w.toFloat(),
            top = drawn.first() / w / h.toFloat(),
            right = 1 - (drawn.maxOf { it % w } + 1) / w.toFloat(),
            bottom = 1 - (drawn.last() / w + 1) / h.toFloat(),
        )
    }

    /** Free space on each side, as a part of the canvas. */
    private data class Bounds(val left: Float, val top: Float, val right: Float, val bottom: Float)

    @Test
    fun `the whole model fits a wide, a square and a narrow box at every angle`() {
        for ((width, height) in listOf(400 to 100, 200 to 200, 90 to 400)) {
            for (angle in listOf(0, 90, 215)) {
                show(
                    render {
                        model3d(
                            "https://example.com/mug.glb",
                            alt = "A mug",
                            rotation = "$angle",
                            modifier = CcModifier(width = Dimension.Dp(width), height = Dimension.Dp(height)),
                        )
                    },
                )
                val free = capture().drawn(width, height)
                val what = "$width × $height dp at $angle°: $free"
                assertTrue(what, listOf(free.left, free.top, free.right, free.bottom).all { it > 0.005f })
                // It also uses the room there is: the tighter direction is mostly filled.
                val used = maxOf(1 - free.left - free.right, 1 - free.top - free.bottom)
                assertTrue(what, used > 0.7f)
            }
        }
    }

    @Test
    fun `a sideways drag turns the model and does not trigger its action, a tap does`() {
        val screen = render {
            model3d(
                "https://example.com/mug.glb",
                alt = "A mug",
                modifier = CcModifier(height = Dimension.Dp(HEIGHT_DP), action = Action.Navigate("m")),
            )
        }
        val actions = mutableListOf<Action>()
        val document = ScreenDocument.fromBytes(screen.id, screen.title, screen.document)
        compose.setContent { ComposeCastScreen(document, Modifier.fillMaxSize(), onAction = { actions += it }) }
        compose.waitForIdle()
        val before = capture()
        val y = HEIGHT_DP / 2 * compose.density.density
        compose.onRoot().performTouchInput {
            swipe(Offset(width * 0.3f, y), Offset(width * 0.8f, y), durationMillis = 300)
        }
        compose.mainClock.advanceTimeBy(1000)
        val after = capture()
        assertTrue("the handle moved", difference(before, after) > 5_000)
        assertEquals("a drag is no tap", emptyList<Action>(), actions)

        compose.onRoot().performTouchInput {
            down(Offset(width / 2f, y))
            up()
        }
        compose.mainClock.advanceTimeBy(1000)
        compose.waitForIdle()
        assertEquals(listOf(Action.Navigate("m")), actions)
    }

    @Test
    fun `live data turns the model with a data update`() {
        var degrees = 0
        val registry = composeCast(GeneratedImage, DataLoader { """{"heading": $degrees}""" }) {
            screen("m") {
                live(everyMs = 500)
                data("ship", url = "https://example.com/ship", cacheSeconds = 0)
                model3d("https://example.com/mug.glb", alt = "A mug", rotation = "{{ship.heading}}")
            }
        }
        val first = registry.render("m", RenderContext())!!
        show(first)
        val before = capture()

        degrees = 120
        val second = registry.render("m", RenderContext())!!
        val update = registry.dataUpdate(second, RenderContext())
        assertTrue("${update.size} of ${first.document.size} bytes", update.size < first.document.size / 10)
        show(second, update)
        val updated = capture()
        assertTrue("the model turned", difference(before, updated) > 5_000)

        // The same picture as the full document at that angle.
        show(second)
        assertEquals(0, difference(updated, capture()))
    }

    private fun difference(a: Bitmap, b: Bitmap): Int {
        val (w, h) = a.width to a.height
        val (x, y) = IntArray(w * h) to IntArray(w * h)
        a.getPixels(x, 0, w, 0, 0, w, h)
        b.getPixels(y, 0, w, 0, 0, w, h)
        return x.indices.count { x[it] != y[it] }
    }

    private companion object {
        const val HEIGHT_DP = 300
    }
}
