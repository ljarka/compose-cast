package io.composecast.compat

import android.graphics.Bitmap
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import io.composecast.android.ComposeCastScreen
import io.composecast.android.ScreenDocument
import io.composecast.protocol.ComponentDefinition
import io.composecast.protocol.ComponentDesign
import io.composecast.protocol.ComponentJson
import io.composecast.protocol.DesignAnchor
import io.composecast.protocol.DesignElement
import io.composecast.protocol.DesignElementType
import io.composecast.protocol.DesignWidthMode
import io.composecast.server.sdk.CustomComponents
import io.composecast.server.sdk.composeCast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A designed component's width on the phone (owner 2026-12-05): `fill` (default) stretches to its
 * place, `wrap` is exactly the design width (RC JSON `width` modifier). The design is an 80×80 dp
 * red square anchored to stretch, so under `fill` it grows to the screen width.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = RobolectricDeviceQualifiers.Pixel7)
class DesignWidthModeTest {
    @get:Rule
    val compose = createComposeRule()

    private fun render(mode: DesignWidthMode): Bitmap {
        val definition = ComponentJson.decode(
            ComponentJson.encode(
                ComponentDefinition(
                    id = "square",
                    rcVersion = CustomComponents.RC_VERSION,
                    design = ComponentDesign(
                        width = 80f,
                        height = 80f,
                        widthMode = mode,
                        elements = listOf(
                            DesignElement(
                                id = "bg",
                                type = DesignElementType.Rect,
                                w = 80f,
                                h = 80f,
                                anchor = DesignAnchor.Stretch,
                                fill = "#FFFF0000",
                            ),
                        ),
                    ),
                ),
            ),
            "test",
        )
        val registry = composeCast {
            component(definition)
            screen("s") { custom("square") }
        }
        val rendered = registry.get("s")!!
        val document = ScreenDocument.fromBytes(rendered.id, rendered.title, rendered.document)
        compose.setContent { ComposeCastScreen(document, Modifier.fillMaxSize()) }
        compose.waitForIdle()
        return compose.onRoot().captureToImage().asAndroidBitmap()
    }

    /** Red pixels in the row through the middle of the red square. */
    private fun redWidth(bitmap: Bitmap): Int {
        val red = 0xFFFF0000.toInt()
        val y = (0 until bitmap.height).first { y -> (0 until bitmap.width).any { bitmap.getPixel(it, y) == red } } +
            (40f * compose.density.density).toInt()
        return (0 until bitmap.width).count { bitmap.getPixel(it, y) == red }
    }

    @Test
    fun `wrap is exactly the design width`() {
        val width = redWidth(render(DesignWidthMode.Wrap))
        assertEquals((80f * compose.density.density).toDouble(), width.toDouble(), 2.0)
    }

    @Test
    fun `fill stretches to its place`() {
        val bitmap = render(DesignWidthMode.Fill)
        val width = redWidth(bitmap)
        assertTrue("fill: $width px of ${bitmap.width}", width > bitmap.width / 2)
    }
}
