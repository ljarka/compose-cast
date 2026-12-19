package io.composecast.server.sdk

import io.composecast.protocol.Action
import io.composecast.protocol.Dimension
import io.composecast.protocol.Haptic
import io.composecast.protocol.Offset
import io.composecast.server.sdk.render.rcHaptic
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import io.composecast.protocol.Modifier as CcModifier

/** Long-press, double-tap, haptics, ripple opt-out and visual effects (T-019) in the RC document. */
class GesturesRenderTest {
    private fun render(modifier: CcModifier): String = composeCast {
        screen("g") { box(modifier = modifier.copy(width = Dimension.Dp(160))) { text("hello") } }
    }.get("g")!!.describe()

    private fun count(dump: String, what: String) = Regex(what).findAll(dump).count()

    @Test
    fun `tap, long press and double tap are three click modifiers of one component`() {
        val dump = render(
            CcModifier(
                action = Action.Event("tap"),
                longPressAction = Action.Event("long"),
                doubleTapAction = Action.Event("double"),
            ),
        )
        assertEquals(1, count(dump, "ClickModifier type: 1"), dump)
        assertEquals(1, count(dump, "ClickModifier type: 2"), dump)
        assertEquals(3, count(dump, "ClickModifier"), dump)
        assertTrue("\"event:l" in dump && "\"event:d" in dump && "\"event:t" in dump, dump)
        assertEquals(1, count(dump, "RippleModifier"), "one ripple, on touch down of the component:\n$dump")
    }

    @Test
    fun `a component with only a long press still shows the ripple`() {
        val dump = render(CcModifier(longPressAction = Action.Event("long")))
        assertEquals(1, count(dump, "RippleModifier"), dump)
        assertEquals(1, count(dump, "ClickModifier"), dump)
        assertTrue("SEMANTICS BUTTON clickable" in dump, "long press is accessible as a button:\n$dump")
    }

    @Test
    fun `ripple false turns the touch feedback off for every gesture`() {
        val dump = render(
            CcModifier(action = Action.Event("tap"), longPressAction = Action.Event("long"), ripple = false),
        )
        assertFalse("RippleModifier" in dump, dump)
        assertEquals(2, count(dump, "ClickModifier"), dump)
    }

    @Test
    fun `haptic is a host action sent with each gesture action`() {
        val dump = render(
            CcModifier(
                action = Action.Event("tap"),
                longPressAction = Action.Event("long"),
                haptic = Haptic.Confirm,
            ),
        )
        // Each ClickModifier: the (shared, deduplicated) text "haptic:confirm" then the action itself.
        assertEquals(2, count(dump, "HostNamedActionOperation\\(\\d+ : -1\\)\\s+TextData\\[\\d+] = \"event:"), dump)
        assertTrue("\"haptic:" in dump, dump)
        assertEquals(1, count(dump, "TextData\\[\\d+] = \"haptic:"), "the name is written once:\n$dump")
    }

    @Test
    fun `haptic works for on-device actions too`() {
        val dump = composeCast {
            screen("g") {
                column(modifier = CcModifier(visibility = io.composecast.protocol.Visibility("panel"))) { text("x") }
                button("Toggle", Action.Toggle("panel"), modifier = CcModifier(haptic = Haptic.ToggleOn))
            }
        }.get("g")!!.describe()
        assertTrue("\"haptic:" in dump, dump)
        assertTrue("ValueIntegerChange" in dump || "ValueIntegerExpressionChange" in dump, dump)
    }

    @Test
    fun `effects become zIndex and one graphics layer outside the box model, the shift inside the layer`() {
        val dump = render(
            CcModifier(
                alpha = 0.5f,
                rotation = 15f,
                scale = 1.5f,
                translate = Offset(8f, 4f),
                offset = Offset(3f, 2f),
                zIndex = 2f,
                background = "#FF0000",
            ),
        )
        val boxDump = dump.substringAfter("BOX ")
        val order = listOf(
            "ZIndexModifierOperation(2.0)",
            "GraphicsLayerModifierOperation",
            "Width(EXACT, 160.0)",
            "BackgroundModifierOperation",
        ).map { boxDump.indexOf(it).also { index -> assertTrue(index >= 0, "$it missing:\n$boxDump") } }
        assertEquals(order.sorted(), order, "effects wrap the whole component:\n$boxDump")
        assertEquals(1, count(boxDump, "GraphicsLayerModifierOperation"), boxDump)
        assertFalse("OffsetModifierOperation" in boxDump, "an offset inside the layer would be clipped:\n$boxDump")
    }

    @Test
    fun `without a layer, translate and offset add up to one offset modifier`() {
        val dump = render(CcModifier(translate = Offset(8f, 4f), offset = Offset(3f, 2f)))
        assertEquals(1, count(dump, "OffsetModifierOperation\\(11.0, 6.0\\)"), dump)
        assertFalse("GraphicsLayerModifierOperation" in dump, dump)
    }

    @Test
    fun `button honors ripple false, haptic, and long press without duplicate ripples`() {
        val noRipple = composeCast {
            screen("g") {
                button(
                    "Save",
                    Action.Custom("save"),
                    modifier = CcModifier(
                        longPressAction = Action.Custom("save-as"),
                        haptic = Haptic.Confirm,
                        ripple = false,
                    ),
                )
            }
        }.get("g")!!.describe()
        assertFalse("RippleModifier" in noRipple, noRipple)
        assertEquals(2, count(noRipple, "ClickModifier"), noRipple)
        assertEquals(1, count(noRipple, "ClickModifier type: 1"), noRipple)
        assertTrue("\"haptic:" in noRipple, noRipple)

        val withRipple = composeCast {
            screen("g") {
                button(
                    "Save",
                    Action.Custom("save"),
                    modifier = CcModifier(longPressAction = Action.Custom("save-as")),
                )
            }
        }.get("g")!!.describe()
        assertEquals(1, count(withRipple, "RippleModifier"), "button with longPress emits one ripple:\n$withRipple")
    }

    @Test
    fun `no effect fields add no modifiers`() {
        val dump = render(CcModifier(background = "#FF0000"))
        listOf("ZIndexModifierOperation", "OffsetModifierOperation", "GraphicsLayerModifierOperation", "ClickModifier")
            .forEach { assertFalse(it in dump, "$it:\n$dump") }
    }

    @Test
    fun `bound gesture actions are resolved from params`() {
        val registry = composeCast {
            screen("g") {
                param("who")
                box(modifier = CcModifier(longPressAction = Action.Navigate("{{params.who}}"))) { text("x") }
            }
        }
        val rendered = registry.render("g", RenderContext(mapOf("who" to "profile")))!!
        val dump = rendered.describe()
        assertTrue("ClickModifier type: 1" in dump && "HostNamedActionOperation" in dump, dump)
        assertEquals(
            Action.Navigate("profile"),
            (rendered.definition.components.single() as io.composecast.protocol.Component.Box).modifier.longPressAction,
        )
    }

    @Test
    fun `every haptic kind is a distinct RcHaptic`() {
        assertEquals(Haptic.entries.size, Haptic.entries.map { it.rcHaptic() }.toSet().size)
    }
}
