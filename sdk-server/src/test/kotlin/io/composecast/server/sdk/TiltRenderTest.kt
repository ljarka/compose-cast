package io.composecast.server.sdk

import io.composecast.protocol.Gradient
import io.composecast.protocol.Offset
import io.composecast.protocol.Tilt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import io.composecast.protocol.Modifier as CcModifier

/** `modifier.tilt` (T-107, ADR 0072): what the document says; how it moves is checked in compat-tests. */
class TiltRenderTest {
    @Test
    fun `a shift is an offset modifier and needs no layer`() {
        val dump = render(CcModifier(tilt = Tilt(shift = 12f), translate = Offset(3f, 0f)))
        assertEquals(1, Regex("OffsetModifierOperation").findAll(dump).count(), dump)
        assertFalse("GraphicsLayerModifierOperation" in dump, dump)
    }

    @Test
    fun `a turn shares one layer with the other effects`() {
        val dump = render(CcModifier(tilt = Tilt(shift = 12f, turn = 8f), alpha = 0.5f))
        assertEquals(1, Regex("GraphicsLayerModifierOperation").findAll(dump).count(), dump)
        assertFalse("OffsetModifierOperation" in dump, dump)
    }

    @Test
    fun `a gradient gets a box of its own inside the layer, and the layer stays one`() {
        val gradient = Gradient(listOf("#FF0000", "#0000FF"))
        val dump = render(CcModifier(tilt = Tilt(turn = 8f), gradient = gradient))
        assertEquals(1, Regex("GraphicsLayerModifierOperation").findAll(dump).count(), dump)
        val layer = dump.indexOf("GraphicsLayerModifierOperation")
        assertTrue(dump.indexOf("BOX ", layer) in layer..dump.indexOf("0xffff0000", layer), dump)
    }

    @Test
    fun `only a screen with a tilted component reads the sensor`() {
        val plain = render(CcModifier(translate = Offset(3f, 0f)))
        val tilted = render(CcModifier(tilt = Tilt(shift = 12f)))
        assertTrue(Regex("FloatExpression").findAll(tilted).count() > Regex("FloatExpression").findAll(plain).count())
    }

    @Test
    fun `values out of range are refused`() {
        val error = assertFailsWith<Exception> { render(CcModifier(tilt = Tilt(shift = 500f, turn = Float.NaN))) }
        assertTrue("tilt.shift" in error.message.orEmpty() && "tilt.turn" in error.message.orEmpty(), error.message)
    }

    private fun render(modifier: CcModifier): String = composeCast {
        screen("t") { box(modifier = modifier) { text("card") } }
    }.get("t")!!.describe()
}
