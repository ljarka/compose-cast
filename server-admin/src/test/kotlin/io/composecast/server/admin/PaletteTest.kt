package io.composecast.server.admin

import io.composecast.protocol.ScreenJson
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** T-029 C3: the palette's starters and structural edits. */
class PaletteTest {
    private fun screen(json: String) = Json.parseToJsonElement(json) as JsonObject

    private val empty = screen("""{"id": "s"}""")

    /** A screen with a data source (a repeat needs one) and a screen value (a slider needs one). */
    private val withData = screen(
        """{"id": "s", "data": {"shows": {"url": "https://api.tvmaze.com/shows"}}, "values": {"volume": {"default": "40"}}}""",
    )

    /** Types of the screen's top-level components, nested ones in brackets. */
    private fun shape(screen: JsonObject): String = ScreenTree.rows(screen).filter {
        it.type != null &&
            it.type != "source" &&
            it.type != "value"
    }
        .joinToString(" ") { "${"·".repeat(it.depth - 1)}${it.type}" }

    @Test
    fun `every component type has a starter that is valid on its own`() {
        assertEquals(
            FormSchema.componentTypes.keys,
            Palette.starters.keys,
            "a new component needs a starter in Palette",
        )
        assertEquals(
            // `custom` appears per component under "My components" (T-049), not as a bare type.
            FormSchema.componentTypes.keys - "custom",
            Palette.groups.flatMap {
                it.second
            }.toSet(),
            "and a palette group",
        )
        for (type in Palette.starters.keys) {
            val screen = Palette.add(withData, "components", null, type).screen
            assertEquals(emptyList(), ScreenJson.check(screen.toString()).problems, type)
        }
    }

    @Test
    fun `a new stepper takes a screen value no slider or stepper controls yet`() {
        val screen = screen(
            """{"id": "s", "values": {"volume": {"default": "40"}, "qty": {"default": "1"}},
               "components": [{"type": "slider", "controls": "volume"}]}""",
        )
        val added = Palette.add(screen, "components", null, "stepper").screen
        val stepper = (added["components"] as kotlinx.serialization.json.JsonArray)[1] as JsonObject
        assertEquals(JsonPrimitive("qty"), stepper["controls"])
        assertEquals(emptyList(), ScreenJson.check(added.toString()).problems)
        assertFailsWith<IllegalArgumentException> { Palette.add(empty, "components", null, "stepper") }
    }

    @Test
    fun `add, duplicate, move and delete keep the selection on the edited component`() {
        var s = Palette.add(empty, "components", null, "text")
        assertEquals("components.0", s.select)
        s = Palette.add(s.screen, "components", 1, "image")
        s = Palette.add(s.screen, "components", 0, "button")
        assertEquals("button text image", shape(s.screen))

        s = Palette.move(s.screen, "components.2", -1)
        assertEquals("button image text" to "components.1", shape(s.screen) to s.select)
        assertEquals(s.screen, Palette.move(s.screen, "components.0", -1).screen, "nothing above the first")

        s = Palette.duplicate(s.screen, "components.1")
        assertEquals("button image image text" to "components.2", shape(s.screen) to s.select)
        s = Palette.delete(s.screen, "components.3")
        assertEquals("button image image" to "components.2", shape(s.screen) to s.select)
        s =
            Palette.delete(
                Palette.delete(Palette.delete(s.screen, "components.0").screen, "components.0").screen,
                "components.0",
            )
        assertEquals("" to "", shape(s.screen) to s.select, "the last one deleted: the screen is selected")
    }

    @Test
    fun `nesting moves components into and out of containers`() {
        var s = Palette.add(empty, "components", null, "column")
        s = Palette.add(s.screen, "components", null, "text")
        s = Palette.intoPrevious(s.screen, "components.1")
        assertEquals("column ·text" to "components.0.children.0", shape(s.screen) to s.select)

        s = Palette.add(s.screen, "components.0.children", null, "button")
        s = Palette.outOfParent(s.screen, "components.0.children.0")
        assertEquals("column ·button text" to "components.1", shape(s.screen) to s.select)

        s = Palette.wrap(s.screen, "components.1", "card")
        assertEquals("column ·button card ·text" to "components.1", shape(s.screen) to s.select)

        s = Palette.moveTo(s.screen, "components.0.children.0", "components.1", "inside")
        assertEquals("column card ·text ·button" to "components.1.children.1", shape(s.screen) to s.select)
        s = Palette.moveTo(s.screen, "components.1.children.1", "components.0", "before")
        assertEquals("button column card ·text" to "components.0", shape(s.screen) to s.select)
        assertFailsWith<IllegalArgumentException> {
            Palette.moveTo(s.screen, "components.2", "components.2.children.0", "before")
        }

        assertFailsWith<IllegalArgumentException> { Palette.intoPrevious(s.screen, "components.0") }
        assertFailsWith<IllegalArgumentException> { Palette.outOfParent(s.screen, "components.0") }
        assertFailsWith<IllegalArgumentException> { Palette.wrap(s.screen, "components.0", "text") }
        assertFailsWith<IllegalArgumentException>("into a text") {
            Palette.intoPrevious(Palette.add(s.screen, "components", 1, "text").screen, "components.2")
        }
        assertEquals(emptyList(), ScreenJson.check(s.screen.toString()).problems)
    }

    @Test
    fun `without a data source a repeat starts from the first host list (T-085)`() {
        val screen = Json.parseToJsonElement(
            """{"id": "c", "host": {"contacts": {"type": "list", "fields": ["name", "phone"], "size": 3}}}""",
        ) as JsonObject
        val s = Palette.add(screen, "components", null, "repeat").screen
        val repeat = ScreenTree.get(s, "components.0") as JsonObject
        assertEquals(JsonPrimitive("host.contacts"), repeat["items"])
        assertEquals(
            "{{item.name}}",
            ((repeat["template"] as JsonArray)[0] as JsonObject)["text"]!!.jsonPrimitive.content,
        )
        assertEquals(emptyList(), ScreenJson.check(s.toString()).problems)
    }

    @Test
    fun `a repeat needs a data source and its empty list can be filled although it is absent`() {
        val message = assertFailsWith<IllegalArgumentException> {
            Palette.add(empty, "components", null, "repeat")
        }.message!!
        assertEquals(true, "add a data source first" in message, message)
        val s = Palette.add(withData, "components", null, "repeat").screen
        assertEquals(JsonPrimitive("shows"), (ScreenTree.get(s, "components.0") as JsonObject)["items"])
        assertEquals(
            listOf("template", "empty"),
            ScreenTree.rows(s).filter {
                it.type == null && it.path !in setOf("data", "values", "components", "error")
            }.map { it.label },
        )
        val filled = Palette.add(s, "components.0.empty", null, "text")
        assertEquals(
            "components.0.empty.0" to JsonPrimitive("New text"),
            filled.select to (ScreenTree.get(filled.screen, filled.select) as JsonObject)["text"],
        )
    }
}
