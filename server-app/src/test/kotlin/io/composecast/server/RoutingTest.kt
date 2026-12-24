package io.composecast.server

import io.composecast.protocol.Action
import io.composecast.protocol.ChromeJson
import io.composecast.protocol.Headers
import io.composecast.protocol.NavigationConfig
import io.composecast.protocol.NavigationItem
import io.composecast.protocol.Toolbar
import io.composecast.protocol.ToolbarAction
import io.composecast.server.sdk.DataLoader
import io.composecast.server.sdk.ImageLoader
import io.composecast.server.sdk.composeCast
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.net.URLDecoder
import java.util.zip.GZIPInputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import io.ktor.server.routing.get as routeGet

class RoutingTest {
    private val fakeImages = ImageLoader { _ ->
        ByteArrayOutputStream().also { ImageIO.write(BufferedImage(40, 20, BufferedImage.TYPE_INT_RGB), "png", it) }
            .toByteArray()
    }
    private val screens = LiveScreens(demoScreens(fakeImages))

    private fun test(block: suspend ApplicationTestBuilder.() -> Unit) = testApplication {
        application { module(screens) }
        block()
    }

    @Test
    fun `a screen's chrome travels in a header and the navigation in its own endpoint (T-086)`() {
        val registry = composeCast(fakeImages, { "{}" }) {
            screen("plain") { text("Plain") }
            screen("contacts") {
                title = "Kontakty"
                toolbar = Toolbar(actions = listOf(ToolbarAction("add", "Dodaj", Action.Navigate("plain"))))
                bottomBar = false
                text("List")
            }
            navigation(
                NavigationConfig(
                    listOf(
                        NavigationItem("c", "Kontakty", "person", "contacts"),
                        NavigationItem("p", "Inne", "list", "plain"),
                    ),
                ),
            )
        }
        testApplication {
            application { module(LiveScreens(registry)) }
            val plain = client.get("/screens/plain")
            assertNull(plain.headers[Headers.SCREEN_CHROME])
            val contacts = client.get("/screens/contacts")
            val chrome = ChromeJson.decodeChrome(URLDecoder.decode(contacts.headers[Headers.SCREEN_CHROME]!!, "UTF-8"))
            assertEquals(registry.render("contacts")!!.chrome, chrome)
            assertEquals(false, chrome?.bottomBar)
            val navigation = client.get("/navigation")
            assertEquals("no-cache", navigation.headers[HttpHeaders.CacheControl])
            assertEquals(registry.navigation, ChromeJson.decodeNavigationResponse(navigation.bodyAsText()))
        }
        testApplication {
            application { module(screens) } // the demo has a bottom navigation
            assertEquals(demoNavigation, ChromeJson.decodeNavigationResponse(client.get("/navigation").bodyAsText()))
        }
        testApplication {
            application { module(LiveScreens(composeCast(fakeImages, { "{}" }) { screen("plain") { text("Plain") } })) }
            assertEquals(
                NavigationConfig.EMPTY,
                ChromeJson.decodeNavigationResponse(client.get("/navigation").bodyAsText()),
            )
        }
    }

    @Test
    fun `If-None-Match with the current ETag answers 304`() = test {
        val first = client.get("/screens/main")
        assertEquals(HttpStatusCode.OK, first.status)
        val etag = assertNotNull(first.headers[HttpHeaders.ETag])
        assertEquals("no-cache", first.headers[HttpHeaders.CacheControl])

        val second = client.get("/screens/main") { header(HttpHeaders.IfNoneMatch, etag) }
        assertEquals(HttpStatusCode.NotModified, second.status)
        assertEquals(0, second.readRawBytes().size)

        val stale = client.get("/screens/main") { header(HttpHeaders.IfNoneMatch, "\"other\", W/$etag") }
        assertEquals(HttpStatusCode.NotModified, stale.status) // weak match counts for If-None-Match
        val changed = client.get("/screens/main") { header(HttpHeaders.IfNoneMatch, "\"other\"") }
        assertEquals(HttpStatusCode.OK, changed.status)
    }

    @Test
    fun `clients that accept gzip get it, others the same bytes as before (T-102)`() = test {
        for (path in listOf("/screens/main", "/default/screens/main", "/navigation", "/screens")) {
            val plain = client.get(path)
            assertNull(plain.headers[HttpHeaders.ContentEncoding], path)
            val bytes = plain.readRawBytes()
            val gzipped = client.get(path) { header(HttpHeaders.AcceptEncoding, "gzip") }
            assertEquals("gzip", gzipped.headers[HttpHeaders.ContentEncoding], path)
            assertEquals(HttpHeaders.AcceptEncoding, gzipped.headers[HttpHeaders.Vary], path)
            val wire = gzipped.readRawBytes()
            assertTrue(wire.size < bytes.size, "$path: ${wire.size} of ${bytes.size}")
            assertContentEquals(bytes, GZIPInputStream(wire.inputStream()).readBytes(), path)
            assertEquals(plain.headers[HttpHeaders.ETag], gzipped.headers[HttpHeaders.ETag], path)
        }
        val etag = client.get("/screens/main").headers[HttpHeaders.ETag]!!
        val unchanged = client.get("/screens/main") {
            header(HttpHeaders.AcceptEncoding, "gzip")
            header(HttpHeaders.IfNoneMatch, etag)
        }
        assertEquals(HttpStatusCode.NotModified, unchanged.status)
        assertNull(unchanged.headers[HttpHeaders.ContentEncoding])
        assertEquals(0, unchanged.readRawBytes().size)
        val health = client.get("/health") { header(HttpHeaders.AcceptEncoding, "gzip") }
        assertNull(health.headers[HttpHeaders.ContentEncoding])
    }

    @Test
    fun `dynamic screen renders query params, including non-ASCII`() = test {
        for (word in listOf("hello", "zażółć gęślą jaźń")) {
            val response = client.get("/screens/echo") { parameter("word", word) }
            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals("Echo", URLDecoder.decode(response.headers[Headers.SCREEN_TITLE], Charsets.UTF_8))
            assertTrue(word in String(response.readRawBytes(), Charsets.UTF_8), "'$word' not in document")
        }
        val etagA = client.get("/screens/echo") { parameter("word", "a") }.headers[HttpHeaders.ETag]
        val etagB = client.get("/screens/echo") { parameter("word", "b") }.headers[HttpHeaders.ETag]
        assertTrue(etagA != etagB)
    }

    @Test
    fun `missing param is 400, unknown screen is 404, both JSON`() = test {
        val missing = client.get("/screens/echo")
        assertEquals(HttpStatusCode.BadRequest, missing.status)
        assertTrue("word" in missing.bodyAsText())
        val unknown = client.get("/screens/nope")
        assertEquals(HttpStatusCode.NotFound, unknown.status)
        // 404s use protocol ErrorResponse (7e4d643); 400/502/500 still answer {"error": …}.
        assertTrue("\"code\":\"screen_not_found\"" in unknown.bodyAsText().replace(" ", ""))
    }

    @Test
    fun `50 concurrent requests succeed`() = test {
        val statuses = coroutineScope {
            (1..50).map { i ->
                async {
                    if (i % 2 == 0) {
                        client.get("/screens/echo") { parameter("word", "w$i") }.status
                    } else {
                        client.get("/screens/main").status
                    }
                }
            }.awaitAll()
        }
        assertEquals(List(50) { HttpStatusCode.OK }, statuses)
    }

    @Test
    fun `bound screen - data and params in the document, 502 when the source fails, 400 for a missing param`() = test {
        var failing = false
        val api = DataLoader { request ->
            check(!failing) { "HTTP 500" }
            """{"name":"${request.url.substringAfter("q=")}"}"""
        }
        screens.replace(
            composeCast(fakeImages, api) {
                screen("search") {
                    param("q")
                    data("api", url = "https://api.dev/search?q={{params.q}}", cacheSeconds = 0)
                    text("Found {{api.name}}")
                }
            },
        )
        val ok = client.get("/screens/search") { parameter("q", "dune") }
        assertEquals(HttpStatusCode.OK, ok.status)
        assertTrue("Found dune" in String(ok.readRawBytes(), Charsets.UTF_8))

        assertEquals(HttpStatusCode.BadRequest, client.get("/screens/search").status)

        failing = true
        val down = client.get("/screens/search") { parameter("q", "dune") }
        assertEquals(HttpStatusCode.BadGateway, down.status)
        assertTrue("data source 'api' failed: HTTP 500" in down.bodyAsText(), down.bodyAsText())
    }

    @Test
    fun `a replaced registry is served from the next request`() = test {
        assertTrue("echo" in client.get("/screens").bodyAsText())
        screens.replace(composeCast(fakeImages) { screen("only") { text("New") } })
        assertEquals(HttpStatusCode.NotFound, client.get("/screens/main").status)
        assertEquals(HttpStatusCode.OK, client.get("/screens/only").status)
    }

    @Test
    fun `version negotiation serves level 8+ and returns 426 for levels below 8`() = test {
        for (level in listOf(8, 9)) {
            val ok = client.get("/screens/main") {
                header(Headers.RC_API_LEVEL, level)
                header(Headers.RC_PROFILES, 512)
            }
            assertEquals(HttpStatusCode.OK, ok.status, "expected 200 at API level $level")
            assertNotNull(ok.headers[HttpHeaders.ETag])
        }

        for (tooOld in listOf(5, 7)) {
            val upgrade = client.get("/screens/main") {
                header(Headers.RC_API_LEVEL, tooOld)
                header(Headers.RC_PROFILES, 512)
            }
            assertEquals(HttpStatusCode.UpgradeRequired, upgrade.status)
            val body = upgrade.bodyAsText().replace(" ", "")
            assertTrue("\"minApiLevel\":8" in body, body)
        }
    }

    @Test
    fun `debug endpoint surfaces accessibility warnings for clickable images without alt`() = test {
        screens.replace(
            composeCast(fakeImages) {
                screen("warn") {
                    image(
                        "https://example.com/x.png",
                        modifier = io.composecast.protocol.Modifier(
                            action = io.composecast.protocol.Action.Reload,
                        ),
                    )
                }
            },
        )
        val debug = client.get("/screens/warn/debug").bodyAsText()
        assertTrue("warnings:" in debug, debug)
        assertTrue("components[0]" in debug, debug)
    }

    @Test
    fun `connect page hands this server to the Preview app (T-045)`() = test {
        val page = client.get("/connect") {
            header(HttpHeaders.Host, "app.example.com")
            header("X-Forwarded-Proto", "https")
        }
        assertEquals(HttpStatusCode.OK, page.status)
        assertEquals("no-store", page.headers[HttpHeaders.CacheControl])
        val html = page.bodyAsText()
        assertTrue(
            "intent://connect?url=https%3A%2F%2Fapp.example.com%2Fdefault#Intent;scheme=composecast;" +
                "package=io.composecast.preview;S.browser_fallback_url=https%3A%2F%2Fgithub.com" in html,
            html,
        )
        assertTrue("composecast://connect?url=https%3A%2F%2Fapp.example.com%2Fdefault" in html)
        assertTrue("<code>https://app.example.com/default</code>" in html)

        val local = client.get("/connect") { header(HttpHeaders.Host, "10.0.2.2:8080") }.bodyAsText()
        assertTrue("url=http%3A%2F%2F10.0.2.2%3A8080%2Fdefault" in local, "no proxy: the connection's scheme")
        val hostile = client.get("/connect") { header(HttpHeaders.Host, "\"><script>x</script>") }
        assertEquals(HttpStatusCode.BadRequest, hostile.status)
    }

    @Test
    fun `a screen param named id does not replace the screen id (T-031)`() = testApplication {
        val registry = io.composecast.server.sdk.composeCast {
            screen(
                io.composecast.protocol.ScreenDefinition(
                    id = "detail",
                    title = "Show {{params.id}}",
                    params = mapOf("id" to io.composecast.protocol.ParamSpec(default = "1")),
                ),
            )
        }
        application { module(LiveScreens(registry)) }
        val response = client.get("/screens/detail?id=82")
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("Show+82", response.headers[Headers.SCREEN_TITLE])
    }

    @Test
    fun `unhandled exception returns sanitized 500 without leaking cause message (T-051)`() = testApplication {
        application {
            module(screens)
            routing {
                routeGet("/boom") { error("sensitive-db-path /var/secret.db") }
            }
        }
        val response = client.get("/boom")
        assertEquals(HttpStatusCode.InternalServerError, response.status)
        val body = response.bodyAsText()
        assertTrue("internal error" in body)
        assertTrue("sensitive-db-path" !in body)
    }

    @Test
    fun `health returns 200 when ready and 503 when readiness check fails (T-054)`() = testApplication {
        var ready = true
        application { module(screens, healthCheck = { ready }) }
        assertEquals(HttpStatusCode.OK, client.get("/health").status)
        ready = false
        assertEquals(HttpStatusCode.ServiceUnavailable, client.get("/health").status)
    }

    @Test
    fun `text input screen rejects alpha23 player with 426 and serves alpha25 (T-021)`() = testApplication {
        application { module(screens) }
        val old = client.get("/screens/search") { header(Headers.PLAYER_VERSION, "1.0.0-alpha23") }
        assertEquals(HttpStatusCode.UpgradeRequired, old.status)
        val ok = client.get("/screens/search") { header(Headers.PLAYER_VERSION, "1.0.0-alpha25") }
        assertEquals(HttpStatusCode.OK, ok.status)
    }
}
