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
import io.composecast.protocol.Action
import io.composecast.protocol.ButtonVariant
import io.composecast.protocol.Semantics
import io.composecast.server.sdk.RenderContext
import io.composecast.server.sdk.composeCast
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit
import io.composecast.protocol.Modifier as CcModifier

/**
 * `variant: expressive` (owner 2026-12-18): a pill at rest (it becomes a rounded square while
 * pressed, checked on the emulator, ADR 0053). Sampled 4 dp in from the top-left corner: outside a
 * pill, inside an 8 dp corner.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = RobolectricDeviceQualifiers.Pixel7)
class ExpressiveButtonTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `an expressive button is a pill at rest`() {
        val rendered = composeCast {
            screen("s") {
                button(
                    "Expressive",
                    Action.Event("tap"),
                    variant = ButtonVariant.Expressive,
                    modifier = CcModifier(semantics = Semantics(description = "Expressive")),
                )
            }
        }.render("s", RenderContext())!!
        val doc = ScreenDocument.fromBytes(rendered.id, rendered.title, rendered.document)
        compose.setContent { ComposeCastScreen(screen = doc, modifier = Modifier.fillMaxSize()) }
        compose.waitForIdle()
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS)
        compose.onRoot().captureToImage()
        val node = doc.layoutNodes().first { it.contentDescription == "Expressive" }
        val inset = (CORNER_SAMPLE_DP * compose.density.density).toInt()
        val corner = { b: Bitmap -> b.getPixel(node.left + inset, node.top + inset) }
        val center = { b: Bitmap -> b.getPixel((node.left + node.right) / 2, node.top + inset) }
        fun capture() = compose.onRoot().captureToImage().asAndroidBitmap()

        val rest = capture()
        assertNotEquals("the corner is outside the pill at rest", center(rest), corner(rest))
        // The press (rounded square) is not tested here: a touch-started animation depends on the
        // player's frame clock, which Robolectric's looper does not model (behavior 33c, ADR 0053;
        // FreshClockPlayer is off here), so its frames were flaky. Checked on the emulator.
    }

    private companion object {
        const val CORNER_SAMPLE_DP = 4f
    }
}
