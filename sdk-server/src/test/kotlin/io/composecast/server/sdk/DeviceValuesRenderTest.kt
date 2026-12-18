package io.composecast.server.sdk

import io.composecast.protocol.Action
import io.composecast.protocol.Component
import io.composecast.protocol.Modifier
import io.composecast.protocol.ShowIf
import io.composecast.protocol.ThemedColor
import io.composecast.protocol.Visibility
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DeviceValuesRenderTest {

    @Test
    fun `renders live clock, countdown in global, and formatted numbers`() {
        val registry = composeCast {
            screen("clock") {
                value("amount", default = "1234.5", min = 0f, max = 5000f)
                text("Time: {{device.now | date:'HH:mm:ss'}}")
                text("Date: {{device.now | date:'yyyy-MM-dd'}}")
                text("Left: {{device.now | countdown:'2027-06-01T00:00:00Z'}}")
                text("Far: {{device.now | countdown:'2040-01-01T00:00:00Z'}}")
                text("US: {{values.amount | number:2}} EU: {{values.amount | number:2:'eu'}}")
                text("Win: {{device.windowWidth | round}} API: {{device.apiLevel | round}}")
            }
        }
        val dump = registry.render("clock")!!.describe()
        assertTrue("TextFromFloat" in dump, dump)
        assertTrue("TextMerge" in dump, dump)
        assertTrue("TimeAttribute" in dump, dump)
        // Post-2038 TimeAttribute fallback must live before ROOT (in Global).
        val rootIdx = dump.indexOf("ROOT")
        assertTrue(dump.indexOf("TimeAttribute") in 0 until rootIdx, "TimeAttribute must precede ROOT:\n$dump")
    }

    @Test
    fun `renders themed colors as deduplicated ColorTheme ops before ROOT`() {
        val pair = ThemedColor.of("#112233", "#AABBCC")
        val registry = composeCast {
            screen("colors") {
                text("A", color = pair, modifier = Modifier(background = ThemedColor.of("#FFFFFF", "#101018")))
                text("B", color = pair)
            }
        }
        val dump = registry.render("colors")!!.describe()
        assertEquals(
            1,
            Regex("themed\\.0").findAll(dump).count(),
            "identical themed pairs must share one ColorTheme:\n$dump",
        )
        assertEquals(1, Regex("themed\\.1").findAll(dump).count(), dump)
    }

    @Test
    fun `renders showIf as FloatExpression in global driving ComponentVisibilityOperation`() {
        val registry = composeCast {
            screen("cond") {
                column(spacing = 8) {
                    text("Phone", modifier = Modifier(showIf = ShowIf(windowWidthBelow = 600)))
                    text("Tablet", modifier = Modifier(showIf = ShowIf(windowWidthAtLeast = 600)))
                    text(
                        "Both",
                        modifier = Modifier(
                            visibility = Visibility("panel", hidden = false),
                            showIf = ShowIf(windowWidthAtLeast = 600, apiLevelAtLeast = 8),
                        ),
                    )
                }
                button("Toggle", Action.Toggle("panel"))
            }
        }
        val dump = registry.render("cond")!!.describe()
        assertTrue("ComponentVisibilityOperation" in dump, dump)
        // Spacer before conditional children also inherits visibility, plus the 3 text nodes.
        assertTrue(Regex("ComponentVisibilityOperation").findAll(dump).count() >= 3, dump)
    }

    @Test
    fun `binder formats server numbers with number filter and preserves device expressions`() {
        val loader = DataLoader { """{"price": 12345.6}""" }
        val registry = composeCast(dataLoader = loader) {
            screen("shop") {
                data("item", url = "https://example.com/item")
                text(
                    "US: {{item.price | number:2}} | EU: {{item.price | number:2:'eu'}} | SP: {{item.price | number:0:'space'}}",
                )
                text("Now: {{device.now | date:'HH:mm'}}")
            }
        }
        val screen = registry.render("shop")!!
        val texts = screen.definition.components.filterIsInstance<Component.Text>().map { it.text }
        assertEquals("US: 12,345.60 | EU: 12.345,60 | SP: 12 346", texts[0])
        assertEquals("Now: {{device.now | date:'HH:mm'}}", texts[1])
    }
}
