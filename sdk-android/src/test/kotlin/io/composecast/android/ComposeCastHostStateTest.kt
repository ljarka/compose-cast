package io.composecast.android

import androidx.compose.runtime.saveable.SaverScope
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ComposeCastHostStateTest {
    @Test
    fun `stores int, float and string values and overwrites in place`() {
        val state = ComposeCastHostState()
        assertNull(state["cart"])
        state["cart"] = 3
        state["total"] = 19.5f
        state["user"] = "Ada"
        assertEquals(3, state["cart"])
        assertEquals(19.5f, state["total"])
        assertEquals("Ada", state["user"])

        state["cart"] = 4
        assertEquals(mapOf("cart" to 4, "total" to 19.5f, "user" to "Ada"), state.snapshot())
    }

    @Test
    fun `saver round-trips all supported value types`() {
        val state = ComposeCastHostState()
        state["cart"] = 2
        state["discount"] = 0.15f
        state["user"] = "Ada"

        val saved = with(ComposeCastHostState.Saver) { SaverScope { true }.save(state) }!!
        val restored = ComposeCastHostState.Saver.restore(saved)!!
        assertEquals(state.snapshot(), restored.snapshot())
    }
}
