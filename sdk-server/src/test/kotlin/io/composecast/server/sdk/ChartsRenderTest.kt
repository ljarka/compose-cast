package io.composecast.server.sdk

import io.composecast.protocol.Component
import io.composecast.protocol.ScreenJson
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
}
