package io.composecast.server.sdk

import io.composecast.protocol.Action
import io.composecast.protocol.NavigationConfig
import io.composecast.protocol.NavigationItem
import io.composecast.protocol.ParamSpec
import io.composecast.protocol.ScreenChrome
import io.composecast.protocol.ScreenDefinition
import io.composecast.protocol.Toolbar
import io.composecast.protocol.ToolbarAction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** T-086: the toolbar is not in the document, but in the ETag; the navigation is checked at build. */
class ChromeRegistryTest {
    private fun registry(block: RegistryBuilder.() -> Unit) =
        composeCast(imageLoader = { error("no images") }, dataLoader = { error("no data") }, block = block)

    private val toolbar = Toolbar(actions = listOf(ToolbarAction("add", "Add", Action.Navigate("new"))))

    @Test
    fun `a toolbar leaves the document alone but changes the etag`() {
        val plain = registry { screen("s") { text("Hi") } }.render("s")!!
        val withBar = registry {
            screen("s") {
                this.toolbar = this@ChromeRegistryTest.toolbar
                text("Hi")
            }
        }.render("s")!!
        assertTrue(plain.document.contentEquals(withBar.document))
        assertNotEquals(plain.etag, withBar.etag)
        assertEquals(ScreenChrome(toolbar), withBar.chrome)
        val noBar = registry {
            screen("s") {
                bottomBar = false
                text("Hi")
            }
        }.render("s")!!
        assertNotEquals(plain.etag, noBar.etag)
    }

    @Test
    fun `toolbar actions are bound with the screen's params`() {
        val definition = ScreenDefinition(
            "detail",
            title = "Item {{params.id}}",
            params = mapOf("id" to ParamSpec()),
            toolbar = Toolbar(
                actions = listOf(
                    ToolbarAction("edit", "Edit", Action.Navigate("edit", mapOf("id" to "{{params.id}}"))),
                ),
            ),
        )
        val screen = registry { screen(definition) }.render("detail", RenderContext(mapOf("id" to "42")))!!
        assertEquals(Action.Navigate("edit", mapOf("id" to "42")), screen.chrome.toolbar.actions.single().action)
        assertEquals("Item 42", screen.title)
    }

    @Test
    fun `navigation items must open screens of the registry`() {
        val navigation = NavigationConfig(
            listOf(NavigationItem("a", "A", "home", "a"), NavigationItem("b", "B", "star", "b")),
        )
        val built = registry {
            screen("a") { text("A") }
            screen("b") { text("B") }
            navigation(navigation)
        }
        assertEquals(navigation, built.navigation)
        val missing = assertFailsWith<IllegalArgumentException> {
            registry {
                screen("a") { text("A") }
                navigation(navigation)
            }
        }
        assertTrue("unknown screen 'b'" in missing.message.orEmpty(), missing.message)
        assertFailsWith<IllegalArgumentException> {
            registry { navigation(NavigationConfig(listOf(NavigationItem("a", "A", "rocket", "a")))) }
        }
        assertEquals(NavigationConfig.EMPTY, registry { screen("a") { text("A") } }.navigation)
    }
}
