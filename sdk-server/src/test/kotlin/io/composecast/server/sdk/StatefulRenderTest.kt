package io.composecast.server.sdk

import io.composecast.protocol.Component
import io.composecast.protocol.ScreenJson
import io.composecast.protocol.TabItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** On-device stateful components (T-017): tabs, switch, checkbox, radioGroup, segmented. */
class StatefulRenderTest {

    @Test
    fun `tabs emits a StateLayout with one branch per tab and initial selected tab first`() {
        val screen = composeCast {
            screen("t") {
                value("activeTab", default = "1", min = 0f, max = 2f)
                tabs(selected = 1, controls = "activeTab") {
                    tab("Overview") { text("Overview body") }
                    tab("Specs") { text("Specs body") }
                    tab("Reviews") { text("Reviews body") }
                }
            }
        }.get("t")!!
        val dump = screen.describe()
        val raw = String(screen.document)
        assertEquals(1, Regex("STATE_LAYOUT").findAll(dump).count(), dump)
        assertTrue("Overview body" in raw && "Specs body" in raw && "Reviews body" in raw)
        assertTrue(raw.indexOf("Specs body") < raw.indexOf("Overview body"), "branch 0 must be initial tab")
    }

    @Test
    fun `switch, checkbox, radioGroup and segmented emit StateLayout with optional value sync`() {
        val screen = composeCast {
            screen("c") {
                value("alerts", default = "1", min = 0f, max = 1f)
                value("plan", default = "0", min = 0f, max = 2f)
                switch("Alerts", checked = true, controls = "alerts")
                checkbox("Accept terms")
                radioGroup(listOf("Small", "Medium", "Large"), selected = 1)
                segmented(listOf("Day", "Week", "Month"), selected = 0, controls = "plan")
            }
        }.get("c")!!
        val dump = screen.describe()
        assertEquals(4, Regex("STATE_LAYOUT").findAll(dump).count(), dump)
    }

    @Test
    fun `switch gives press feedback on its thumb, not a ripple on the whole row`() {
        val withSwitch = composeCast { screen("s") { switch("Alerts") } }.get("s")!!.describe()
        assertFalse("RippleModifier" in withSwitch, withSwitch)
        // The checkbox row keeps its ripple: only the switch was asked to drop it (owner 2026-12-18).
        val withCheckbox = composeCast { screen("c") { checkbox("Beta") } }.get("c")!!.describe()
        assertTrue("RippleModifier" in withCheckbox)
    }

    @Test
    fun `expressive button gives press feedback by its shape, not a ripple`() {
        val dump = composeCast {
            screen("b") {
                button(
                    "Go",
                    io.composecast.protocol.Action.Reload,
                    variant = io.composecast.protocol.ButtonVariant.Expressive,
                )
            }
        }.get("b")!!.describe()
        assertFalse("RippleModifier" in dump, dump)
        assertTrue("button-press:" in dump, dump)
    }

    @Test
    fun `stateful components round-trip through JSON with defaults omitted`() {
        val json = """
            {"id": "s", "components": [
              {"type": "tabs", "tabs": [
                {"label": "A", "children": [{"type": "text", "text": "One"}]},
                {"label": "B", "children": [{"type": "text", "text": "Two"}]}
              ]},
              {"type": "switch", "label": "Notifications", "checked": true},
              {"type": "checkbox", "label": "Remember me"},
              {"type": "radioGroup", "options": ["S", "M", "L"], "selected": 1},
              {"type": "segmented", "options": ["Day", "Week"]}
            ]}
        """.trimIndent()
        val screen = ScreenJson.decode(json, "s.json")
        assertEquals(
            listOf(
                Component.Tabs(
                    listOf(
                        TabItem("A", listOf(Component.Text("One"))),
                        TabItem("B", listOf(Component.Text("Two"))),
                    ),
                ),
                Component.Switch("Notifications", checked = true),
                Component.Checkbox("Remember me"),
                Component.RadioGroup(listOf("S", "M", "L"), selected = 1),
                Component.Segmented(listOf("Day", "Week")),
            ),
            screen.components,
        )
        assertEquals(screen, ScreenJson.decode(ScreenJson.encode(screen), "s.json"))
    }

    @Test
    fun `invalid stateful components fail at build time`() {
        listOf<ComponentsBuilder.() -> Unit>(
            { tabs { tab("Only one") { text("x") } } },
            {
                tabs(selected = 2) {
                    tab("A") { text("1") }
                    tab("B") { text("2") }
                }
            },
            {
                tabs {
                    tab(" ") { text("1") }
                    tab("B") { text("2") }
                }
            },
            {
                tabs(controls = "missing") {
                    tab("A") { text("1") }
                    tab("B") { text("2") }
                }
            },
            { switch(" ") },
            { switch("On", color = "green") },
            { switch("On", controls = "missing") },
            { checkbox("") },
            { checkbox("Ok", color = "#12") },
            { radioGroup(listOf("Only")) },
            { radioGroup(listOf("A", "B"), selected = 2) },
            { radioGroup(listOf("A", " ")) },
            { segmented(listOf("One")) },
            { segmented(listOf("A", "B"), selected = -1) },
            { segmented(listOf("A", "B"), controls = "missing") },
        ).forEachIndexed { i, content ->
            assertFailsWith<IllegalArgumentException>("case $i") { composeCast { screen("a") { content(this) } } }
        }
    }
}
