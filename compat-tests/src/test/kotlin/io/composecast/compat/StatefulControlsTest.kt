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
 * Verifies on-device state transitions for T-017 controls (`switch` + `Action.Event` value delivery)
 * with zero network requests.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = RobolectricDeviceQualifiers.Pixel7)
class StatefulControlsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `toggling a switch updates its bound screen value and delivers it on submit`() {
        val registry = composeCast {
            screen("prefs") {
                value("alerts", default = 1f, min = 0f, max = 1f)
                switch("Push notifications", checked = true, controls = "alerts")
                button(
                    "Save",
                    Action.Event("save", value = "{{values.alerts}}"),
                    modifier = CcModifier(semantics = Semantics(description = "Save")),
                )
            }
        }
        val rendered = registry.render("prefs", RenderContext())!!
        val doc = ScreenDocument.fromBytes(rendered.id, rendered.title, rendered.document)
        val received = mutableListOf<Pair<Action, Any?>>()

        compose.setContent {
            ComposeCastScreen(
                screen = doc,
                modifier = Modifier.fillMaxSize(),
                onActionValue = { action, value -> received += action to value },
            )
        }
        compose.waitForIdle()
        compose.onRoot().captureToImage()

        fun center(desc: String): Offset {
            val n = doc.layoutNodes().first { it.contentDescription == desc }
            return Offset((n.left + n.right) / 2f, (n.top + n.bottom) / 2f)
        }

        // Tap Save before toggling → delivers initial value 1.0f.
        compose.onRoot().performTouchInput { click(center("Save")) }
        compose.waitForIdle()
        assertEquals(1, received.size)
        assertEquals(1f, (received[0].second as Number).toFloat(), 0.01f)

        // Toggle switch → flips alerts from 1f to 0f locally on device.
        compose.onRoot().performTouchInput { click(center("Push notifications")) }
        compose.waitForIdle()

        // Tap Save again → delivers updated value 0.0f.
        compose.onRoot().performTouchInput { click(center("Save")) }
        compose.waitForIdle()
        assertTrue("expected 2 events, got $received", received.size >= 2)
        assertEquals(0f, (received.last().second as Number).toFloat(), 0.01f)
    }
}
