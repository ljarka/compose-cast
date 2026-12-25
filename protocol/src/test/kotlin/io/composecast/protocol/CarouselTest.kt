package io.composecast.protocol

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

/** The `carousel` component (T-106, ADR 0071): JSON and validation. */
class CarouselTest {
    private fun problems(carousel: String): List<String> =
        ScreenJson.check("""{"id": "a", "components": [$carousel]}""").problems

    @Test
    fun `defaults are left out and every field round-trips`() {
        val pages = listOf(Component.Text("One"), Component.Text("Two"))
        val screen = ScreenDefinition(
            "a",
            components = listOf(
                Component.Carousel(pages),
                Component.Carousel(pages, pageFraction = 0.85f, spacing = 12, indicator = false, color = "#FF0000"),
            ),
        )
        val json = ScreenJson.encode(screen)
        assertEquals(screen, ScreenJson.decode(json, "a.json"))
        assertEquals(1, json.split("pageFraction").size - 1)
    }

    @Test
    fun `sizes and color are checked`() {
        val problems = problems(
            """{"type": "carousel", "children": [], "pageFraction": 0.6, "spacing": -1, "color": "red"}""",
        ).joinToString("\n")
        assertContains(problems, "components[0].pageFraction: must be in 0.7..1, was 0.6")
        assertContains(problems, "components[0].spacing: must be >= 0")
        assertContains(problems, "components[0].color")
    }

    @Test
    fun `a page that the device shows or hides is refused, content inside a page is not`() {
        val hidden = """"modifier": {"visibility": {"id": "x"}}"""
        val page = """{"type": "text", "text": "A", $hidden}"""
        assertContains(
            problems("""{"type": "carousel", "children": [$page]}""").single(),
            "components[0].children[0].modifier: a carousel page cannot use showIf or visibility",
        )
        assertEquals(
            emptyList(),
            problems("""{"type": "carousel", "children": [{"type": "card", "children": [$page]}]}"""),
        )
    }

    @Test
    fun `a host list cannot be paged through`() {
        val screen = """{"id": "a", "host": {"c": {"type": "list", "fields": ["name"], "size": 5}}, "components": [
            {"type": "carousel", "children": [
              {"type": "repeat", "items": "host.c", "as": "c", "template": [{"type": "text", "text": "{{c.name}}"}]}]}]}"""
        assertContains(
            ScreenJson.check(screen).problems.joinToString(),
            "components[0].children[0].items: a carousel cannot page through a host list",
        )
    }
}
