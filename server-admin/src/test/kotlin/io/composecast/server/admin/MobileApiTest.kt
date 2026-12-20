package io.composecast.server.admin

import io.composecast.protocol.ScreenDefinition
import io.composecast.protocol.ScreenJson
import io.composecast.server.store.ScreenChatStore
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.routing.getAllRoutes
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.Instant
import kotlin.io.path.exists
import kotlin.io.path.readBytes
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** T-079: the phone authoring chat's JSON API (login, screens, chat with a fake AI, undo, publish). */
class MobileApiTest {
    private val host = AdminTestHost()
    private val api = AdminPanelTest.MOBILE_API

    /** The model's answers, in order; every request body it got. */
    private val replies = ArrayDeque<String>()
    private val sentToModel = mutableListOf<String>()
    private val ai = ComponentAiClient(
        AiHttpTransport { _, _, body ->
            sentToModel += body
            200 to
                buildJsonObject { put("message", buildJsonObject { put("content", replies.removeFirst()) }) }.toString()
        },
    )

    private fun configureAi() {
        host.serverSettings[AppKeys.AI_PROVIDER] = "ollama"
        host.serverSettings[AppKeys.AI_BASE_URL] = "http://ai.example.com"
        host.serverSettings[AppKeys.AI_MODEL] = "test-model"
    }

    private fun reply(text: String, suggestions: String = "") =
        "Here you go.\n```json\n{\"title\":\"Events\",$suggestions\"components\":[{\"type\":\"text\",\"text\":\"$text\"}]}\n```"

    private fun json(response: String) = Json.parseToJsonElement(response).jsonObject

    private suspend fun HttpClient.signIn(role: Role = Role.EDITOR, email: String = "${role.id}@example.com"): String {
        val user = host.auth.createUser(email, host.password, role)
        if (role == Role.EDITOR) {
            host.apps.setMember(io.composecast.server.store.AppSlug.DEFAULT, user.id, Role.EDITOR.id)
        }
        val response = post("$api/login") { jsonBody("""{"email":"$email","password":"${host.password}"}""") }
        assertEquals(HttpStatusCode.OK, response.status, response.bodyAsText())
        return json(response.bodyAsText())["token"]!!.jsonPrimitive.content
    }

    private fun io.ktor.client.request.HttpRequestBuilder.jsonBody(body: String) {
        contentType(ContentType.Application.Json)
        setBody(body)
    }

    private suspend fun HttpClient.call(
        method: HttpMethod,
        path: String,
        token: String?,
        body: String? = null,
    ): HttpResponse = request("$api$path") {
        this.method = method
        token?.let { header(HttpHeaders.Authorization, "Bearer $it") }
        body?.let { jsonBody(it) }
    }

    private suspend fun HttpClient.chat(token: String, message: String, screen: String = "events") =
        call(HttpMethod.Post, "/screens/$screen/chat", token, """{"message":"$message"}""")

    private fun seedScreen(id: String = "events") =
        host.screens.saveDraft(id, ScreenJson.encode(ScreenDefinition(id = id, title = "Events")))

    @Test
    fun `an editor signs in with a token, a wrong password never says which part was wrong`() = host.run { client ->
        val token = client.signIn()
        val login = host.auth.user(token)
        assertEquals(Role.EDITOR, login?.role)

        val wrongPassword = client.post("$api/login") {
            jsonBody("""{"email":"editor@example.com","password":"wrong password!"}""")
        }
        val unknownEmail = client.post("$api/login") {
            jsonBody("""{"email":"nobody@example.com","password":"${host.password}"}""")
        }
        assertEquals(HttpStatusCode.Unauthorized, wrongPassword.status)
        assertEquals(wrongPassword.bodyAsText(), unknownEmail.bodyAsText())

        val response = client.post("$api/login") {
            jsonBody("""{"email":"editor@example.com","password":"${host.password}"}""")
        }
        val body = json(response.bodyAsText())
        assertEquals("editor", body["role"]!!.jsonPrimitive.content)
        assertTrue(Instant.parse(body["expiresAt"]!!.jsonPrimitive.content).isAfter(Instant.now()))
    }

    @Test
    fun `admins change the light and dark brand colors, editors only see them`() = host.run { client ->
        val editor = client.signIn()
        val seen = json(client.call(HttpMethod.Get, "/brand", editor).bodyAsText())
        assertEquals(false, seen["canEdit"]!!.jsonPrimitive.content.toBoolean())
        assertEquals("#6200EE", seen["colors"]!!.jsonObject["primaryColor"]!!.jsonPrimitive.content)
        val colors = """{"primaryColor":"#123456","secondaryColor":"#03DAC6","backgroundColor":"#FFFFFF",""" +
            """"darkPrimaryColor":"#ABCDEF","darkBackgroundColor":"#101010","surfaceColor":""}"""
        val refused = client.call(HttpMethod.Put, "/brand", editor, colors)
        assertEquals(HttpStatusCode.Forbidden, refused.status)
        assertEquals("needs_admin", json(refused.bodyAsText())["code"]!!.jsonPrimitive.content)

        val admin = client.signIn(Role.ADMIN)
        val saved = client.call(HttpMethod.Put, "/brand", admin, colors)
        assertEquals(HttpStatusCode.OK, saved.status, saved.bodyAsText())
        val brand = Json.decodeFromString(
            io.composecast.protocol.BrandConfig.serializer(),
            host.settings[io.composecast.server.store.SettingsStore.BRAND]!!,
        )
        assertEquals("#123456", brand.primaryColor)
        assertEquals("#ABCDEF", brand.darkPrimaryColor)
        assertEquals("#101010", brand.darkBackgroundColor)
        assertNull(brand.surfaceColor, "an empty optional color is the default")
        val answer = json(saved.bodyAsText())
        assertEquals(true, answer["canEdit"]!!.jsonPrimitive.content.toBoolean())
        val effective = answer["effective"]!!.jsonObject
        assertEquals("#FFABCDEF", effective["dark"]!!.jsonObject["primaryColor"]!!.jsonPrimitive.content)
        assertNotNull(effective["light"]!!.jsonObject["surfaceColor"], "a default fills an unset color")

        val invalid = client.call(HttpMethod.Put, "/brand", admin, colors.replace("#ABCDEF", "blue"))
        assertEquals(HttpStatusCode.UnprocessableEntity, invalid.status)
        assertContains(json(invalid.bodyAsText())["error"]!!.jsonPrimitive.content, "darkPrimaryColor")
    }

    @Test
    fun `a viewer gets no token`() = host.run { client ->
        host.auth.createUser("viewer@example.com", host.password, Role.VIEWER)
        val response = client.post("$api/login") {
            jsonBody("""{"email":"viewer@example.com","password":"${host.password}"}""")
        }
        assertEquals(HttpStatusCode.Forbidden, response.status)
        val body = json(response.bodyAsText())
        assertEquals("needs_editor", body["code"]!!.jsonPrimitive.content)
        assertNull(body["token"])
    }

    @Test
    fun `failed logins are rate limited`() = host.run { client ->
        val statuses = (1..12).map {
            client.post("$api/login") { jsonBody("""{"email":"x@example.com","password":"wrong password!"}""") }.status
        }
        assertEquals(HttpStatusCode.TooManyRequests, statuses.last())
    }

    @Test
    fun `plain http from another host needs COMPOSECAST_ADMIN_ALLOW_HTTP`() {
        val editor = host.auth.createUser("editor@example.com", host.password, Role.EDITOR)
        host.apps.setMember(io.composecast.server.store.AppSlug.DEFAULT, editor.id, Role.EDITOR.id)
        val token = host.auth.login("editor@example.com", host.password)!!.token
        host.run { client ->
            val login = client.post("$api/login") {
                header(HttpHeaders.Host, "cast.example.com")
                jsonBody("""{"email":"editor@example.com","password":"${host.password}"}""")
            }
            assertEquals(HttpStatusCode.BadRequest, login.status)
            assertEquals("https_required", json(login.bodyAsText())["code"]!!.jsonPrimitive.content)
            val screens = client.get("$api/screens") {
                header(HttpHeaders.Host, "cast.example.com")
                header(HttpHeaders.Authorization, "Bearer $token")
            }
            assertEquals(HttpStatusCode.BadRequest, screens.status)
            val viaProxy = client.get("$api/screens") {
                header(HttpHeaders.Host, "cast.example.com")
                header("X-Forwarded-Proto", "https")
                header(HttpHeaders.Authorization, "Bearer $token")
            }
            assertEquals(HttpStatusCode.OK, viaProxy.status)
        }
        host.run(allowHttp = true) { client ->
            val screens = client.get("$api/screens") {
                header(HttpHeaders.Host, "cast.example.com")
                header(HttpHeaders.Authorization, "Bearer $token")
            }
            assertEquals(HttpStatusCode.OK, screens.status)
        }
    }

    /** Like `AdminPanelTest`'s walk over the cookie routes: every phone route needs a token and an editor. */
    @Test
    fun `every phone route needs a token and an editor`() = host.run { client ->
        seedScreen()
        host.auth.createUser("viewer@example.com", host.password, Role.VIEWER)
        val viewer = host.auth.login("viewer@example.com", host.password)!!.token // e.g. demoted after signing in
        val routes = host.root.getAllRoutes().mapNotNull { AdminPanelTest.methodAndPath(it) }
            .filter { (_, path) -> path.startsWith(api) && path !in setOf("$api/login", "$api/logout") }
        assertTrue(routes.size >= 6, "found: $routes")
        for ((method, path) in routes) {
            val relative = path.removePrefix(api).replace("/x/", "/events/")
            assertEquals(HttpStatusCode.Unauthorized, client.call(method, relative, null).status, "$method $path")
            assertEquals(HttpStatusCode.Unauthorized, client.call(method, relative, "forged").status, "$method $path")
            assertEquals(
                HttpStatusCode.Forbidden,
                client.call(method, relative, viewer).status,
                "$method $path as a viewer",
            )
        }
    }

    @Test
    fun `screens are listed and created`() = host.run { client ->
        host.screens.publish("main", ScreenJson.encode(ScreenDefinition(id = "main", title = "Home")), "import")
        val token = client.signIn()

        val created = client.call(HttpMethod.Post, "/screens", token, """{"id":"events","title":"Upcoming events"}""")
        assertEquals(HttpStatusCode.Created, created.status, created.bodyAsText())
        val createdBody = json(created.bodyAsText())
        assertEquals("unpublished", createdBody["status"]!!.jsonPrimitive.content)
        assertEquals("true", createdBody["isNew"]!!.jsonPrimitive.content)
        assertEquals(
            HttpStatusCode.Conflict,
            client.call(HttpMethod.Post, "/screens", token, """{"id":"events"}""").status,
        )
        assertEquals(
            HttpStatusCode.UnprocessableEntity,
            client.call(HttpMethod.Post, "/screens", token, """{"id":"Bad Id"}""").status,
        )

        val list = json(client.call(HttpMethod.Get, "/screens", token).bodyAsText())["screens"]!!.jsonArray
        assertEquals(listOf("events", "main"), list.map { it.jsonObject["id"]!!.jsonPrimitive.content })
        assertEquals("true", list[0].jsonObject["isNew"]!!.jsonPrimitive.content)
        val main = list.single { it.jsonObject["id"]!!.jsonPrimitive.content == "main" }.jsonObject
        assertEquals("Home", main["title"]!!.jsonPrimitive.content)
        assertEquals("true", main["home"]!!.jsonPrimitive.content)
        assertEquals("false", main["isNew"]!!.jsonPrimitive.content)
    }

    @Test
    fun `a chat turn saves a draft, shows it as a preview and offers A2UI controls`() {
        configureAi()
        seedScreen()
        replies += reply("Concert", """"suggestions":["Darker header","Add a date"],""")
        host.run(aiClient = ai) { client ->
            val token = client.signIn()
            val response = client.chat(token, "Make an events screen")
            assertEquals(HttpStatusCode.OK, response.status, response.bodyAsText())
            val state = json(response.bodyAsText())

            assertContains(host.screens.get("events")!!.draftJson!!, "Concert")
            assertNull(host.screens.get("events")!!.liveJson, "the AI never publishes")
            assertEquals("__preview-test1", state["previewId"]!!.jsonPrimitive.content)
            assertContains(host.previews.last(), "Concert")

            val turns = state["turns"]!!.jsonArray.map { it.jsonObject }
            assertEquals(listOf("user", "agent"), turns.map { it["role"]!!.jsonPrimitive.content })
            assertEquals("Make an events screen", turns[0]["text"]!!.jsonPrimitive.content)
            assertEquals("Here you go.", turns[1]["text"]!!.jsonPrimitive.content, "no fenced JSON in the chat")
            assertTrue(turns[0]["a2ui"]!!.jsonArray.isEmpty())

            val a2ui = turns[1]["a2ui"]!!.jsonArray.map { it.jsonObject }
            assertEquals("v0.9", a2ui[0]["version"]!!.jsonPrimitive.content)
            assertEquals(
                ChatA2ui.CHAT_CATALOG,
                a2ui[0]["createSurface"]!!.jsonObject["catalogId"]!!.jsonPrimitive.content,
            )
            val components = a2ui[1]["updateComponents"]!!.jsonObject["components"]!!.jsonArray.map { it.jsonObject }
            val reply = components.single { it["id"]!!.jsonPrimitive.content == "reply" }
            assertEquals("Here you go.", reply["text"]!!.jsonPrimitive.content)
            val preview = components.single { it["component"]!!.jsonPrimitive.content == ChatA2ui.SCREEN_PREVIEW }
            val turnId = preview["turn"]!!.jsonPrimitive.content
            assertEquals(turns[1]["id"]!!.jsonPrimitive.content, turnId)

            // The turn's own screen as a Remote Compose document (the fake publishing echoes the JSON).
            val document = client.call(HttpMethod.Get, "/screens/events/turns/$turnId/document", token)
            assertEquals(HttpStatusCode.OK, document.status)
            assertContains(document.bodyAsText(), "Concert")
            val userTurn = turns[0]["id"]!!.jsonPrimitive.content
            assertEquals(
                HttpStatusCode.NotFound,
                client.call(HttpMethod.Get, "/screens/events/turns/$userTurn/document", token).status,
            )
            val other = client.signIn(email = "other@example.com")
            assertEquals(
                HttpStatusCode.NotFound,
                client.call(HttpMethod.Get, "/screens/events/turns/$turnId/document", other).status,
                "only your own turns",
            )
            val events = events(a2ui)
            assertEquals(listOf("suggest", "suggest", "undo", "publish"), events.map { it.first })
            assertEquals("Darker header", events[0].second["text"])
            assertEquals("events", events[3].second["screenId"])
        }
    }

    @Test
    fun `the conversation is kept on the server and sent to the model`() {
        configureAi()
        seedScreen()
        replies += reply("One")
        replies += reply("Two")
        host.run(aiClient = ai) { client ->
            val token = client.signIn()
            client.chat(token, "first request")
            val state = json(client.chat(token, "second request").bodyAsText())

            assertContains(sentToModel[1], "first request")
            assertContains(sentToModel[1], "Here you go.")
            assertContains(sentToModel[1], "second request")
            val turns = state["turns"]!!.jsonArray.map { it.jsonObject }
            assertEquals(4, turns.size)
            assertTrue(
                events(
                    turns[1]["a2ui"]!!.jsonArray.map {
                        it.jsonObject
                    },
                ).isEmpty(),
                "old turns lose their controls",
            )
            assertEquals(
                listOf("undo", "publish"),
                events(
                    turns[3]["a2ui"]!!.jsonArray.map {
                        it.jsonObject
                    },
                ).map { it.first },
            )

            // Another phone of the same user resumes it; another editor has their own.
            val again = json(client.call(HttpMethod.Get, "/screens/events/chat", token).bodyAsText())
            assertEquals(4, again["turns"]!!.jsonArray.size)
            val other = client.signIn(email = "other@example.com")
            assertEquals(
                0,
                json(client.call(HttpMethod.Get, "/screens/events/chat", other).bodyAsText())["turns"]!!.jsonArray.size,
            )
        }
    }

    @Test
    fun `an invalid answer is kept with its problems and saves nothing`() {
        configureAi()
        seedScreen()
        replies += "Sorry, no JSON this time."
        host.run(aiClient = ai) { client ->
            val token = client.signIn()
            val before = host.screens.get("events")!!.draftJson
            val state = json(client.chat(token, "make it").bodyAsText())
            assertEquals(before, host.screens.get("events")!!.draftJson)
            val agent = state["turns"]!!.jsonArray.last().jsonObject
            assertTrue(agent["problems"]!!.jsonArray.isNotEmpty())
            assertEquals(
                listOf(ChatA2ui.UNDO, ChatA2ui.SUGGEST),
                events(
                    agent["a2ui"]!!.jsonArray.map {
                        it.jsonObject
                    },
                ).map { it.first },
            )
        }
    }

    @Test
    fun `Fix errors sends the problems and the model sees its failed answer with them`() {
        configureAi()
        seedScreen()
        // A wrong type: the decoder's own message, without offset and the "JSON input" dump.
        replies +=
            "Broken.\n```json\n{\"title\":\"Events\",\"components\":[{\"type\":\"text\",\"text\":{\"a\":1}}]}\n```"
        replies += reply("Fixed")
        host.run(aiClient = ai) { client ->
            val token = client.signIn()
            val failed = json(client.chat(token, "make it").bodyAsText())["turns"]!!.jsonArray.last().jsonObject
            val problems = failed["problems"]!!.jsonArray.map { it.jsonPrimitive.content }
            assertTrue(problems.isNotEmpty())
            problems.forEach {
                assertFalse("JSON input" in it, it)
                assertFalse("at offset" in it, it)
            }
            val fix = events(failed["a2ui"]!!.jsonArray.map { it.jsonObject }).single { it.first == ChatA2ui.SUGGEST }
            val fixText = fix.second.getValue("text")
            assertTrue(fixText.length <= MAX_CHAT_MESSAGE)
            problems.forEach { assertContains(fixText, it) }

            val fixed = client.chat(token, fixText)
            assertEquals(HttpStatusCode.OK, fixed.status, fixed.bodyAsText())
            val sent = sentToModel[1] // [2] asked for a lesson (no answer queued: none learnt)
            assertContains(sent, "Broken.", message = "the failed answer is in the history")
            assertContains(sent, "this answer was rejected")
            assertNotNull(host.screens.get("events")!!.draftJson)
            // Answered: the old failure has no Fix button any more and leaves the history.
            val turns = json(fixed.bodyAsText())["turns"]!!.jsonArray.map { it.jsonObject }
            assertTrue(
                events(turns[1]["a2ui"]!!.jsonArray.map { it.jsonObject }).none { it.first == ChatA2ui.SUGGEST },
            )
            replies += reply("Again")
            client.chat(token, "next")
            assertFalse("Broken." in sentToModel.last())
        }
    }

    @Test
    fun `undo puts the screen back and leaves the exchange out of the model history`() {
        configureAi()
        seedScreen()
        val before = host.screens.get("events")!!.draftJson
        replies += reply("Wrong")
        replies += reply("Right")
        host.run(aiClient = ai) { client ->
            val token = client.signIn()
            client.chat(token, "wrong idea")
            val undone = client.call(HttpMethod.Post, "/screens/events/undo", token)
            assertEquals(HttpStatusCode.OK, undone.status, undone.bodyAsText())
            assertEquals(before, host.screens.get("events")!!.draftJson)
            val agent = json(undone.bodyAsText())["turns"]!!.jsonArray.last().jsonObject
            assertEquals("true", agent["undone"]!!.jsonPrimitive.content)
            assertEquals(HttpStatusCode.Conflict, client.call(HttpMethod.Post, "/screens/events/undo", token).status)

            client.chat(token, "right idea")
            assertFalse("wrong idea" in sentToModel[1], "undone exchanges are not sent again")
        }
    }

    @Test
    fun `publish is an explicit call and ends the undo`() {
        configureAi()
        seedScreen()
        replies += reply("Live now")
        host.run(aiClient = ai) { client ->
            val token = client.signIn()
            client.chat(token, "make it")
            val published = client.call(HttpMethod.Post, "/screens/events/publish", token)
            assertEquals(HttpStatusCode.OK, published.status, published.bodyAsText())
            val state = json(published.bodyAsText())
            assertContains(host.screens.get("events")!!.liveJson!!, "Live now")
            assertEquals("published", state["status"]!!.jsonPrimitive.content)
            val turns = state["turns"]!!.jsonArray.map { it.jsonObject }
            assertEquals("event", turns.last()["role"]!!.jsonPrimitive.content)
            assertTrue(
                turns.all {
                    events(it["a2ui"]!!.jsonArray.map { m -> m.jsonObject }).none { e ->
                        e.first !=
                            "suggest"
                    }
                },
            )
            assertEquals(HttpStatusCode.Conflict, client.call(HttpMethod.Post, "/screens/events/undo", token).status)
            assertEquals(HttpStatusCode.Conflict, client.call(HttpMethod.Post, "/screens/events/publish", token).status)

            host.failWith = "unset secret"
            host.screens.saveDraft("events", host.screens.get("events")!!.liveJson!!)
            val failed = client.call(HttpMethod.Post, "/screens/events/publish", token)
            assertEquals(HttpStatusCode.UnprocessableEntity, failed.status)
            assertContains(failed.bodyAsText(), "unset secret")
        }
    }

    @Test
    fun `without an AI provider nothing is stored`() {
        seedScreen()
        host.run(aiClient = ai) { client ->
            val token = client.signIn()
            val response = client.chat(token, "hello")
            assertEquals(HttpStatusCode.BadRequest, response.status)
            assertEquals("ai_not_configured", json(response.bodyAsText())["code"]!!.jsonPrimitive.content)
            assertEquals(emptyList(), host.chat.turns("events", host.auth.findByEmail("editor@example.com")!!.id))
            assertEquals(HttpStatusCode.NotFound, client.chat(token, "hello", screen = "nope").status)
        }
    }

    @Test
    fun `logout revokes the token, and the token is never stored or echoed`() {
        configureAi()
        seedScreen()
        replies += reply("Hi")
        host.run(aiClient = ai) { client ->
            val token = client.signIn()
            val state = client.chat(token, "make it").bodyAsText()
            assertFalse(token in state)
            assertFalse(token in sentToModel.joinToString())
            // SQLite in WAL mode: fresh rows may still be in the `-wal` file.
            val database = listOf(host.databaseFile, host.databaseFile.resolveSibling("compose-cast.db-wal"))
                .filter { it.exists() }
                .joinToString { it.readBytes().decodeToString() }
            assertFalse(token in database, "only the token's hash is stored")

            assertEquals(HttpStatusCode.NoContent, client.call(HttpMethod.Post, "/logout", token).status)
            assertEquals(HttpStatusCode.Unauthorized, client.call(HttpMethod.Get, "/screens", token).status)
            assertContains(host.stoppedPreviews, "user:${host.auth.findByEmail("editor@example.com")!!.id}")
        }
    }

    @Test
    fun `model history drops events and undone exchanges and starts with the user`() {
        fun turn(id: Int, role: String, content: String, undone: Boolean = false, problems: String? = null) =
            ScreenChatStore.Turn(
                id,
                "s",
                1,
                role,
                content,
                problems = problems,
                undone = undone,
                createdAt = Instant.EPOCH,
            )
        val history = modelHistory(
            listOf(
                turn(1, "user", "a"),
                turn(2, "agent", "A"),
                turn(3, "user", "b"),
                turn(4, "agent", "B", undone = true),
                turn(5, "event", "published"),
                turn(6, "user", "c"),
            ),
        )
        assertEquals(listOf("user:a", "assistant:A", "user:c"), history.map { "${it.role}:${it.content}" })
        val failedNewest = modelHistory(
            listOf(
                turn(1, "user", "a"),
                turn(2, "agent", "A"),
                turn(3, "user", "b"),
                turn(4, "agent", "B", problems = "[\"bad type\"]"),
            ),
        )
        assertEquals(4, failedNewest.size, "the newest failed exchange is kept so it can be fixed")
        assertContains(failedNewest.last().content, "bad type")
        val failedOlder = modelHistory(
            listOf(
                turn(1, "user", "b"),
                turn(2, "agent", "B", problems = "[\"bad type\"]"),
                turn(3, "user", "c"),
                turn(4, "agent", "C"),
            ),
        )
        assertEquals(listOf("user:c", "assistant:C"), failedOlder.map { "${it.role}:${it.content}" })
        val long = (1..30).flatMap { listOf(turn(it * 2, "user", "u$it"), turn(it * 2 + 1, "agent", "a$it")) }
        val trimmed = modelHistory(long)
        assertTrue(trimmed.size <= MAX_CHAT_HISTORY)
        assertEquals("user", trimmed.first().role)
    }

    @Test
    fun `A2UI surfaces reference only components they define, root first`() {
        val messages = ChatA2ui.surface(
            ChatA2ui.AgentTurn(
                7,
                "events",
                "Done",
                problems = listOf("x"),
                undone = true,
                hasPreview = true,
                suggestions = listOf("Darker"),
                canUndo = true,
                canFix = true,
                canPublish = true,
            ),
        )
        assertEquals("turn-7", messages[0]["createSurface"]!!.jsonObject["surfaceId"]!!.jsonPrimitive.content)
        val components = messages[1]["updateComponents"]!!.jsonObject["components"]!!.jsonArray.map { it.jsonObject }
        assertEquals("root", components.first()["id"]!!.jsonPrimitive.content)
        val ids = components.map { it["id"]!!.jsonPrimitive.content }.toSet()
        assertEquals(ids.size, components.size, "unique ids")
        components.forEach { c ->
            val refs = (c["children"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList()) +
                listOfNotNull(c["child"]?.jsonPrimitive?.content)
            refs.forEach { assertTrue(it in ids, "${c["id"]} references unknown $it") }
            if (c["component"]!!.jsonPrimitive.content == "Button") assertNotNull(c["action"])
        }
        val plain = ChatA2ui.surface(ChatA2ui.AgentTurn(8, "events", "Only text"))
        val plainComponents = plain[1]["updateComponents"]!!.jsonObject["components"]!!.jsonArray
        assertEquals(listOf("root", "reply"), plainComponents.map { it.jsonObject["id"]!!.jsonPrimitive.content })
    }

    @Test
    fun `demoted viewer is rejected on GET routes too`() = host.run { client ->
        val token = client.signIn()
        val editorId = host.auth.findByEmail("editor@example.com")!!.id
        host.auth.updateRole(editorId, Role.VIEWER)
        host.apps.removeMember(io.composecast.server.store.AppSlug.DEFAULT, editorId)

        val response = client.call(HttpMethod.Get, "/screens", token)
        assertEquals(HttpStatusCode.Forbidden, response.status)
        assertEquals("needs_editor", json(response.bodyAsText())["code"]!!.jsonPrimitive.content)
    }

    @Test
    fun `clarifying questions emit updateDataModel with ChoicePicker and TextField and collapse after answer`() {
        configureAi()
        replies += """
            Tell me two quick things first:
            ```json
            {
              "questions": [
                {"id": "layout", "label": "Layout style", "options": ["Cards", "Compact list"], "multiple": false},
                {"id": "notes", "label": "Extra notes", "kind": "text"}
              ]
            }
            ```
        """.trimIndent()
        replies += reply("Events cards")
        host.run(aiClient = ai) { client ->
            val token = client.signIn()
            client.call(HttpMethod.Post, "/screens", token, """{"id":"events","title":"Events"}""")

            val first = client.chat(token, "Make events")
            assertEquals(HttpStatusCode.OK, first.status)
            val firstAgent = json(first.bodyAsText())["turns"]!!.jsonArray.last().jsonObject
            assertEquals(false, firstAgent["hasPreview"]!!.jsonPrimitive.content.toBoolean())
            val a2ui = firstAgent["a2ui"]!!.jsonArray.map { it.jsonObject }
            assertEquals(3, a2ui.size, "createSurface + updateDataModel + updateComponents")
            val dataValue = a2ui[1]["updateDataModel"]!!.jsonObject["value"]!!.jsonObject
            assertEquals(0, dataValue["q_layout"]!!.jsonArray.size)
            assertEquals("", dataValue["q_notes"]!!.jsonPrimitive.content)

            val components = a2ui[2]["updateComponents"]!!.jsonObject["components"]!!.jsonArray.map { it.jsonObject }
            val byId = components.associateBy { it["id"]!!.jsonPrimitive.content }
            assertEquals("ChoicePicker", byId["question-layout"]!!["component"]!!.jsonPrimitive.content)
            assertEquals("chips", byId["question-layout"]!!["displayStyle"]!!.jsonPrimitive.content)
            assertEquals("/q_layout", byId["question-layout"]!!["value"]!!.jsonObject["path"]!!.jsonPrimitive.content)
            assertEquals("TextField", byId["question-notes"]!!["component"]!!.jsonPrimitive.content)
            assertEquals("/q_notes", byId["question-notes"]!!["value"]!!.jsonObject["path"]!!.jsonPrimitive.content)
            val submitEvent = byId["questions-submit"]!!["action"]!!.jsonObject["event"]!!.jsonObject
            assertEquals("answer", submitEvent["name"]!!.jsonPrimitive.content)
            assertEquals(
                "/q_layout",
                submitEvent["context"]!!.jsonObject["Layout style"]!!.jsonObject["path"]!!.jsonPrimitive.content,
            )

            val second = client.chat(token, "Layout style: Cards")
            assertEquals(HttpStatusCode.OK, second.status)
            val turns = json(second.bodyAsText())["turns"]!!.jsonArray.map { it.jsonObject }
            assertEquals(4, turns.size)
            // The earlier question turn collapses once the user answered: no updateDataModel, no ChoicePicker.
            assertEquals(2, turns[1]["a2ui"]!!.jsonArray.size)
            assertEquals(true, turns[3]["hasPreview"]!!.jsonPrimitive.content.toBoolean())
            assertTrue(host.screens.get("events")!!.draftJson!!.contains("Events cards"))
        }
    }

    @Test
    fun `setHome switches the home screen for published screens and rejects unpublished or unknown ones`() =
        host.run { client ->
            val token = client.signIn()
            host.screens.publish("main", ScreenJson.encode(ScreenDefinition(id = "main", title = "Main")), "admin")
            host.screens.publish("news", ScreenJson.encode(ScreenDefinition(id = "news", title = "News")), "admin")
            seedScreen("draft-only")

            val missing = client.call(HttpMethod.Post, "/screens/missing/home", token)
            assertEquals(HttpStatusCode.NotFound, missing.status)
            assertEquals("not_found", json(missing.bodyAsText())["code"]!!.jsonPrimitive.content)

            val unpublished = client.call(HttpMethod.Post, "/screens/draft-only/home", token)
            assertEquals(HttpStatusCode.UnprocessableEntity, unpublished.status)
            assertEquals("not_published", json(unpublished.bodyAsText())["code"]!!.jsonPrimitive.content)

            val ok = client.call(HttpMethod.Post, "/screens/news/home", token)
            assertEquals(HttpStatusCode.OK, ok.status, ok.bodyAsText())
            val screens = json(ok.bodyAsText())["screens"]!!.jsonArray.map { it.jsonObject }
            val byId = screens.associateBy { it["id"]!!.jsonPrimitive.content }
            assertEquals(true, byId["news"]!!["home"]!!.jsonPrimitive.content.toBoolean())
            assertEquals(false, byId["main"]!!["home"]!!.jsonPrimitive.content.toBoolean())
            assertEquals("news", host.settings[io.composecast.server.store.SettingsStore.HOME_SCREEN])
        }

    @Test
    fun `publishing the first screen of an empty app marks it as home`() = host.run { client ->
        val token = client.signIn(Role.ADMIN)
        host.apps.create("xtb", "XTB")
        val created = client.call(
            HttpMethod.Post,
            "/apps/xtb/screens",
            token,
            """{"id":"home","title":"Markets"}""",
        )
        assertEquals(HttpStatusCode.Created, created.status, created.bodyAsText())
        val published = client.call(HttpMethod.Post, "/apps/xtb/screens/home/publish", token)
        assertEquals(HttpStatusCode.OK, published.status, published.bodyAsText())
        assertEquals("home", host.settings.forApp("xtb")[io.composecast.server.store.SettingsStore.HOME_SCREEN])

        val listed = client.call(HttpMethod.Get, "/apps/xtb/screens", token)
        val screens = json(listed.bodyAsText())["screens"]!!.jsonArray.map { it.jsonObject }
        assertEquals(true, screens.single()["home"]!!.jsonPrimitive.content.toBoolean())
    }

    @Test
    fun `delete removes a non-home screen and refuses to remove the home screen`() = host.run { client ->
        host.screens.publish("main", ScreenJson.encode(ScreenDefinition(id = "main", title = "Main")), "admin")
        seedScreen("temp")
        val token = client.signIn()

        val removeHome = client.call(HttpMethod.Delete, "/screens/main", token)
        assertEquals(HttpStatusCode.UnprocessableEntity, removeHome.status)
        assertEquals("cannot_delete", json(removeHome.bodyAsText())["code"]!!.jsonPrimitive.content)

        val removed = client.call(HttpMethod.Delete, "/screens/temp", token)
        assertEquals(HttpStatusCode.OK, removed.status, removed.bodyAsText())
        val ids = json(removed.bodyAsText())["screens"]!!.jsonArray.map {
            it.jsonObject["id"]!!.jsonPrimitive.content
        }
        assertFalse("temp" in ids)
        assertNull(host.screens.get("temp"))

        val missing = client.call(HttpMethod.Delete, "/screens/temp", token)
        assertEquals(HttpStatusCode.NotFound, missing.status)
    }

    @Test
    fun `clarifyingQuestions drops malformed entries and ignores replies with components`() {
        val withComponents = """```json
            {"title":"T","components":[],"questions":[{"id":"a","label":"L","kind":"text"}]}
            ```
        """.trimIndent()
        assertEquals(emptyList(), clarifyingQuestions(withComponents))

        val mixed = """```json
            {"questions":[
              {"id":"Bad Id","label":"Ignored","kind":"text"},
              {"id":"too_few","label":"Only one","options":["One"]},
              {"id":"style","label":"Style","options":["Bold","Minimal"],"multiple":true},
              {"id":"style","label":"Duplicate id","kind":"text"},
              {"id":"note","label":"Notes","kind":"text"}
            ]}
            ```
        """.trimIndent()
        assertEquals(
            listOf(
                ClarifyingQuestion("style", "Style", options = listOf("Bold", "Minimal"), multiple = true),
                ClarifyingQuestion("note", "Notes"),
            ),
            clarifyingQuestions(mixed),
        )
    }

    @Test
    fun `failed chat turn offers undo and fix without reverting the draft, undone it stays out of model history`() =
        host.run(aiClient = ai) { client ->
            configureAi()
            seedScreen()
            val token = client.signIn()

            // Turn 1: valid draft saved.
            replies += reply("Hello world")
            val valid = client.chat(token, "Add greeting")
            assertEquals(HttpStatusCode.OK, valid.status, valid.bodyAsText())
            val savedDraft = host.screens.get("events")!!.draftJson
            assertNotNull(savedDraft)

            // Turn 2: AI returns invalid JSON (unknown component field) -> fails validation, nothing saved.
            replies +=
                "Broken attempt.\n```json\n{\"title\":\"Events\",\"components\":[{\"type\":\"text\",\"bogus\":123}]}\n```"
            val failed = client.chat(token, "Break it")
            assertEquals(HttpStatusCode.OK, failed.status, failed.bodyAsText())
            val failedTurns = json(failed.bodyAsText())["turns"]!!.jsonArray.map { it.jsonObject }
            val failedAgent = failedTurns.last()
            assertTrue(failedAgent["problems"]!!.jsonArray.isNotEmpty())
            val failedEvents = events(failedAgent["a2ui"]!!.jsonArray.map { it.jsonObject }).map { it.first }
            assertEquals(listOf(ChatA2ui.UNDO, ChatA2ui.SUGGEST), failedEvents)
            assertEquals(savedDraft, host.screens.get("events")!!.draftJson)

            // Undoing the failed turn marks it undone without touching the previous valid draft,
            // and restores Undo + Publish on the previous valid turn.
            val undone = client.call(HttpMethod.Post, "/screens/events/undo", token)
            assertEquals(HttpStatusCode.OK, undone.status, undone.bodyAsText())
            assertEquals(savedDraft, host.screens.get("events")!!.draftJson)
            val afterUndoTurns = json(undone.bodyAsText())["turns"]!!.jsonArray.map { it.jsonObject }
            assertEquals(true, afterUndoTurns.last()["undone"]!!.jsonPrimitive.content.toBoolean())
            val prevValidAgent = afterUndoTurns[1]
            val prevEvents = events(prevValidAgent["a2ui"]!!.jsonArray.map { it.jsonObject }).map { it.first }
            assertEquals(listOf(ChatA2ui.UNDO, ChatA2ui.PUBLISH), prevEvents)

            // Next message must NOT send the broken JSON (or the failed prompt) back to the model.
            replies += reply("Updated cleanly")
            val next = client.chat(token, "Update greeting")
            assertEquals(HttpStatusCode.OK, next.status, next.bodyAsText())
            val lastRequest = sentToModel.last()
            assertFalse("bogus" in lastRequest, "Broken JSON leaked into model history: $lastRequest")
            assertFalse("Break it" in lastRequest, "Failed prompt leaked into model history: $lastRequest")
            assertContains(lastRequest, "Add greeting")
        }

    /** (event name, context) of every Button in a turn's A2UI messages, in order. */
    private fun events(messages: List<JsonObject>): List<Pair<String, Map<String, String>>> = messages
        .mapNotNull { it["updateComponents"]?.jsonObject?.get("components")?.jsonArray }
        .flatten()
        .map { it.jsonObject }
        .filter { it["component"]!!.jsonPrimitive.content == "Button" }
        .map { button ->
            val event = button["action"]!!.jsonObject["event"]!!.jsonObject
            event["name"]!!.jsonPrimitive.content to
                (event["context"]?.jsonObject?.mapValues { it.value.jsonPrimitive.content } ?: emptyMap())
        }
}
