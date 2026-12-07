package io.composecast.compat

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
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
import io.composecast.server.demoScreens
import io.composecast.server.sdk.RenderContext
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** T-049: a tap on a custom component (raw RC JSON `hostAction`) reaches the app as our [Action]. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = RobolectricDeviceQualifiers.Pixel7)
class CustomComponentTapTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `tapping parcel tiles navigates to their screens`() {
        val screen = demoScreens(imageLoader = GeneratedImage).render("custom", RenderContext())!!
        val document = ScreenDocument.fromBytes(screen.id, screen.title, screen.document)
        val actions = mutableListOf<Action>()
        compose.setContent { ComposeCastScreen(document, Modifier.fillMaxSize(), onAction = { actions += it }) }
        compose.waitForIdle()
        // The RC player lays components out while drawing: draw a frame before tapping.
        compose.onRoot().captureToImage()
        // Locate tiles by their merged accessibility text (layoutNodes, T-069): caption shifts
        // must not break the taps.
        val nodes = document.layoutNodes()
        fun center(desc: String): Offset {
            val n = nodes.first { desc in it.contentDescription }
            return Offset((n.left + n.right) / 2f, (n.top + n.bottom) / 2f)
        }
        compose.onRoot().performTouchInput { click(center("Paczka w drodze")) }
        compose.onRoot().performTouchInput { click(center("Zamówienia")) }
        compose.waitForIdle()
        assertEquals(listOf<Action>(Action.Navigate("data"), Action.Navigate("dashboard")), actions)
    }

    @Test
    fun `tapping the designed promo card's button runs its action, the rest of the card does not`() {
        val screen = demoScreens(imageLoader = GeneratedImage).render("custom", RenderContext())!!
        val document = ScreenDocument.fromBytes(screen.id, screen.title, screen.document)
        val actions = mutableListOf<Action>()
        compose.setContent { ComposeCastScreen(document, Modifier.fillMaxSize(), onAction = { actions += it }) }
        compose.waitForIdle()
        compose.onRoot().captureToImage()
        // The card wrapper carries a semantics description; the pill's tap area sits at the
        // design's fixed offsets (promo-card.json: rect 20,108 120x36 dp inside the 360x160 card).
        val card = document.layoutNodes().first { "Free delivery" in it.contentDescription }
        val density = compose.density.density
        fun at(x: Float, y: Float) = Offset(card.left + x * density, card.top + y * density)
        // T-057: only the design's tap area (the "Send now" pill) has the action; the title and
        // the card right of the pill do not.
        compose.onRoot().performTouchInput { click(at(30f, 30f)) } // title
        compose.onRoot().performTouchInput { click(at(160f, 126f)) } // right of the pill
        compose.onRoot().performTouchInput { click(at(80f, 126f)) } // the pill
        compose.waitForIdle()
        assertEquals(listOf<Action>(Action.Navigate("data")), actions)
    }
}
