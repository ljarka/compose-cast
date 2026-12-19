package io.composecast.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Long-press, double-tap, haptics and visual effects (T-019): JSON shape, validation, wire form. */
class GesturesTest {
    private fun decode(modifier: String) = ScreenJson.decode(
        """{"id":"s","components":[{"type":"text","text":"x","modifier":$modifier}]}""",
        "s.json",
    )

    private fun problems(modifier: Modifier) =
        ScreenDefinition("s", components = listOf(Component.Text("x", modifier = modifier))).problems()

    @Test
    fun `gestures and effects round trip through JSON`() {
        val screen = decode(
            """
            {
              "action": { "type": "navigate", "screen": "a" },
              "longPressAction": { "type": "navigate", "screen": "b" },
              "doubleTapAction": { "type": "custom", "payload": "like" },
              "haptic": "confirm",
              "ripple": false,
              "alpha": 0.5,
              "rotation": -12.5,
              "scale": 1.25,
              "translate": { "x": 8, "y": -4 },
              "offset": { "y": 16 },
              "zIndex": 3
            }
            """.trimIndent(),
        )
        val m = (screen.components.single() as Component.Text).modifier
        assertEquals(Action.Navigate("b"), m.longPressAction)
        assertEquals(Action.Custom("like"), m.doubleTapAction)
        assertEquals(Haptic.Confirm, m.haptic)
        assertEquals(false, m.ripple)
        assertEquals(0.5f, m.alpha)
        assertEquals(-12.5f, m.rotation)
        assertEquals(1.25f, m.scale)
        assertEquals(Offset(8f, -4f), m.translate)
        assertEquals(Offset(0f, 16f), m.offset)
        assertEquals(3f, m.zIndex)
        assertEquals(screen, ScreenJson.decode(ScreenJson.encode(screen), "s.json"))
        assertEquals(emptyList(), screen.problems())
    }

    @Test
    fun `invalid effects and gesture actions name their path`() {
        val found = problems(
            Modifier(
                alpha = 1.5f,
                rotation = Float.NaN,
                scale = 0f,
                zIndex = Float.POSITIVE_INFINITY,
                translate = Offset(Offset.MAX_DP + 1, 0f),
                offset = Offset(0f, Float.NaN),
                longPressAction = Action.Navigate(""),
                doubleTapAction = Action.Custom("ok"),
            ),
        )
        listOf(
            "components[0].modifier.alpha: must be in [0, 1]",
            "components[0].modifier.rotation: must be finite",
            "components[0].modifier.scale: must be > 0",
            "components[0].modifier.zIndex: must be finite",
            "components[0].modifier.translate: x and y must be within",
            "components[0].modifier.offset: x and y must be within",
            "components[0].modifier.longPressAction:",
        ).forEach { expected -> assertTrue(found.any { it.startsWith(expected) }, "missing '$expected' in $found") }
        assertTrue(found.none { it.contains("doubleTapAction") }, "$found")
    }

    @Test
    fun `an unknown haptic kind is a JSON error`() {
        val error = runCatching { decode("""{"haptic":"buzz"}""") }.exceptionOrNull()
        assertTrue(error != null && "haptic" in error.message.orEmpty(), "$error")
    }

    @Test
    fun `gesture actions are bindable and their bindings are checked`() {
        val screen = ScreenDefinition(
            "s",
            components = listOf(
                Component.Text(
                    "x",
                    modifier = Modifier(
                        longPressAction = Action.Navigate("{{params.a}}"),
                        doubleTapAction = Action.Custom("{{params.b}}"),
                    ),
                ),
            ),
        )
        assertTrue(screen.isBound)
        val found = screen.problems().toSet()
        assertTrue(found.any { it.startsWith("components[0].modifier.longPressAction.screen: ") }, "$found")
        assertTrue(found.any { it.startsWith("components[0].modifier.doubleTapAction.payload: ") }, "$found")
    }

    @Test
    fun `unknown visibility targets of gesture actions are warned about`() {
        val screen = ScreenDefinition(
            "s",
            components = listOf(Component.Text("x", modifier = Modifier(longPressAction = Action.Toggle("nope")))),
        )
        assertTrue(
            screen.warnings().any {
                it.contains("modifier.longPressAction") && "nope" in it
            },
            "${screen.warnings()}",
        )
    }

    @Test
    fun `haptic wire form round trips and is not an action`() {
        Haptic.entries.forEach { haptic ->
            val wire = HapticCodec.encode(haptic)
            assertEquals("haptic:${haptic.wireName}", wire)
            assertEquals(haptic, HapticCodec.decode(wire))
            assertTrue(HapticCodec.isHaptic(wire))
            assertNull(ActionCodec.decode(wire), "$wire must not decode as an Action")
        }
        assertNull(HapticCodec.decode("haptic:warp"))
        assertTrue(HapticCodec.isHaptic("haptic:warp"))
        assertTrue(!HapticCodec.isHaptic("navigate:main"))
    }

    @Test
    fun `wire names equal the JSON names`() {
        Haptic.entries.forEach { haptic ->
            val json = ScreenJson.encode(
                ScreenDefinition("s", components = listOf(Component.Text("x", modifier = Modifier(haptic = haptic)))),
            )
            assertTrue("\"haptic\": \"${haptic.wireName}\"" in json, json)
        }
    }
}
