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
import io.composecast.android.ComposeCastHostState
import io.composecast.android.ComposeCastScreen
import io.composecast.android.ScreenDocument
import io.composecast.protocol.Action
import io.composecast.protocol.HostType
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
import io.composecast.protocol.Modifier as CcModifier

/**
 * T-068 / ADR 0042 end to end under Robolectric: host values set from native code update the
 * played document in place (no refetch), and an `Action.Event` carries the document value.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = RobolectricDeviceQualifiers.Pixel7)
class HostBridgeTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `host values update in place and events carry them`() {
        val registry = composeCast {
            screen("test") {
                host("cart", HostType.Float, "0")
                host("user", HostType.Text, "guest")
                text("Cart: {{host.cart | round}} items", style = "h2")
                text("Hello {{host.user}}")
                button(
                    "Open cart",
                    Action.Event("openCart", mapOf("from" to "home"), "{{host.cart}}"),
                    modifier = CcModifier(semantics = Semantics(description = "Open cart")),
                )
            }
        }
        val doc = registry.render("test", RenderContext())!!
        val document = ScreenDocument.fromBytes(doc.id, doc.title, doc.document)
        val hostState = ComposeCastHostState()
        var event: Action.Event? = null
        var eventValue: Any? = null
        compose.setContent {
            ComposeCastScreen(
                document,
                Modifier.fillMaxSize(),
                hostState = hostState,
                onActionValue = { action, value ->
                    if (action is Action.Event) {
                        event = action
                        eventValue = value
                    }
                },
            )
        }
        compose.waitForIdle()
        val before = compose.onRoot().captureToImage().asAndroidBitmap()

        hostState["cart"] = 3
        hostState["user"] = "Ada"
        compose.waitForIdle()
        val after = compose.onRoot().captureToImage().asAndroidBitmap()
        assertTrue("host sets must repaint the shown document in place", diff(before, after) > 0)

        // The RC player lays out while drawing: draw a frame, then tap the button by its
        // merged accessibility text (layoutNodes, T-069) — caption shifts must not break it.
        compose.onRoot().captureToImage()
        val pill = document.layoutNodes().first { "Open cart" in it.contentDescription }
        compose.onRoot().performTouchInput {
            click(Offset((pill.left + pill.right) / 2f, (pill.top + pill.bottom) / 2f))
        }
        compose.waitForIdle()
        assertEquals("openCart", event?.name)
        assertEquals(mapOf("from" to "home"), event?.args)
        assertEquals(3f, eventValue)
    }

    private fun diff(a: Bitmap, b: Bitmap): Int {
        var count = 0
        for (y in 0 until a.height step 4) {
            for (x in 0 until a.width step 4) {
                if (a.getPixel(x, y) != b.getPixel(x, y)) count++
            }
        }
        return count
    }
}
