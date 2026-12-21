package io.composecast.compat

import android.graphics.Bitmap
import androidx.compose.foundation.layout.fillMaxSize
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
import com.github.takahirom.roborazzi.captureRoboImage
import io.composecast.android.ComposeCastScreen
import io.composecast.android.ScreenDocument
import io.composecast.protocol.DonutSegment
import io.composecast.server.sdk.RenderContext
import io.composecast.server.sdk.composeCast
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import android.graphics.Color as AndroidColor

/**
 * `donut` (T-096): segments bound to screen values share the ring and follow a slider on the
 * device. Two values of 50 out of a total of 100: the first (red) covers the right half, the
 * second (blue) the left. Dragging the first to 0 leaves 50 of 100: blue moves to the right half
 * and the left half shows the track.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = RobolectricDeviceQualifiers.Pixel7)
class DonutTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `donut segments follow a slider on the device`() {
        val registry = composeCast {
            screen("donut") {
                value("a", default = 50f, min = 0f, max = 100f)
                value("b", default = 50f, min = 0f, max = 100f)
                donut(
                    segments = listOf(
                        DonutSegment("{{values.a}}", "#FF0000"),
                        DonutSegment("{{values.b}}", "#0000FF"),
                    ),
                    total = 100f,
                    showTotal = true,
                    unit = "%",
                    caption = "Allocation",
                    trackColor = "#00FF00",
                    size = SIZE_DP,
                    thickness = THICKNESS_DP,
                )
                slider("a")
            }
        }
        val rendered = registry.render("donut", RenderContext())!!
        val doc = ScreenDocument.fromBytes(rendered.id, rendered.title, rendered.document)
        compose.setContent { ComposeCastScreen(doc, Modifier.fillMaxSize()) }
        compose.waitForIdle()
        val density = compose.density.density

        val before = compose.onRoot().captureToImage().asAndroidBitmap()
        assertColor(before, right(density), "red", ::isRed)
        assertColor(before, left(density), "blue", ::isBlue)

        val sliderY = (SIZE_DP + SLIDER_CENTER_DP) * density
        compose.onRoot().performTouchInput {
            swipe(start = Offset(width / 2f, sliderY), end = Offset(-50f, sliderY), durationMillis = 200)
        }
        compose.mainClock.advanceTimeBy(1000)
        compose.waitForIdle()

        val after = compose.onRoot().captureToImage().asAndroidBitmap()
        assertColor(after, right(density), "blue", ::isBlue)
        assertColor(after, left(density), "green track", ::isGreen)
    }

    // Without a frame the arcs' center line is half a stroke in from the edge.
    @Test
    fun `allocation donut with frames`() {
        val registry = composeCast {
            screen("allocation") {
                value("a", default = 40f, min = 0f, max = 100f)
                value("b", default = 20f, min = 0f, max = 100f)
                value("c", default = 15f, min = 0f, max = 100f)
                value("d", default = 10f, min = 0f, max = 100f)
                value("e", default = 10f, min = 0f, max = 100f)
                value("f", default = 5f, min = 0f, max = 100f)
                donut(
                    segments = listOf(
                        DonutSegment("{{values.a}}", "#FFB800"),
                        DonutSegment("{{values.b}}", "#EB6E00"),
                        DonutSegment("{{values.c}}", "#8E4AA8"),
                        DonutSegment("{{values.d}}", "#1E96FC"),
                        DonutSegment("{{values.e}}", "#00B84D"),
                        DonutSegment("{{values.f}}", "#008B82"),
                    ),
                    total = 100f,
                    showTotal = true,
                    unit = "%",
                    caption = "Alokacji",
                    labelColor = "#1E9E4A",
                    frameColor = "#F2F4F7",
                    size = 236,
                    thickness = 9,
                )
            }
        }
        val rendered = registry.render("allocation", RenderContext())!!
        val doc = ScreenDocument.fromBytes(rendered.id, rendered.title, rendered.document)
        compose.setContent { ComposeCastScreen(doc, Modifier.fillMaxSize()) }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/donut-allocation.png")
    }

    private fun right(density: Float) = Offset((SIZE_DP - THICKNESS_DP / 2f) * density, SIZE_DP / 2f * density)

    private fun left(density: Float) = Offset(THICKNESS_DP / 2f * density, SIZE_DP / 2f * density)

    private fun assertColor(bitmap: Bitmap, at: Offset, name: String, check: (Int) -> Boolean) {
        val pixel = bitmap.getPixel(at.x.toInt(), at.y.toInt())
        assertTrue("expected $name at $at, got #${Integer.toHexString(pixel)}", check(pixel))
    }

    private fun isRed(p: Int) = AndroidColor.red(p) > 200 && AndroidColor.blue(p) < 60 && AndroidColor.green(p) < 60

    private fun isBlue(p: Int) = AndroidColor.blue(p) > 200 && AndroidColor.red(p) < 60 && AndroidColor.green(p) < 60

    private fun isGreen(p: Int) = AndroidColor.green(p) > 200 && AndroidColor.red(p) < 60 && AndroidColor.blue(p) < 60

    private companion object {
        const val SIZE_DP = 200
        const val THICKNESS_DP = 16
        const val SLIDER_CENTER_DP = 22
    }
}
