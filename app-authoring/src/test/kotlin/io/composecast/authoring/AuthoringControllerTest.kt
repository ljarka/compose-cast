package io.composecast.authoring

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeoutCapability
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** T-079: the authoring client and its state, against a fake server (`docs/mobile-api.md`). */
class AuthoringControllerTest {
    private val server = "https://cast.example.com"
    private val requests = mutableListOf<HttpRequestData>()
    private val answers = mutableMapOf<String, Pair<HttpStatusCode, String>>()

    private val engine = MockEngine { request ->
        requests += request
        val (status, body) = answers["${request.method.value} ${request.url.encodedPath}"]
            ?: (HttpStatusCode.NotFound to """{"error":"No route","code":"not_found"}""")
        json(status, body)
    }

    private fun MockRequestHandleScope.json(status: HttpStatusCode, body: String): HttpResponseData =
        respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))

    private fun answer(method: HttpMethod, path: String, body: String, status: HttpStatusCode = HttpStatusCode.OK) {
        answers["${method.value} /admin/api/mobile$path"] = status to body
    }

    private val store = object : SessionStore {
        val saved = mutableMapOf<String, Session>()

        override fun get(serverUrl: String) = saved[serverUrl]

        override fun put(serverUrl: String, session: Session) {
            saved[serverUrl] = session
        }

        override fun clear(serverUrl: String) {
            saved.remove(serverUrl)
        }
    }

    private val job = SupervisorJob()
    private val api = AuthoringApi("$server/", engine)

    private fun controller() = AuthoringController(server, api, store, CoroutineScope(job + Dispatchers.Unconfined))

    private fun settle() = runBlocking { job.children.forEach { it.join() } }

    private val chatState = """
        {"screenId":"events","title":"Events","status":"unpublished","previewId":"__preview-1",
         "turns":[{"id":1,"role":"user","text":"hi"},
                  {"id":2,"role":"agent","text":"Done","a2ui":[{"version":"v0.9","createSurface":{"surfaceId":"turn-2","catalogId":"x"}}],
                   "futureField":true}]}
    """.trimIndent()

    @Test
    fun `signing in keeps the token per server and sends it as a bearer`() {
        answer(
            HttpMethod.Post,
            "/login",
            """{"token":"t0k","email":"e@x.com","role":"editor","expiresAt":"2026-12-19T00:00:00Z"}""",
        )
        answer(
            HttpMethod.Get,
            "/screens",
            """{"screens":[{"id":"offers","title":"Offers","status":"unpublished","home":false,"isNew":true},""" +
                """{"id":"main","title":"Home","status":"published","home":true}]}""",
        )
        val controller = controller()
        controller.login(" e@x.com ", "secret password")
        settle()

        assertEquals(Session("t0k", "e@x.com"), store.saved[server])
        assertEquals(listOf("offers" to true, "main" to false), controller.screens?.map { it.id to it.isNew })
        val login = requests.first()
        assertEquals("""{"email":"e@x.com","password":"secret password"}""", (login.body as TextContent).text)
        assertNull(login.headers[HttpHeaders.Authorization])
        assertEquals("Bearer t0k", requests.last().headers[HttpHeaders.Authorization])
        assertEquals("$server/admin/api/mobile/screens", requests.last().url.toString())
    }

    @Test
    fun `brand colors load, validate and save as the server takes them`() {
        store.put(server, Session("t0k", "e@x.com"))
        val state = """{"colors":{"primaryColor":"#6200EE","secondaryColor":"#03DAC6","backgroundColor":"#FFFFFF"},
            "effective":{"light":{"surfaceColor":"#FFF3EDF7"},"dark":{"surfaceColor":"#FF2B2930"}},"canEdit":true}"""
        answer(HttpMethod.Get, "/brand", state)
        answer(HttpMethod.Put, "/brand", state.replace("#6200EE", "#123456"))
        val controller = controller()
        controller.openBrand()
        settle()
        val loaded = controller.brand!!
        assertEquals(true, loaded.canEdit)
        assertEquals("#FF2B2930", loaded.effective.dark["surfaceColor"])

        val edited = loaded.colors.with(BrandRole.Primary, dark = false, value = "#123456")
            .with(BrandRole.Surface, dark = true, value = "#202020")
            .with(BrandRole.Text, dark = false, value = "")
        assertEquals(emptySet(), edited.problemRoles())
        assertEquals(
            setOf(BrandRole.Primary to true, BrandRole.Background to false),
            edited.with(BrandRole.Primary, dark = true, value = "blue")
                .with(BrandRole.Background, dark = false, value = "").problemRoles(),
        )
        controller.saveBrand(edited)
        settle()
        val sent = (requests.last().body as TextContent).text
        assertTrue("\"primaryColor\":\"#123456\"" in sent, sent)
        assertTrue("\"darkSurfaceColor\":\"#202020\"" in sent, sent)
        assertEquals("#123456", controller.brand?.colors?.primaryColor)
        assertNotNull(controller.notice)

        controller.openBrand(false)
        assertEquals(false, controller.brandOpen)
        assertNull(controller.brand)
    }

    @Test
    fun `a stored session is used, and an expired token goes back to the login form`() {
        store.put(server, Session("old", "e@x.com"))
        answer(
            HttpMethod.Get,
            "/screens",
            """{"error":"Sign in again.","code":"unauthorized"}""",
            HttpStatusCode.Unauthorized,
        )
        val controller = controller()
        assertEquals("e@x.com", controller.session?.email)
        controller.loadScreens()
        settle()

        assertEquals("Bearer old", requests.single().headers[HttpHeaders.Authorization])
        assertNull(controller.session)
        assertNull(store.saved[server])
        assertEquals("Sign in again.", controller.error)
    }

    @Test
    fun `the server's message is shown, e g HTTPS required`() {
        answer(
            HttpMethod.Post,
            "/login",
            """{"error":"This server needs HTTPS to sign in.","code":"https_required"}""",
            HttpStatusCode.BadRequest,
        )
        val controller = controller()
        controller.login("e@x.com", "pw")
        settle()
        assertEquals("This server needs HTTPS to sign in.", controller.error)
        assertNull(controller.session)
        assertFalse(controller.busy)
    }

    @Test
    fun `a chat answer replaces the conversation, a failed one keeps the text`() {
        store.put(server, Session("t", "e@x.com"))
        answer(HttpMethod.Get, "/screens/events/chat", chatState)
        answer(
            HttpMethod.Post,
            "/screens/events/chat",
            """{"error":"AI provider failed","code":"ai_failed"}""",
            HttpStatusCode.BadGateway,
        )
        val controller = controller()
        controller.open("events")
        settle()
        assertEquals("__preview-1", controller.chat?.previewId)
        assertEquals(1, controller.chat?.turns?.last()?.a2ui?.size, "unknown fields are ignored")

        controller.send("make it darker")
        settle()
        assertEquals("make it darker", controller.unsent)
        assertEquals("AI provider failed", controller.error)
        assertEquals(2, controller.chat?.turns?.size, "the conversation stays")
        assertEquals("""{"message":"make it darker"}""", (requests.last().body as TextContent).text)
    }

    @Test
    fun `A2UI taps become calls`() {
        store.put(server, Session("t", "e@x.com"))
        answer(HttpMethod.Get, "/screens/events/chat", chatState)
        answer(HttpMethod.Post, "/screens/events/undo", chatState)
        answer(HttpMethod.Post, "/screens/events/publish", chatState.replace("unpublished", "published"))
        answer(HttpMethod.Post, "/screens/events/chat", chatState)
        answer(HttpMethod.Post, "/screens/events/lessons/7/approve", chatState)
        answer(HttpMethod.Post, "/screens/events/lessons/8/dismiss", chatState)
        val controller = controller()
        controller.open("events")
        settle()

        controller.onEvent(ChatEvent.of("undo", emptyMap())!!)
        settle()
        controller.onEvent(ChatEvent.of("publish", mapOf("screenId" to "events"))!!)
        settle()
        assertEquals("published", controller.chat?.status)
        controller.onEvent(ChatEvent.of("suggest", mapOf("text" to "Darker header"))!!)
        settle()
        assertEquals("""{"message":"Darker header"}""", (requests.last().body as TextContent).text)
        controller.onEvent(ChatEvent.of("lesson_approve", mapOf("lessonId" to "7"))!!)
        settle()
        controller.onEvent(ChatEvent.of("lesson_dismiss", mapOf("lessonId" to "8"))!!)
        settle()
        assertEquals(
            listOf("/undo", "/publish", "/chat", "/lessons/7/approve", "/lessons/8/dismiss"),
            requests.drop(1).map { it.url.encodedPath.substringAfterLast("/events") },
        )
    }

    @Test
    fun `unknown or incomplete events are ignored`() {
        assertNull(ChatEvent.of("dance", emptyMap()))
        assertNull(ChatEvent.of("suggest", emptyMap()))
        assertNull(ChatEvent.of("suggest", mapOf("text" to " ")))
        assertNull(ChatEvent.of("answer", mapOf("Style" to emptyList<String>(), "Notes" to "  ")))
        assertEquals(ChatEvent.Undo, ChatEvent.of("undo", mapOf("x" to 1)))
        assertNull(ChatEvent.of("lesson_approve", emptyMap()))
        assertNull(ChatEvent.of("lesson_dismiss", mapOf("lessonId" to "x")))
    }

    @Test
    fun `answer event formats selected choices and text and sends them as a message`() {
        val event = ChatEvent.of(
            "answer",
            linkedMapOf("Layout style" to listOf("Cards", "Grid"), "Notes" to "  Dark blue  "),
        )
        assertEquals(ChatEvent.Answer("Layout style: Cards, Grid\nNotes: Dark blue"), event)

        store.put(server, Session("t", "e@x.com"))
        answer(HttpMethod.Get, "/screens/events/chat", chatState)
        answer(HttpMethod.Post, "/screens/events/chat", chatState)
        val controller = controller()
        controller.open("events")
        settle()
        controller.onEvent(event!!)
        settle()
        assertEquals(
            """{"message":"Layout style: Cards, Grid\nNotes: Dark blue"}""",
            (requests.last().body as TextContent).text,
        )
    }

    @Test
    fun `error JSON with extra fields keeps code and message`() {
        answers["GET /admin/api/mobile/screens"] =
            HttpStatusCode.Unauthorized to """{"error":"Token expired","code":"unauthorized","extra":123}"""
        val error = runCatching { runBlocking { api.screensResponse() } }.exceptionOrNull() as AuthoringException
        assertEquals("unauthorized", error.code)
        assertEquals("Token expired", error.message)
        assertTrue(error.signedOut)
    }

    @Test
    fun `document failure reports error and signing out clears cached documents`() {
        store.put(server, Session("t", "e@x.com"))
        answers["GET /admin/api/mobile/screens/events/turns/2/document"] = HttpStatusCode.OK to "bytes"
        answers["GET /admin/api/mobile/screens/events/turns/3/document"] =
            HttpStatusCode.UnprocessableEntity to """{"error":"No preview","code":"invalid"}"""
        answers["POST /admin/api/mobile/logout"] = HttpStatusCode.NoContent to ""
        val controller = controller()

        assertEquals("bytes", runBlocking { controller.document("events", 2) }?.decodeToString())
        assertEquals(1, requests.size)
        assertEquals("bytes", runBlocking { controller.document("events", 2) }?.decodeToString())
        assertEquals(1, requests.size, "cached document is not fetched twice")

        assertNull(runBlocking { controller.document("events", 3) })
        assertEquals("No preview", controller.error)

        controller.logout()
        settle()
        assertEquals("bytes", runBlocking { controller.document("events", 2) }?.decodeToString())
        assertEquals(4, requests.size, "signing out clears cached documents")
    }

    @Test
    fun `appSlug scopes screen requests to apps path while keeping login at server root and tracks canEditApp`() {
        store.put(server, Session("tok", "alice@x.com"))
        answers["GET /admin/api/mobile/apps/allegro/screens"] = HttpStatusCode.OK to
            """{"appSlug":"allegro","appName":"Allegro","role":"viewer","canEdit":false,""" +
            """"screens":[{"id":"deals","title":"Deals","status":"published","home":true}]}"""
        val scopedApi = AuthoringApi(server, engine, appSlug = "allegro")
        val controller = AuthoringController(server, scopedApi, store, CoroutineScope(job + Dispatchers.Unconfined))
        controller.loadScreens()
        settle()
        assertEquals(listOf("deals"), controller.screens?.map { it.id })
        assertEquals("Allegro", controller.appName)
        assertFalse(controller.canEditApp)
        assertEquals("Bearer tok", requests.single().headers[HttpHeaders.Authorization])
    }

    @Test
    fun `an unreachable server is a network error`() {
        val failing = AuthoringApi(server, MockEngine { throw java.io.IOException("refused") })
        val error = runCatching { runBlocking { failing.screensResponse() } }.exceptionOrNull() as AuthoringException
        assertEquals("network", error.code)
        assertTrue("refused" in error.message.orEmpty())
    }

    @Test
    fun `signing out revokes the token on the server and forgets it`() {
        store.put(server, Session("t", "e@x.com"))
        answers["POST /admin/api/mobile/logout"] = HttpStatusCode.NoContent to ""
        val controller = controller()
        controller.logout()
        settle()
        assertEquals("Bearer t", requests.single().headers[HttpHeaders.Authorization])
        assertNull(controller.session)
        assertNull(store.saved[server])
        assertNull(api.token)
    }

    @Test
    fun `setHome updates the screen list with the new home screen`() {
        store.put(server, Session("t", "e@x.com"))
        answer(
            HttpMethod.Post,
            "/screens/news/home",
            """{"screens":[{"id":"main","title":"Main","status":"published","home":false},""" +
                """{"id":"news","title":"News","status":"published","home":true}]}""",
        )
        val controller = controller()
        controller.setHome("news")
        settle()
        assertEquals(listOf("main" to false, "news" to true), controller.screens?.map { it.id to it.home })
        assertNull(controller.error)
    }

    @Test
    fun `deleteScreen removes the screen and updates the list`() {
        store.put(server, Session("t", "e@x.com"))
        answer(
            HttpMethod.Delete,
            "/screens/temp",
            """{"screens":[{"id":"main","title":"Main","status":"published","home":true}]}""",
        )
        val controller = controller()
        controller.deleteScreen("temp")
        settle()
        assertEquals(listOf("main"), controller.screens?.map { it.id })
        assertNull(controller.error)
    }

    @Test
    fun `requests configure socket and request timeouts for slow AI turns`() {
        answer(HttpMethod.Get, "/screens", """{"screens":[]}""")
        runBlocking { api.screensResponse() }
        val timeout = requests.single().getCapabilityOrNull(HttpTimeoutCapability)
        assertEquals(180_000L, timeout?.requestTimeoutMillis)
        assertEquals(180_000L, timeout?.socketTimeoutMillis)
    }

    @Test
    fun `an inspiration image goes with the next message and stays when the server refuses it`() {
        store.put(server, Session("t", "e@x.com"))
        answer(HttpMethod.Get, "/screens/events/chat", chatState)
        answer(
            HttpMethod.Post,
            "/screens/events/chat",
            """{"error":"bad","code":"invalid_image"}""",
            HttpStatusCode.BadRequest,
        )
        val controller = controller()
        controller.open("events")
        settle()
        controller.attach(ChatImage(byteArrayOf(1, 2, 3), "image/jpeg"))

        controller.send("") // an image alone may be sent
        settle()
        assertEquals(
            """{"message":"","imageBase64":"AQID","imageMime":"image/jpeg"}""",
            (requests.last().body as TextContent).text,
        )
        assertEquals("image/jpeg", controller.attachment?.mime, "refused: the image stays for another try")

        answer(
            HttpMethod.Post,
            "/screens/events/chat",
            chatState.replace("\"text\":\"hi\"", "\"text\":\"hi\",\"hasImage\":true"),
        )
        controller.send("like this")
        settle()
        assertNull(controller.attachment, "sent")
        assertTrue(controller.chat!!.turns.first().hasImage)

        controller.send("")
        settle()
        assertEquals(2, requests.count { it.method == HttpMethod.Post }, "nothing to send without text or image")
    }

    @Test
    fun `sending moves the image out of the input into a pending message and restores it on failure`() {
        store.put(server, Session("t", "e@x.com"))
        var gate: CompletableDeferred<Pair<HttpStatusCode, String>>? = null
        val gatedRequests = mutableListOf<HttpRequestData>()
        val gatedEngine = MockEngine { request ->
            gatedRequests += request
            val (status, body) = if (request.method == HttpMethod.Post) {
                gate!!.await()
            } else {
                HttpStatusCode.OK to chatState
            }
            json(status, body)
        }
        val controller = AuthoringController(
            server,
            AuthoringApi("$server/", gatedEngine),
            store,
            CoroutineScope(job + Dispatchers.Unconfined),
        )
        controller.open("events")
        settle()

        val image = ChatImage(byteArrayOf(7, 8, 9), "image/jpeg")
        controller.attach(image)
        gate = CompletableDeferred()
        controller.send("  like this  ")

        assertTrue(controller.busy)
        assertNull(controller.attachment, "the image leaves the input immediately on send")
        assertEquals(PendingMessage("like this", image), controller.pending)
        controller.attach(ChatImage(byteArrayOf(1), "image/png"))
        assertNull(controller.attachment, "attachments cannot be edited while sending")

        gate.complete(HttpStatusCode.BadGateway to """{"error":"AI failed","code":"ai_failed"}""")
        settle()
        assertFalse(controller.busy)
        assertNull(controller.pending)
        assertEquals("  like this  ", controller.unsent)
        assertEquals(image, controller.attachment, "a failed send puts the image back in the input")

        gate = CompletableDeferred()
        controller.send("like this")
        assertNull(controller.attachment)
        assertEquals(PendingMessage("like this", image), controller.pending)

        gate.complete(
            HttpStatusCode.OK to chatState.replace("\"text\":\"hi\"", "\"text\":\"like this\",\"hasImage\":true"),
        )
        settle()
        assertFalse(controller.busy)
        assertNull(controller.pending)
        assertNull(controller.attachment)

        val beforeImageFetch = gatedRequests.size
        assertContentEquals(byteArrayOf(7, 8, 9), runBlocking { controller.image("events", 1) })
        assertEquals(beforeImageFetch, gatedRequests.size, "uploaded image is cached for the committed turn")
    }

    @Test
    fun `big images shrink to the longest side, small ones stay`() {
        assertEquals(1f, downscale(800, 600))
        assertEquals(0.5f, downscale(2560, 1000))
        assertEquals(0.5f, downscale(1000, 2560))
    }

    @Test
    fun `suggestAppSlug normalizes display names into url-safe slugs`() {
        assertEquals("my-notes-2", suggestAppSlug("  My Notes 2! "))
        assertEquals("shop", suggestAppSlug("Shop"))
        assertEquals("", suggestAppSlug("!!!"))
        assertEquals("a".repeat(32), suggestAppSlug("a".repeat(40)))
    }

    @Test
    fun `CreateAppController loads templates, detects non-admins and creates an app`() {
        store.put(server, Session("t0k", "admin@x.com"))
        answer(
            HttpMethod.Get,
            "/me",
            """{"email":"admin@x.com","role":"admin","apps":[],"templates":[{"id":"blank","name":"Blank"}]}""",
        )
        answer(
            HttpMethod.Post,
            "/apps",
            """{"slug":"notes","name":"Notes","default":false,"url":"/notes",""" +
                """"apps":[{"slug":"default","name":"Default","default":true,"url":"/default"},""" +
                """{"slug":"notes","name":"Notes","default":false,"url":"/notes"}]}""",
            HttpStatusCode.Created,
        )
        val create = CreateAppController(server, api, store, CoroutineScope(job + Dispatchers.Unconfined))
        create.loadMe()
        settle()
        assertTrue(create.isAdmin)
        assertEquals(listOf(AppTemplateEntry("blank", "Blank")), create.templates)

        var createdSlug: String? = null
        var createdCount = 0
        create.create(" Notes ", " Notes ", "blank") { slug, apps ->
            createdSlug = slug
            createdCount = apps.size
        }
        settle()
        assertEquals("notes", createdSlug)
        assertEquals(2, createdCount)
        assertEquals(
            """{"slug":"notes","name":"Notes","template":"blank"}""",
            (requests.last().body as TextContent).text,
        )

        answer(HttpMethod.Get, "/me", """{"email":"ed@x.com","role":"editor","apps":[]}""")
        create.loadMe()
        settle()
        assertFalse(create.isAdmin)
    }
}
