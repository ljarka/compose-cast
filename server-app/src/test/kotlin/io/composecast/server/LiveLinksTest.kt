package io.composecast.server

import io.composecast.protocol.Action
import io.composecast.protocol.AppEventReply
import io.composecast.protocol.AppUpdate
import io.composecast.protocol.BrandConfig
import io.composecast.protocol.ErrorResponse
import io.composecast.protocol.Headers
import io.composecast.protocol.PublicApp
import io.composecast.server.admin.ServerPassword
import io.composecast.server.sdk.ImageLoader
import io.composecast.server.sdk.Webhook
import io.composecast.server.store.AppSlug
import io.composecast.server.store.AppStore
import io.composecast.server.store.ScreenStore
import io.composecast.server.store.ServerSettingsStore
import io.composecast.server.store.SettingsStore
import io.composecast.server.store.StoreDatabase
import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.parametersOf
import io.ktor.server.testing.testApplication
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Live links and `/updates` (T-097), `/play` (T-098) and app events (T-099). */
class LiveLinksTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val db = StoreDatabase.open(Files.createTempDirectory("composecast-links").resolve("compose-cast.db"))
    private val apps = AppStore(db)
    private fun admin(slug: String) = AdminScreens(
        ScreenStore(db).forApp(slug),
        SettingsStore(db).forApp(slug),
        ImageLoader { ByteArray(0) },
        apps = apps,
    )
    private val live: LiveScreens

    init {
        apps.create("inpost", "InPost")
        listOf(AppSlug.DEFAULT to "Allegro", "inpost" to "InPost").forEach { (slug, name) ->
            listOf("main", "offers").forEach { id ->
                val screen = """{"id":"$id","title":"$name $id","components":[]}"""
                ScreenStore(db).forApp(slug).publish(id, screen, "a")
            }
        }
        live = LiveScreens.fromStore(apps) { slug ->
            val settings = SettingsStore(db).forApp(slug)
            LiveScreens.AppSlot(slug, admin(slug).load(), admin(slug).homeScreen()) {
                EventTarget.of(settings) { "s3cret".takeIf { _ -> it == "COMPOSECAST_SECRET_HOOK" } }
            }
        }
    }

    private suspend fun DefaultClientWebSocketSession.update(): AppUpdate =
        withTimeout(5_000) { assertNotNull(AppUpdate.decode((incoming.receive() as Frame.Text).readText())) }

    @Test
    fun `a live link serves the app it points at and is listed after the apps`() = testApplication {
        application { module(live) }
        apps.setAlias("live", "inpost", "offers")

        val screen = client.get("/live/screens/main")
        assertEquals("InPost+main", screen.headers[Headers.SCREEN_TITLE])
        assertEquals("offers", json.decodeFromString<BrandConfig>(client.get("/live/brand").bodyAsText()).homeScreen)
        val connect = client.get("/live/connect") { header(HttpHeaders.Host, "cast.example.com") }.bodyAsText()
        assertContains(connect, "cast.example.com/live")
        assertFalse("cast.example.com/inpost" in connect)
        val listed = json.decodeFromString<List<PublicApp>>(client.get("/apps").bodyAsText())
        assertEquals(
            listOf("default" to null, "inpost" to null, "live" to "inpost"),
            listed.map {
                it.slug to it.aliasOf
            },
        )
        assertEquals(HttpStatusCode.NotFound, client.get("/other/brand").status)
    }

    @Test
    fun `updates sends what the link shows, then changes of the link and publishes of its app only`() =
        testApplication {
            application { module(live) }
            apps.setAlias("live", AppSlug.DEFAULT)
            createClient { install(WebSockets) }.webSocket("/live/updates") {
                val first = update()
                assertEquals("default" to null, first.app to first.screen)

                apps.setAlias("live", "inpost", "offers")
                live.notifyChanged()
                val switched = update()
                assertEquals("inpost" to "offers", switched.app to switched.screen)

                live.replace(AppSlug.DEFAULT, live.app(AppSlug.DEFAULT)!!.current) // another app: silent
                assertNull(withTimeoutOrNull(300) { incoming.receive() })

                live.replace("inpost", live.app("inpost")!!.current)
                val published = update()
                assertNotEquals(switched.revision, published.revision)
                assertEquals(switched.copy(revision = published.revision), published)

                apps.deleteAlias("live")
                live.notifyChanged()
                assertEquals(CloseReason.Codes.CANNOT_ACCEPT.code, closeReason.await()?.code)
            }
        }

    @Test
    fun `play serves a page for existing apps without cookies or framing limits`() = testApplication {
        application { module(live) }
        val page = client.get("/inpost/play")
        assertEquals(HttpStatusCode.OK, page.status)
        assertContains(page.bodyAsText(), "/play/play.js")
        assertNull(page.headers["X-Frame-Options"])
        assertNull(page.headers[HttpHeaders.SetCookie])
        assertFalse("frame-ancestors" in page.headers["Content-Security-Policy"].orEmpty())
        assertEquals(HttpStatusCode.OK, client.get("/play").status)
        assertEquals(HttpStatusCode.OK, client.get("/play/play.js").status)
        assertEquals(HttpStatusCode.OK, client.get("/play/icons.json").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/missing/play").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/play/player/../secret").status)
    }

    @Test
    fun `a password locks every play page, and a new one ends old passes`() = testApplication {
        val password = ServerPassword(ServerSettingsStore(db), bcryptCost = 4)
        application { module(live, serverPassword = password) }
        password.set("correct horse")
        suspend fun unlock(typed: String) = client.submitForm("/inpost/play?frame=0", parametersOf("password", typed))
        suspend fun open(cookie: String) = client.get("/inpost/play") { header(HttpHeaders.Cookie, cookie) }

        val locked = client.get("/inpost/play")
        assertEquals(HttpStatusCode.Unauthorized, locked.status)
        assertFalse("/play/play.js" in locked.bodyAsText())
        assertEquals(HttpStatusCode.Unauthorized, client.get("/play").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/missing/play").status)
        val wrong = unlock("wrong")
        assertEquals(HttpStatusCode.Unauthorized, wrong.status)
        assertContains(wrong.bodyAsText(), "role=\"alert\"")
        assertNull(wrong.headers[HttpHeaders.SetCookie])

        // The answer is the page itself: a frame on another site gets no cookie.
        val unlocked = unlock("correct horse")
        assertEquals(HttpStatusCode.OK, unlocked.status)
        assertContains(unlocked.bodyAsText(), "/play/play.js")
        val cookie = assertNotNull(unlocked.headers[HttpHeaders.SetCookie])
        assertContains(cookie, "HttpOnly")
        val pass = cookie.substringBefore(';')
        assertEquals(HttpStatusCode.OK, open(pass).status)
        assertEquals(HttpStatusCode.Unauthorized, open(pass.dropLast(1) + "x").status)

        password.set("another password")
        assertEquals(HttpStatusCode.Unauthorized, open(pass).status)
        repeat(10) { unlock("wrong $it") }
        assertEquals(HttpStatusCode.TooManyRequests, unlock("another password").status)
        password.clear()
        assertEquals(HttpStatusCode.OK, client.get("/inpost/play").status)
    }

    @Test
    fun `a password locks everything an app shows, for phones and browsers`() = testApplication {
        val password = ServerPassword(ServerSettingsStore(db), bcryptCost = 4)
        application { module(live, serverPassword = password) }
        val paths = listOf("", "/inpost").flatMap { app ->
            listOf("brand", "navigation", "screens", "screens/main", "screens/main/debug").map { "$app/$it" }
        } + "/apps"
        suspend fun status(path: String, vararg headers: Pair<String, String>) =
            client.get(path) { headers.forEach { (name, value) -> header(name, value) } }.status
        val open = paths.associateWith { status(it) } // `/brand` is 404 here: the test apps have none
        assertEquals(setOf(HttpStatusCode.OK, HttpStatusCode.NotFound), open.values.toSet())

        password.set("tajne hasło&1")
        val right = Headers.PASSWORD to "tajne%20has%C5%82o%261"
        paths.forEach {
            assertEquals(HttpStatusCode.Unauthorized, status(it), "locked $it")
            assertEquals(open[it], status(it, right), "unlocked $it")
        }
        assertEquals(HttpStatusCode.Unauthorized, client.post("/inpost/events") { setBody("{}") }.status)
        // Needed to get in, or fetched by image loaders without headers.
        listOf("/health", "/inpost/connect", "/play/play.js").forEach {
            assertEquals(HttpStatusCode.OK, status(it), it)
        }
        assertEquals(HttpStatusCode.NotFound, status("/inpost/media/none"))

        // One phone retrying an old password, behind the same address as all others, locks nobody out.
        repeat(30) { assertEquals(HttpStatusCode.Unauthorized, status("/apps", Headers.PASSWORD to "old")) }
        repeat(12) { status("/apps", Headers.PASSWORD to "guess$it") }
        assertEquals(HttpStatusCode.TooManyRequests, status("/apps", Headers.PASSWORD to "one-more"))
        assertEquals(HttpStatusCode.OK, status("/apps", right))
    }

    @Test
    fun `a locked page carries a pass that also opens its sockets`() = testApplication {
        val password = ServerPassword(ServerSettingsStore(db), bcryptCost = 4)
        application { module(live, serverPassword = password) }
        password.set("correct horse")
        val page = client.submitForm("/inpost/play", parametersOf("password", "correct horse")).bodyAsText()
        val pass = assertNotNull(Regex("data-pass=\"([0-9.a-f]+)\"").find(page)).groupValues[1]
        assertEquals(HttpStatusCode.OK, client.get("/inpost/screens") { header("X-Composecast-Pass", pass) }.status)

        val sockets = createClient { install(WebSockets) }
        sockets.webSocket("/inpost/updates?composecast_pass=$pass") { assertEquals("inpost", update().app) }
        sockets.webSocket("/inpost/updates", { header(Headers.PASSWORD, "correct%20horse") }) {
            assertEquals("inpost", update().app)
        }
        assertFails { sockets.webSocket("/inpost/updates") { update() } }
    }

    // ---- events ----

    private class Hook(var answer: () -> String = { "" }) : Webhook {
        val calls = mutableListOf<Triple<String, Map<String, String>, String>>()
        override fun post(url: String, headers: Map<String, String>, json: String): String {
            synchronized(calls) { calls += Triple(url, headers, json) }
            return answer()
        }
    }

    private fun setHook(slug: String = "inpost") {
        val settings = SettingsStore(db).forApp(slug)
        settings[SettingsStore.EVENT_WEBHOOK_URL] = "https://hook.example.com/e"
        settings[SettingsStore.EVENT_WEBHOOK_HEADER] = "Authorization: Bearer {{secret.HOOK}}"
    }

    private suspend fun HttpClient.event(path: String, body: String) = post("$path/events") { setBody(body) }

    @Test
    fun `an event goes to the webhook of the app behind the link and its action comes back`() = testApplication {
        val hook = Hook { """{"action":{"type":"navigate","screen":"offers"}}""" }
        application { module(live, events = EventForwarder(hook)) }
        setHook()
        apps.setAlias("live", "inpost")

        val response = client.event(
            "/live",
            """{"name":"vote","args":{"a":"1"},"screen":"main","clientId":"12345678"}""",
        )

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(Action.Navigate("offers"), json.decodeFromString<AppEventReply>(response.bodyAsText()).action)
        val (url, headers, sent) = hook.calls.single()
        assertEquals("https://hook.example.com/e", url)
        assertEquals(mapOf("Authorization" to "Bearer s3cret"), headers)
        assertEquals(
            """{"app":"inpost","name":"vote","args":{"a":"1"},"screen":"main","clientId":"12345678"}""",
            sent,
        )
    }

    @Test
    fun `only navigate, reload and open url are accepted from a webhook, anything else is no action`() =
        testApplication {
            val hook = Hook()
            application { module(live, events = EventForwarder(hook)) }
            setHook()
            listOf("", "oops", "{}", """{"action":{"type":"custom","payload":"x"}}""").forEach { answer ->
                hook.answer = { answer }
                val response = client.event("/inpost", """{"name":"a"}""")
                assertEquals(HttpStatusCode.OK, response.status)
                assertNull(json.decodeFromString<AppEventReply>(response.bodyAsText()).action, answer)
            }
        }

    @Test
    fun `bad, unwanted, too many and undelivered events are refused`() = testApplication {
        val hook = Hook()
        application { module(live, events = EventForwarder(hook, nowMs = { 0 })) }
        setHook()
        suspend fun code(path: String, body: String) = client.event(path, body).let {
            it.status.value to json.decodeFromString<ErrorResponse>(it.bodyAsText()).code
        }

        assertEquals(404 to "no_webhook", code("/default", """{"name":"a"}"""))
        assertEquals(404 to "unknown_app", code("/missing", """{"name":"a"}"""))
        assertEquals(400 to "invalid_event", code("/inpost", "[]"))
        assertEquals(400 to "invalid_event", code("/inpost", """{"name":"a b"}"""))
        assertEquals(413 to "too_large", code("/inpost", """{"name":"${"a".repeat(9000)}"}"""))
        assertEquals(0, hook.calls.size)

        hook.answer = { error("HTTP 500") }
        assertEquals(502 to "webhook_failed", code("/inpost", """{"name":"a"}"""))

        hook.answer = { "" }
        repeat(EventForwarder.BURST.toInt()) {
            assertEquals(HttpStatusCode.OK, client.event("/inpost", """{"name":"a","clientId":"aaaaaaaa"}""").status)
        }
        assertEquals(429 to "too_many", code("/inpost", """{"name":"a","clientId":"aaaaaaaa"}"""))
        assertEquals(HttpStatusCode.OK, client.event("/inpost", """{"name":"a","clientId":"bbbbbbbb"}""").status)
    }
}
