package io.composecast.server.sdk

import io.composecast.protocol.Action
import io.composecast.protocol.Modifier
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** T-085: a `repeat` over a host list renders `size` rows of cell variables, never item values. */
class HostListRenderTest {

    private fun registry() = composeCast {
        screen("contacts") {
            param("title", default = "Contacts")
            hostList("contacts", listOf("name", "phone"), size = 3)
            text("{{params.title}}", style = "h1")
            repeat("host.contacts", alias = "c", empty = { text("No contacts yet") }) {
                text(
                    "{{c.name}} · {{c.phone}}",
                    modifier = Modifier(action = Action.Event("openContact", mapOf("i" to "{{\$index}}"))),
                )
            }
        }
    }

    @Test
    fun `rows bind cell variables, carry their index and hide by count`() {
        val screen = registry().render("contacts", RenderContext(mapOf("title" to "Adresy")))!!
        val dump = screen.describe()
        val raw = String(screen.document, Charsets.UTF_8) // describe() shortens long strings
        assertTrue("Adresy" in dump, dump)
        (0 until 3).forEach { i ->
            assertTrue("USER:contacts_${i}_name" in dump, dump)
            assertTrue("USER:contacts_${i}_phone" in dump, dump)
            assertTrue("event:openContact?i=$i" in raw, "event of row $i")
        }
        assertFalse("contacts_3_name" in dump, dump)
        assertTrue("USER:contacts__count" in dump, dump)
        assertTrue("No contacts yet" in raw, "empty components")
        assertFalse("host:contacts" in raw, "no internal marker leaks into the document")
        assertFalse("{{" in raw, "no template text left")
    }

    @Test
    fun `the same request renders the same bytes`() {
        val registry = registry()
        val a = registry.render("contacts", RenderContext())!!
        val b = registry.render("contacts", RenderContext())!!
        assertEquals(a.etag, b.etag)
    }
}
