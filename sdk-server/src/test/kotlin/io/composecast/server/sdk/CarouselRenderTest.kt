package io.composecast.server.sdk

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** `carousel` (T-106); how it moves is tested on the real player in compat-tests `CarouselTest`. */
class CarouselRenderTest {
    private fun dump(content: ComponentsBuilder.() -> Unit): String =
        composeCast { screen("t") { content() } }.get("t")!!.describe()

    private fun String.count(part: String) = split(part).size - 1

    @Test
    fun `pages are in a sideways scroll with a dot each and one on top`() {
        val dump = dump { carousel(pageFraction = 0.8f) { repeat(3) { text("Page $it") } } }
        assertContains(dump, "ScrollModifierOperation(1)")
        assertEquals(4, dump.count("DrawCircle"))
    }

    @Test
    fun `many pages have a bar instead of dots`() {
        val dump = dump { carousel { repeat(20) { text("Page $it") } } }
        assertEquals(1, dump.count("DrawCircle"))
        assertEquals(1, dump.count("DrawRoundRect"))
    }

    @Test
    fun `without an indicator nothing is drawn below, and one page or none does not scroll`() {
        assertFalse("DrawCircle" in dump { carousel(indicator = false) { repeat(2) { text("Page $it") } } })
        for (pages in 0..1) {
            val dump = dump { carousel { repeat(pages) { text("Page $it") } } }
            assertFalse("ScrollModifierOperation(1)" in dump)
            assertFalse("DrawCircle" in dump)
        }
    }

    @Test
    fun `a repeat makes one page per item`() {
        val registry = composeCast(dataLoader = DataLoader { """["A", "B", "C"]""" }) {
            screen("t") {
                data("names", url = "https://example.com/names")
                carousel { repeat("names", alias = "n") { text("{{n}}") } }
            }
        }
        val dump = Documents.describe(registry.render("t", RenderContext())!!.document)
        assertEquals(4, dump.count("DrawCircle"))
    }
}
