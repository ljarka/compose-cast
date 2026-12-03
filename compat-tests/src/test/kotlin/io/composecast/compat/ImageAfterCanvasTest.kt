package io.composecast.compat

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
import io.composecast.protocol.DesignElement
import io.composecast.protocol.DesignElementType
import io.composecast.protocol.Dimension
import io.composecast.server.sdk.CustomComponents
import io.composecast.server.sdk.ImageLoader
import io.composecast.server.sdk.composeCast
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import io.composecast.protocol.Modifier as CcModifier

/**
 * RC `ImageLayout` draws an alpha-1 image with the paint an earlier canvas left behind: a custom
 * component whose last fill was `#00000000` made every later image invisible (owner's `inpost`
 * screen, 2026-12-03; docs/remote-compose.md behavior 22). The renderer writes images with an alpha
 * just below 1, which resets the paint.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = RobolectricDeviceQualifiers.Pixel7)
class ImageAfterCanvasTest {
    @get:Rule
    val compose = createComposeRule()

    private val red = ImageLoader {
        val image = BufferedImage(200, 100, BufferedImage.TYPE_INT_RGB)
        with(image.createGraphics()) {
            color = Color.RED
            fillRect(0, 0, 200, 100)
            dispose()
        }
        ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
    }

    @Test
    fun `an image after a custom component ending with a transparent fill is visible`() {
        val definition = ComponentJson.decode(
            ComponentJson.encode(
                ComponentDefinition(
                    id = "clear-tile",
                    rcVersion = CustomComponents.RC_VERSION,
                    design = ComponentDesign(
                        width = 100f,
                        height = 40f,
                        elements = listOf(
                            DesignElement(
                                id = "bg",
                                type = DesignElementType.Rect,
                                w = 100f,
                                h = 40f,
                                fill = "#FF2A2A2A",
                            ),
                            DesignElement(
                                id = "clear",
                                type = DesignElementType.Rect,
                                w = 50f,
                                h = 20f,
                                fill = "#00000000",
                            ),
                        ),
                    ),
                ),
            ),
            "test",
        )
        val registry = composeCast(red) {
            component(definition)
            screen("s") {
                custom("clear-tile")
                image(
                    "https://example.test/red.png",
                    modifier = CcModifier(width = Dimension.Dp(200), height = Dimension.Dp(100)),
                )
            }
        }
        val rendered = registry.get("s")!!
        val document = ScreenDocument.fromBytes(rendered.id, rendered.title, rendered.document)
        compose.setContent { ComposeCastScreen(document, Modifier.fillMaxSize()) }
        compose.waitForIdle()
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()

        var redPixels = 0
        for (y in 0 until bitmap.height step 4) {
            for (x in 0 until bitmap.width step 4) {
                if (bitmap.getPixel(x, y) == 0xFFFF0000.toInt()) redPixels++
            }
        }
        assertTrue("the red image is drawn (red pixels: $redPixels)", redPixels > 100)
    }
}
