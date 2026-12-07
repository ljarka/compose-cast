package io.composecast.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** T-068 / ADR 0042: the `host` block and `{{host.x}}` bindings in the screen model. */
class HostModelTest {

    @Test
    fun `host block round-trips through JSON`() {
        val screen = ScreenDefinition(
            id = "home",
            host = mapOf(
                "cart" to HostVariable(HostType.Float, "0"),
                "user" to HostVariable(HostType.Text, "guest"),
            ),
            components = listOf(Component.Text("Cart: {{host.cart | round}}")),
        )
        screen.validate()
        val json = ScreenJson.encode(screen)
        assertTrue("\"host\"" in json, json)
        assertEquals(screen, ScreenJson.decode(json, "test"))
    }

    @Test
    fun `unknown host binding and bad defaults are problems`() {
        val screen = ScreenDefinition(
            id = "home",
            host = mapOf("cart" to HostVariable(HostType.Float, "zero")),
            components = listOf(Component.Text("{{host.missing}}")),
        )
        val problems = screen.problems()
        assertTrue(problems.any { it.startsWith("host.cart.default:") }, problems.toString())
        assertTrue(problems.any { it.contains("unknown host variable 'missing'") }, problems.toString())
    }

    @Test
    fun `host names are validated like other binding roots`() {
        val screen = ScreenDefinition(
            id = "home",
            host = mapOf("params" to HostVariable(HostType.Text, "x")),
        )
        assertTrue(screen.problems().any { it.contains("reserved") }, screen.problems().toString())
    }
}
