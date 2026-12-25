package io.composecast.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** `modifier.tilt` (T-107) and the one graphics layer the player can draw at a time. */
class TiltTest {
    @Test
    fun `limits`() {
        assertEquals(emptyList(), tiltProblems(Tilt(shift = -200f, turn = 45f), "t"))
        assertEquals(2, tiltProblems(Tilt(shift = 201f, turn = Float.NaN), "t").size)
    }

    @Test
    fun `a layer inside a layer is refused, wherever the inner one is`() {
        val inner = Component.Text("a", modifier = Modifier(alpha = 0.5f))
        val middle = Component.Column(listOf(inner))
        val outer = Component.Box(listOf(middle), modifier = Modifier(tilt = Tilt(turn = 10f)))
        val problems = nestedLayerProblems(listOf(outer), "components")
        assertEquals(1, problems.size, "$problems")
        assertTrue(problems.single().startsWith("components[0].children[0].children[0].modifier.alpha:"), "$problems")
        assertTrue("components[0].modifier.tilt.turn" in problems.single(), "$problems")
    }

    @Test
    fun `a shift needs no layer, and neighbors may both have one`() {
        val shifted = Component.Text("a", modifier = Modifier(tilt = Tilt(shift = 10f)))
        val faded = Component.Text("b", modifier = Modifier(alpha = 0.5f))
        val list = listOf(Component.Box(listOf(shifted), modifier = Modifier(alpha = 0.5f)), faded, faded)
        assertEquals(emptyList(), nestedLayerProblems(list, "components"))
    }
}
