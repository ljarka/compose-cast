package io.composecast.server.sdk

import io.composecast.protocol.ChartKind
import io.composecast.protocol.Component
import io.composecast.protocol.Gradient
import io.composecast.protocol.GradientKind
import io.composecast.protocol.Modifier
import io.composecast.protocol.ScreenJson
import io.composecast.server.sdk.render.sampleChartLabels
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Charts and indicators (T-018) on an RC canvas. */
class ChartsRenderTest {

    @Test
    fun `progress draws a rounded track and a clipped rounded fill at the value's fraction`() {
        val dump = composeCast { screen("p") { progress("62") } }.get("p")!!.describe()
        assertTrue("Height(EXACT, 0.0)" !in dump, "unexpected zero height in:\n$dump")
        assertEquals(1, Regex("CANVAS").findAll(dump).count(), dump)
        assertEquals(2, Regex("DrawRoundRect").findAll(dump).count(), "track + fill:\n$dump")
        assertEquals(1, Regex("ClipRect ").findAll(dump).count(), "fill clipped to its width:\n$dump")
        assertTrue("= 0.62" in dump, "fraction constant in:\n$dump")
    }

    @Test
    fun `progress clamps to min and max and draws only the track at zero`() {
        val registry = composeCast {
            screen("over") { progress("2", min = 0f, max = 1f) }
            screen("zero") { progress("0") }
        }
        assertTrue("= 1.0" in registry.get("over")!!.describe())
        val zero = registry.get("zero")!!.describe()
        assertEquals(1, Regex("DrawRoundRect").findAll(zero).count(), zero)
        assertTrue("ClipRect " !in zero, zero)
    }

    @Test
    fun `progress round-trips through JSON with defaults omitted`() {
        val json = """{"id": "p", "components": [{"type": "progress", "value": "0.5", "max": 1}]}"""
        val screen = ScreenJson.decode(json, "p.json")
        val progress = screen.components.single() as Component.Progress
        assertEquals(Component.Progress("0.5", max = 1f), progress)
        assertEquals(screen, ScreenJson.decode(ScreenJson.encode(screen), "p.json"))
    }

    @Test
    fun `invalid progress fails at build time`() {
        listOf<ComponentsBuilder.() -> Unit>(
            { progress("lots") },
            { progress("5", min = 10f, max = 10f) },
            { progress("5", height = 0) },
            { progress("5", color = "red") },
            { progress("5", trackColor = "#12") },
        ).forEachIndexed { i, content ->
            assertFailsWith<IllegalArgumentException>("case $i") { composeCast { screen("a") { content(this) } } }
        }
    }

    @Test
    fun `bar chart draws one rounded bar per value and samples 24 labels to every 4th`() {
        val values = (1..24).joinToString(",")
        val labels = (0 until 24).map { "${it}h" }
        val dump = composeCast {
            screen("b") { chart(values, kind = ChartKind.Bar, labels = labels) }
        }.get("b")!!.describe()
        assertEquals(1, Regex("CANVAS").findAll(dump).count(), dump)
        assertEquals(24, Regex("DrawRoundRect").findAll(dump).count(), dump)
        assertEquals(listOf("0h", "4h", "8h", "12h", "16h", "20h"), sampleChartLabels(labels))
        for (expected in listOf("0h", "4h", "8h", "12h", "16h", "20h")) {
            assertTrue("\"$expected\"" in dump, "missing label $expected in:\n$dump")
        }
        assertTrue("\"1h\"" !in dump, "unsampled label should not be emitted:\n$dump")
    }

    @Test
    fun `area chart draws a filled path under the stroke line and keeps structure stable for live updates`() {
        val r1 = composeCast { screen("a") { chart("2, 5, 3, 8", kind = ChartKind.Area) } }
        val r2 = composeCast { screen("a") { chart("4, 1, 9, 6", kind = ChartKind.Area) } }
        val s1 = r1.get("a")!!
        val s2 = r2.get("a")!!
        val dump = s1.describe()
        assertEquals(1, Regex("DrawPath").findAll(dump).count(), dump)
        assertEquals(3, Regex("DrawLine").findAll(dump).count(), dump)
        assertEquals(s1.structure, s2.structure, "live updates with same count must keep structure")
    }

    @Test
    fun `chart round-trips through JSON with defaults omitted`() {
        val json = """
            {"id": "c", "components": [{"type": "chart", "kind": "area", "values": "1, 4, 2",
             "labels": ["Mon", "Wed", "Fri"]}]}
        """.trimIndent()
        val screen = ScreenJson.decode(json, "c.json")
        val chart = screen.components.single() as Component.Chart
        assertEquals(Component.Chart(ChartKind.Area, "1, 4, 2", listOf("Mon", "Wed", "Fri")), chart)
        assertEquals(screen, ScreenJson.decode(ScreenJson.encode(screen), "c.json"))
    }

    @Test
    fun `invalid chart fails at build time`() {
        listOf<ComponentsBuilder.() -> Unit>(
            { chart("only-one-1") },
            { chart("1, 2", min = 5f, max = 5f) },
            { chart("1, 2", height = 0) },
            { chart("1, 2", color = "blue") },
        ).forEachIndexed { i, content ->
            assertFailsWith<IllegalArgumentException>("case $i") { composeCast { screen("a") { content(this) } } }
        }
    }

    @Test
    fun `rating draws 5-point stars and clips the half star`() {
        val dump = composeCast { screen("r") { rating("3.5") } }.get("r")!!.describe()
        assertEquals(1, Regex("CANVAS").findAll(dump).count(), dump)
        // 3 full stars (3 draws) + 1 half star (track + clipped fill = 2 draws) + 1 empty star (1 draw) = 6 draws
        assertEquals(6, Regex("DrawPath").findAll(dump).count(), dump)
        assertEquals(1, Regex("ClipRect ").findAll(dump).count(), "half star uses clipRect:\n$dump")
    }

    @Test
    fun `rating round-trips through JSON with defaults omitted`() {
        val json = """{"id": "r", "components": [{"type": "rating", "value": "4.5", "size": 24}]}"""
        val screen = ScreenJson.decode(json, "r.json")
        val rating = screen.components.single() as Component.Rating
        assertEquals(Component.Rating("4.5", size = 24), rating)
        assertEquals(screen, ScreenJson.decode(ScreenJson.encode(screen), "r.json"))
    }

    @Test
    fun `invalid rating fails at build time`() {
        listOf<ComponentsBuilder.() -> Unit>(
            { rating("great") },
            { rating("3", max = 0) },
            { rating("3", max = 11) },
            { rating("3", size = 0) },
            { rating("3", color = "gold") },
            { rating("3", trackColor = "#12") },
        ).forEachIndexed { i, content ->
            assertFailsWith<IllegalArgumentException>("case $i") { composeCast { screen("a") { content(this) } } }
        }
    }

    @Test
    fun `gradient modifier emits a clipped box with themed stops and distinct linear vs radial docs`() {
        val linear = composeCast {
            screen("g") {
                card(
                    modifier = Modifier(
                        gradient = Gradient(listOf("{{brand.primaryColor}}", "#FF3B5BDB"), angle = 45f),
                    ),
                ) {
                    text("Hello")
                }
            }
        }.get("g")!!
        val linearDump = linear.describe()
        assertTrue("BOX [" in linearDump, linearDump)
        assertTrue("ColorConstant[" in linearDump && "0xff3b5bdb" in linearDump, linearDump)
        assertTrue("RoundedClipRectModifierOperation 12.0" in linearDump, linearDump)

        val radial = composeCast {
            screen("g") {
                card(
                    modifier = Modifier(
                        gradient = Gradient(listOf("{{brand.primaryColor}}", "#FF3B5BDB"), kind = GradientKind.Radial),
                    ),
                ) {
                    text("Hello")
                }
            }
        }.get("g")!!
        assertTrue(linear.etag != radial.etag, "linear and radial gradients must produce distinct documents")
    }

    @Test
    fun `gradient modifier round-trips through JSON with defaults omitted`() {
        val json = """
            {"id": "g", "components": [{"type": "card",
             "modifier": {"gradient": {"colors": ["#3B5BDB", "{{brand.secondaryColor}}"], "kind": "radial"}},
             "children": [{"type": "text", "text": "Hi"}]}]}
        """.trimIndent()
        val screen = ScreenJson.decode(json, "g.json")
        val card = screen.components.single() as Component.Card
        assertEquals(
            Gradient(listOf("#3B5BDB", "{{brand.secondaryColor}}"), kind = GradientKind.Radial),
            card.modifier.gradient,
        )
        assertEquals(screen, ScreenJson.decode(ScreenJson.encode(screen), "g.json"))
    }

    @Test
    fun `invalid gradient modifier fails at build time`() {
        listOf(
            Gradient(listOf("#112233")),
            Gradient(listOf("#112233", "#223344", "#334455", "#445566", "#556677")),
            Gradient(listOf("#112233", "not-a-color")),
            Gradient(listOf("#112233", "#445566"), angle = Float.NaN),
        ).forEachIndexed { i, gradient ->
            assertFailsWith<IllegalArgumentException>("case $i") {
                composeCast { screen("a") { card(modifier = Modifier(gradient = gradient)) { text("x") } } }
            }
        }
    }
}
