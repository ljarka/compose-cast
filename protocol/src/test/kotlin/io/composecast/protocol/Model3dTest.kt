package io.composecast.protocol

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

/** `model3d` in the screen model (T-105, ADR 0070). */
class Model3dTest {
    @Test
    fun `model3d round trips through JSON and needs a player with 3D operations`() {
        val json = """
            {
              "id": "product",
              "params": { "angle": { "default": "30" } },
              "components": [
                { "type": "model3d", "url": "https://example.com/shoe.glb" },
                {
                  "type": "model3d",
                  "url": "https://example.com/shoe.glb",
                  "alt": "A red running shoe",
                  "rotation": "{{params.angle}}",
                  "dragToRotate": false,
                  "modifier": { "height": 320 }
                }
              ]
            }
        """.trimIndent()
        val screen = ScreenJson.decode(json, "product.json")
        assertEquals(emptyList(), screen.problems())
        assertEquals(screen, ScreenJson.decode(ScreenJson.encode(screen), "product.json"))
        assertEquals(Component.Model3d("https://example.com/shoe.glb", rotation = "0"), screen.components.first())
        assertEquals(RcVersion.ALPHA_25, screen.requiredRcVersion())
    }

    @Test
    fun `rotation may be a JSON number and is stored as a string`() {
        fun check(rotation: String) = ScreenJson.check(
            """{"id":"a","components":[{"type":"model3d","url":"https://example.com/a.glb","rotation":$rotation}]}""",
        )
        for (number in listOf("90", "\"90\"")) {
            val (screen, problems) = check(number)
            assertEquals(emptyList(), problems)
            assertEquals("90", (screen?.components?.single() as Component.Model3d).rotation)
            assertContains(ScreenJson.encode(screen), "\"rotation\": \"90\"")
        }
        assertContains(check("[90]").problems.single(), "Expected a number or a string, got [90]")
        assertContains(check("true").problems.single(), "expected degrees or a {{binding}}, was 'true'")
    }

    @Test
    fun `a blank url and an angle that is no number are problems`() {
        val problems = ScreenDefinition(
            id = "bad",
            components = listOf(
                Component.Model3d(url = " "),
                Component.Model3d(url = "https://example.com/a.glb", rotation = "left"),
                Component.Model3d(url = "https://example.com/a.glb", rotation = "-12.5"),
            ),
        ).problems()
        assertEquals(2, problems.size, "$problems")
        assertContains(problems[0], "components[0].url: must not be blank")
        assertContains(problems[1], "components[1].rotation: expected degrees or a {{binding}}, was 'left'")
    }
}
