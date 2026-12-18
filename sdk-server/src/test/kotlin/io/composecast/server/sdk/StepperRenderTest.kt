package io.composecast.server.sdk

import io.composecast.server.sdk.render.stepDigits
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** `stepper`, the segmented `gauge` / `progress` and `buttonGroup` (after Wear remote-material3). */
class StepperRenderTest {

    private fun render(block: ScreenBuilder.() -> Unit): String =
        composeCast { screen("s") { block() } }.render("s")!!.describe()

    @Test
    fun `stepper buttons write clamped expressions to the screen value`() {
        val dump = render {
            value("qty", default = 1f, min = 0f, max = 10f)
            stepper("qty")
        }
        // One click expression per button, evaluated on the device (no server round-trip).
        assertEquals(2, Regex("ValueFloatExpressionChange").findAll(dump).count(), dump)
        assertTrue("value:qty" in dump, "the value must be a named variable:\n$dump")
        assertTrue("TextFromFloat" in dump, dump)
        assertTrue("RippleModifier" !in dump, "a press morph instead of a ripple:\n$dump")
    }

    @Test
    fun `a value written on the device is its own variable, not a shared constant`() {
        // remoteFloat(0f) is cached by value: a switch writing a value defaulting to 0 would also
        // move every other 0 constant (the canvas origins) if the value were one of them.
        val dump = render {
            value("alerts", default = 0f, min = 0f, max = 1f)
            switch("Alerts", controls = "alerts")
        }
        assertTrue("value:alerts" in dump, dump)
    }

    @Test
    fun `segmented gauge and progress draw one track and one fill per segment`() {
        val dump = render {
            value("steps", default = 2f, min = 0f, max = 5f)
            gauge("{{values.steps}}", max = 5f, segments = 5)
            progress("{{values.steps}}", max = 5f, segments = 5)
        }
        assertEquals(10, Regex("DrawArc").findAll(dump).count(), dump)
        // 5 tracks + 5 clipped fills.
        assertEquals(10, Regex("DrawRoundRect").findAll(dump).count(), dump)
    }

    @Test
    fun `the number shows as many decimals as the step has`() {
        assertEquals(0, stepDigits(1f))
        assertEquals(0, stepDigits(5f))
        assertEquals(1, stepDigits(0.5f))
        assertEquals(2, stepDigits(0.25f))
    }

    @Test
    fun `a button group sizes its buttons by expressions and presses without layout animation`() {
        val dump = render {
            buttonGroup {
                button("Back", io.composecast.protocol.Action.Reload)
                button("Play", io.composecast.protocol.Action.Reload)
                button("Next", io.composecast.protocol.Action.Reload)
            }
        }
        assertTrue("Width(EXACT, 0.0)" !in dump, "a width expression was not written:\n$dump")
        assertEquals(3, Regex("button-group-press:").findAll(dump).count(), dump)
        assertTrue("TouchDown" in dump, dump)
    }
}
