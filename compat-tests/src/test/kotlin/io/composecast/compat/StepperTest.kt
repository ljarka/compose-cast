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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import io.composecast.protocol.Modifier as CcModifier

/** The stepper changes its screen value on the device, by its step, and stops at the range ends. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = RobolectricDeviceQualifiers.Pixel7)
class StepperTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `stepper moves the value by its step within the range`() {
        val registry = composeCast {
            screen("qty") {
                value("qty", default = 4f, min = 0f, max = 5f)
                stepper("qty", step = 0.5f)
                button(
                    "Save",
                    Action.Event("save", value = "{{values.qty}}"),
                    modifier = CcModifier(semantics = Semantics(description = "Save")),
                )
            }
        }
        val rendered = registry.render("qty", RenderContext())!!
        val doc = ScreenDocument.fromBytes(rendered.id, rendered.title, rendered.document)
        val received = mutableListOf<Float>()
        compose.setContent {
            ComposeCastScreen(
                screen = doc,
                modifier = Modifier.fillMaxSize(),
                onActionValue = { _, value -> received += (value as Number).toFloat() },
            )
        }
        compose.waitForIdle()
        compose.onRoot().captureToImage()

        fun tap(desc: String) {
            val n = doc.layoutNodes().first { it.contentDescription == desc }
            compose.onRoot().performTouchInput { click(Offset((n.left + n.right) / 2f, (n.top + n.bottom) / 2f)) }
            compose.waitForIdle()
        }

        tap("Increase")
        tap("Save")
        tap("Increase")
        tap("Increase")
        tap("Increase")
        tap("Save")
        tap("Decrease")
        tap("Save")
        assertEquals(listOf(4.5f, 5f, 4.5f), received)
    }
}
