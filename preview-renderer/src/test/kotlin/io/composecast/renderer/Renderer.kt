package io.composecast.renderer

import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onRoot
import io.composecast.android.ComposeCastScreen
import io.composecast.android.LayoutNodeBounds
import io.composecast.android.ScreenDocument
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayOutputStream
import java.time.Duration

/** A rendered phone frame and the measured bounds of its semantic nodes in bitmap pixels. */
data class RenderOutput(val png: ByteArray, val width: Int, val height: Int, val nodes: List<LayoutNodeBounds>)

/**
 * Plays Remote Compose documents with sdk-android's [ComposeCastScreen] (the real player, exactly
 * as in the app) and captures them as PNGs. One instance per Robolectric sandbox; call [render]
 * on the test's main thread only.
 */
class Renderer(private val compose: ComposeContentTestRule) {
    private var current by mutableStateOf<Pair<ScreenDocument, Boolean>?>(null)
    private var started = false

    /** Renders [bytes] (an RC document) in light or [darkTheme]; throws [IllegalArgumentException] if they do not decode. */
    fun render(bytes: ByteArray, darkTheme: Boolean = false): ByteArray = renderWithLayout(bytes, darkTheme).png

    /** Renders [bytes] and returns both the PNG and the laid-out semantic node bounds. */
    fun renderWithLayout(bytes: ByteArray, darkTheme: Boolean = false): RenderOutput {
        val document = try {
            ScreenDocument.fromBytes(id = "preview", title = "", bytes = bytes)
        } catch (e: Exception) {
            throw IllegalArgumentException("not a Remote Compose document: ${e.message}", e)
        }
        if (!started) {
            // A fresh player per document+theme (key): no scroll position or state from the previous one.
            compose.setContent {
                current?.let { (doc, dark) ->
                    key(doc, dark) { ComposeCastScreen(doc, Modifier.fillMaxSize(), darkTheme = dark) }
                }
            }
            started = true
        }
        current = document to darkTheme
        compose.waitForIdle()
        // RC animations (gauges, anim() expressions) run on the player's clock: let them finish
        // so the preview shows the end state, not the first frame.
        shadowOf(Looper.getMainLooper()).idleFor(SETTLE)
        compose.waitForIdle()
        val fullBitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val nodes = document.layoutNodes()
        val croppedHeight = contentHeightPx(fullBitmap, nodes)
        val bitmap = if (croppedHeight < fullBitmap.height) {
            Bitmap.createBitmap(fullBitmap, 0, 0, fullBitmap.width, croppedHeight)
        } else {
            fullBitmap
        }
        val png = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        return RenderOutput(
            png = png,
            width = bitmap.width,
            height = bitmap.height,
            nodes = nodes,
        )
    }

    /**
     * Crops empty canvas below the screen's content while keeping at least one phone viewport
     * ([PHONE_VIEWPORT_HEIGHT_PX]). Scans upward from the bottom of [bitmap] against the bottom-left
     * background pixel so untagged content is also preserved.
     */
    private fun contentHeightPx(bitmap: Bitmap, nodes: List<LayoutNodeBounds>): Int {
        val minHeight = PHONE_VIEWPORT_HEIGHT_PX.coerceAtMost(bitmap.height)
        val nodesBottom = nodes.maxOfOrNull { it.bottom } ?: 0
        val bg = bitmap.getPixel(4.coerceAtMost(bitmap.width - 1), bitmap.height - 1)
        var pixelBottom = 0
        var y = bitmap.height - 1
        val stopY = maxOf(minHeight, nodesBottom)
        while (y > stopY) {
            var x = 0
            while (x < bitmap.width) {
                if (bitmap.getPixel(x, y) != bg) {
                    pixelBottom = y + 1
                    break
                }
                x += SCAN_STRIDE_PX
            }
            if (pixelBottom > 0) break
            y -= SCAN_STRIDE_PX
        }
        val contentBottom = maxOf(nodesBottom, pixelBottom)
        if (contentBottom <= minHeight) return minHeight
        return (contentBottom + BOTTOM_MARGIN_PX).coerceIn(minHeight, bitmap.height)
    }

    private companion object {
        val SETTLE: Duration = Duration.ofSeconds(3)
        const val SCAN_STRIDE_PX = 4
        const val BOTTOM_MARGIN_PX = 42
    }
}
