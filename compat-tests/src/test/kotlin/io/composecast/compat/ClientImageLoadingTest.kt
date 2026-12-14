package io.composecast.compat

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.sun.net.httpserver.HttpServer
import io.composecast.android.ComposeCastScreen
import io.composecast.android.ScreenDocument
import io.composecast.protocol.Dimension
import io.composecast.server.sdk.ImageMode
import io.composecast.server.sdk.RenderContext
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
import java.net.InetSocketAddress
import javax.imageio.ImageIO
import io.composecast.protocol.Modifier as CcModifier

/**
 * End-to-end proof of ADR 0049 on the real Remote Compose player: a screen rendered with
 * `RenderContext(clientImages = true)` embeds only 1×1 `USER:image:` placeholders; `ComposeCastScreen`
 * resolves relative URLs against `imageBaseUrl`, loads each image asynchronously via Coil, and
 * injects distinct bitmaps via `setUserLocalBitmap`.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = RobolectricDeviceQualifiers.Pixel7)
class ClientImageLoadingTest {
    @get:Rule
    val compose = createComposeRule()

    private fun solidPng(color: Color): ByteArray {
        val image = BufferedImage(200, 100, BufferedImage.TYPE_INT_RGB)
        with(image.createGraphics()) {
            this.color = color
            fillRect(0, 0, 200, 100)
            dispose()
        }
        return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
    }

    @Test
    fun `clientImages placeholders are loaded by Coil and painted as distinct bitmaps`() {
        val greenBytes = solidPng(Color.GREEN)
        val blueBytes = solidPng(Color.BLUE)
        val hits = java.util.concurrent.CopyOnWriteArrayList<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/media/green.png") { exchange ->
            hits += "/media/green.png"
            exchange.responseHeaders.add("Content-Type", "image/png")
            exchange.sendResponseHeaders(200, greenBytes.size.toLong())
            exchange.responseBody.use { it.write(greenBytes) }
        }
        server.createContext("/media/blue.png") { exchange ->
            hits += "/media/blue.png"
            exchange.responseHeaders.add("Content-Type", "image/png")
            exchange.sendResponseHeaders(200, blueBytes.size.toLong())
            exchange.responseBody.use { it.write(blueBytes) }
        }
        server.start()
        try {
            val port = server.address.port
            val registry = composeCast(imageLoader = { error("server must not fetch in clientImages mode") }) {
                dynamicScreen("client-imgs") {
                    image(
                        "/media/green.png",
                        modifier = CcModifier(width = Dimension.Dp(200), height = Dimension.Dp(100)),
                    )
                    image(
                        "/media/blue.png",
                        modifier = CcModifier(width = Dimension.Dp(200), height = Dimension.Dp(100)),
                    )
                }
            }
            val rendered = registry.render("client-imgs", RenderContext(imageMode = ImageMode.ClientNamed))!!
            val document = ScreenDocument.fromBytes(
                rendered.id,
                rendered.title,
                rendered.document,
                imageBaseUrl = "http://127.0.0.1:$port",
            )
            compose.setContent { ComposeCastScreen(document, Modifier.fillMaxSize()) }

            var greenPixels = 0
            var bluePixels = 0
            val deadline = System.currentTimeMillis() + 5_000L
            while (System.currentTimeMillis() < deadline && (greenPixels <= 100 || bluePixels <= 100)) {
                compose.waitForIdle()
                val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
                greenPixels = countPixels(bitmap, 0xFF00FF00.toInt())
                bluePixels = countPixels(bitmap, 0xFF0000FF.toInt())
                if (greenPixels <= 100 || bluePixels <= 100) Thread.sleep(50)
            }
            assertTrue("expected green image pixels, got $greenPixels (hits=$hits)", greenPixels > 100)
            assertTrue("expected blue image pixels, got $bluePixels (hits=$hits)", bluePixels > 100)
        } finally {
            server.stop(0)
        }
    }

    private fun countPixels(bitmap: android.graphics.Bitmap, argb: Int): Int {
        var count = 0
        for (y in 0 until bitmap.height step 4) {
            for (x in 0 until bitmap.width step 4) {
                if (bitmap.getPixel(x, y) == argb) count++
            }
        }
        return count
    }
}
