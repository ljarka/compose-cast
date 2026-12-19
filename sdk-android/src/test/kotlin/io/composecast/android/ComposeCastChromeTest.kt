package io.composecast.android

import io.composecast.protocol.Action
import io.composecast.protocol.ChromeIcons
import io.composecast.protocol.ChromeJson
import io.composecast.protocol.Headers
import io.composecast.protocol.NavigationConfig
import io.composecast.protocol.NavigationItem
import io.composecast.protocol.ScreenChrome
import io.composecast.protocol.Toolbar
import io.composecast.protocol.ToolbarAction
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.net.URLEncoder
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** T-086, ADR 0061: the chrome around screens — toolbar header, navigation, icons, tabs. */
class ComposeCastChromeTest {
    private fun client(engine: MockEngine) = ComposeCastClient(
        config = ComposeCastConfig(serverUrl = "https://example.test"),
        engine = engine,
        decode = { id, title, bytes, live ->
            ScreenDocument(id, title, bytes.size, rawDocument = null, liveEveryMs = live)
        },
    )

    private val chrome = ScreenChrome(
        Toolbar(actions = listOf(ToolbarAction("add", "Dodaj", Action.Navigate("contact-new")))),
        bottomBar = false,
    )

    @Test
    fun `getScreen reads the chrome header and keeps it for a 304`() = runBlocking {
        var calls = 0
        val engine = MockEngine { request ->
            calls++
            if (request.headers[HttpHeaders.IfNoneMatch] != null) {
                respond(ByteArray(0), HttpStatusCode.NotModified)
            } else {
                respond(
                    byteArrayOf(1, 2),
                    HttpStatusCode.OK,
                    headersOf(
                        HttpHeaders.ETag to listOf("\"v1\""),
                        Headers.SCREEN_CHROME to listOf(URLEncoder.encode(ChromeJson.encode(chrome), "UTF-8")),
                    ),
                )
            }
        }
        val client = client(engine)
        assertEquals(chrome, client.getScreen("contacts").chrome)
        assertEquals(chrome, client.getScreen("contacts").chrome, "from the cache after a 304")
        assertEquals(2, calls)
        client.close()
    }

    @Test
    fun `no or an unreadable chrome header means the default`() = runBlocking {
        val engine = MockEngine { request ->
            val header = if (request.url.encodedPath.endsWith("broken")) listOf("%7Bnope") else emptyList()
            respond(byteArrayOf(1), HttpStatusCode.OK, headersOf(Headers.SCREEN_CHROME to header))
        }
        val client = client(engine)
        assertSame(ScreenChrome.DEFAULT, client.getScreen("plain").chrome)
        assertSame(ScreenChrome.DEFAULT, client.getScreen("broken").chrome)
        client.close()
    }

    @Test
    fun `getNavigation reads the items, and an older server has none`() = runBlocking {
        val navigation = NavigationConfig(
            listOf(NavigationItem("c", "Kontakty", "person", "contacts"), NavigationItem("a", "Info", "info", "about")),
        )
        val json = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
        var status = HttpStatusCode.OK
        val engine = MockEngine { request ->
            assertEquals("/navigation", request.url.encodedPath)
            respond(ChromeJson.encode(navigation).dropLast(1) + ""","new":1}""", status, json)
        }
        val client = client(engine)
        assertEquals(navigation, client.getNavigation())
        status = HttpStatusCode.NotFound
        assertEquals(NavigationConfig.EMPTY, client.getNavigation())
        status = HttpStatusCode.InternalServerError
        assertFailsWith<ComposeCastHttpException> { client.getNavigation() }
        client.close()
    }

    @Test
    fun `every catalog icon has a vector`() {
        assertEquals(ChromeIcons.NAMES.toSet(), ComposeCastIcons.names)
        assertNull(ComposeCastIcons.vector("rocket"))
    }

    private val items = listOf(
        NavigationItem("c", "Kontakty", "person", "contacts"),
        NavigationItem("a", "Info", "info", "about", mapOf("v" to "1")),
    )

    @Test
    fun `tabs keep one back stack each and fall back to one screen`() {
        val tabs = ComposeCastTabs("home", selected = null, stacks = emptyMap())
        assertFalse(tabs.loaded)
        assertTrue(tabs.navigator.backStack.isEmpty(), "loading")

        tabs.update(NavigationConfig.EMPTY)
        assertEquals(ComposeCastTabs.FALLBACK, tabs.selectedId)
        assertEquals(listOf(Action.Navigate("home")), tabs.navigator.backStack)
        assertNull(tabs.selected)

        tabs.update(NavigationConfig(items))
        assertEquals("c", tabs.selectedId)
        tabs.navigator.navigate("contact-detail")
        tabs.select("a")
        assertEquals(listOf(Action.Navigate("about", mapOf("v" to "1"))), tabs.navigator.backStack)
        tabs.select("c")
        assertEquals(2, tabs.navigator.backStack.size, "a tab keeps its back stack")
        tabs.select("c")
        assertEquals(listOf(Action.Navigate("contacts")), tabs.navigator.backStack, "reselect = back to the root")

        tabs.select("a")
        assertTrue(tabs.backToFirstTab())
        assertEquals("c", tabs.selectedId)
        assertFalse(tabs.backToFirstTab())
    }

    @Test
    fun `an update keeps unchanged tabs and the selection, and the saver restores the stacks`() {
        val tabs = ComposeCastTabs("home", selected = null, stacks = emptyMap())
        tabs.update(NavigationConfig(items))
        tabs.select("a")
        tabs.navigator.navigate("details")
        tabs.update(NavigationConfig(items.reversed()))
        assertEquals("a", tabs.selectedId)
        assertEquals(2, tabs.navigator.backStack.size)

        val saver = ComposeCastTabs.saver("home")
        val saved = with(saver) { androidx.compose.runtime.saveable.SaverScope { true }.save(tabs) }!!
        val restored = saver.restore(saved)!!
        assertTrue(restored.loaded)
        assertEquals("a", restored.selectedId)
        assertEquals(tabs.navigator.backStack, restored.navigator.backStack)
        restored.update(NavigationConfig(listOf(items[0], items[1].copy(screen = "other"))))
        assertEquals(
            listOf(Action.Navigate("other", mapOf("v" to "1"))),
            restored.navigator.backStack,
            "changed item: new stack",
        )
    }

    @Test
    fun `perform handles navigation actions and leaves the rest to the app`() {
        val navigator = ComposeCastNavigator(listOf(Action.Navigate("a")))
        val opened = mutableListOf<String>()
        assertTrue(navigator.perform(Action.Navigate("b"), opened::add))
        assertTrue(navigator.perform(Action.Reload, opened::add))
        assertTrue(navigator.perform(Action.OpenUrl("https://x.test"), opened::add))
        assertFalse(navigator.perform(Action.Event("save"), opened::add))
        assertEquals(listOf("a", "b"), navigator.backStack.map { it.screen })
        assertEquals(1, navigator.reloadCount)
        assertEquals(listOf("https://x.test"), opened)
    }
}
