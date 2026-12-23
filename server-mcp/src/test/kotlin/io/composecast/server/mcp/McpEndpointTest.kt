package io.composecast.server.mcp

import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.response.respond
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class McpEndpointTest {
    private class FakeAuthoring : ScreenAuthoring {
        val drafts = mutableMapOf<String, String>()
        val published = mutableListOf<String>()

        override fun formatNotes() = "Lesson: use h1 for titles."
        override fun screens() = listOf(ScreenSummary("main", "Home", "published", home = true))
        override fun screen(id: String) = if (id == "main") {
            ScreenSource("main", "published", null, """{"id":"main","title":"Home"}""", listOf("weather"))
        } else {
            null
        }
        override fun components() = listOf(ComponentSummary("badge", "Badge", "A pill", mapOf("text" to "text")))
        override fun brand() = """{"primaryColor":"#FF3B5BDB"}"""
        override fun check(id: String, json: String) =
            if ("\"id\":\"$id\"" in json) CheckResult(emptyList()) else CheckResult(listOf("id: must be '$id'"))
        override fun render(id: String, json: String, dark: Boolean) =
            RenderResult(byteArrayOf(1, 2, 3), "Root\n  Text \"Home\"")
        override fun saveDraft(id: String, json: String) = check(id, json).also { if (it.ok) drafts[id] = json }
        override fun previewLink(id: String) = PreviewLink("https://cast.example.com/connect?screen=__preview-1")
        override fun publish(id: String) = CheckResult(emptyList()).also { published += id }

        var navigation = "{}"

        override fun navigation() = navigation

        override fun setNavigation(json: String) = if ("items" in json) {
            CheckResult(emptyList()).also { navigation = json }
        } else {
            CheckResult(listOf("items: missing"))
        }

        var mediaSize = 0

        override fun building() = object : AppBuilding by AppBuilding.Unsupported {
            override fun addMedia(bytes: ByteArray, description: String) =
                MediaResult("/media/file").also { mediaSize = bytes.size }
        }

        val traces = mutableListOf(
            AiTraceSummary(
                id = 1,
                appId = "default",
                screenId = "main",
                userId = 1,
                turnId = 10,
                provider = "openai",
                model = "claude-sonnet",
                requestBytes = 2048,
                messagesCount = 2,
                status = "ok",
                latencyMs = 420,
                detail = null,
                createdAt = "2026-12-20T18:00:00Z",
            ),
        )

        override fun aiTraces(app: String?, limit: Int) = traces.filter { app == null || it.appId == app }.take(limit)

        override suspend fun probeAi() = AiProbeResult(
            status = "redacted",
            provider = "openai",
            model = "claude-sonnet",
            latencyMs = 180,
            altered = true,
            detail = "[PERSON_NAME]",
            summary = "Provider altered the canary with [PERSON_NAME].",
        )
    }

    private val authoring = FakeAuthoring()

    private fun mcpTest(block: suspend ApplicationTestBuilder.() -> Unit) = testApplication {
        application {
            // Like server-app: an application-wide JSON that is not McpJson. MCP answers must not use it.
            install(ContentNegotiation) { json(Json { prettyPrint = true }) }
            routing {
                mcpEndpoint("/admin/api/mcp") { call ->
                    when (call.request.headers[HttpHeaders.Authorization]) {
                        "Bearer editor" -> McpSession(authoring, AgentCaller("agent:test", canEdit = true))
                        "Bearer viewer" -> McpSession(authoring, AgentCaller("agent:view", canEdit = false))
                        "Bearer admin" -> McpSession(
                            authoring,
                            AgentCaller("agent:admin", canEdit = true, isServerAdmin = true),
                        )
                        else -> null.also { call.respond(HttpStatusCode.Unauthorized) }
                    }
                }
            }
        }
        block()
    }

    private suspend fun ApplicationTestBuilder.rpc(token: String, method: String, params: String = "{}"): HttpResponse =
        client.post("/admin/api/mcp") {
            header(HttpHeaders.Authorization, "Bearer $token")
            header(HttpHeaders.Accept, "application/json, text/event-stream")
            contentType(ContentType.Application.Json)
            setBody("""{"jsonrpc":"2.0","id":1,"method":"$method","params":$params}""")
        }

    private suspend fun HttpResponse.result(): JsonObject {
        val body = bodyAsText()
        assertEquals(HttpStatusCode.OK, status, body)
        return Json.parseToJsonElement(body).jsonObject["result"]!!.jsonObject
    }

    private suspend fun ApplicationTestBuilder.call(token: String, tool: String, args: String): JsonObject =
        rpc(token, "tools/call", """{"name":"$tool","arguments":$args}""").result()

    private fun JsonObject.text() = this["content"]!!.jsonArray.first().jsonObject["text"]!!.jsonPrimitive.content

    @Test
    fun `initialize answers with the server's name and instructions`() = mcpTest {
        val raw = rpc(
            "editor",
            "initialize",
            """{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"test","version":"1"}}""",
        ).bodyAsText()
        assertTrue("\"jsonrpc\":\"2.0\"" in raw, "McpJson, not the app's JSON: $raw")
        val result = rpc(
            "editor",
            "initialize",
            """{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"test","version":"1"}}""",
        ).result()
        assertEquals("compose-cast", result["serverInfo"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        assertTrue("get_format" in result["instructions"]!!.jsonPrimitive.content)
    }

    @Test
    fun `a viewer token lists only the read tools`() = mcpTest {
        fun names(result: JsonObject) =
            result["tools"]!!.jsonArray.map { it.jsonObject["name"]!!.jsonPrimitive.content }.toSet()
        val viewer = names(rpc("viewer", "tools/list").result())
        val editor = names(rpc("editor", "tools/list").result())
        assertFalse("save_draft" in viewer || "publish" in viewer)
        assertEquals(
            viewer + setOf(
                "save_draft", "phone_preview_link", "publish", "set_navigation", "ai_probe",
                "set_brand", "set_home_screen", "delete_screen",
                "save_component", "publish_component", "add_media", "copy_media",
            ),
            editor,
        )
        assertTrue("get_component" in viewer && "list_media" in viewer && "get_ai_traces" in viewer)
        assertFalse("ai_probe" in viewer, "ai_probe is for editors only")
        assertFalse("create_app" in editor, "create_app is for server admins only")
        val admin = names(rpc("admin", "tools/list").result())
        assertEquals(editor + setOf("create_app", "set_app_alias"), admin)
        assertTrue("get_navigation" in viewer)
    }

    @Test
    fun `read tools return the format, screens and a rendered preview`() = mcpTest {
        val format = call("viewer", "get_format", "{}").text()
        assertTrue("# " in format && format.endsWith("Lesson: use h1 for titles."), "the bundled reference + notes")
        val screen = call("viewer", "get_screen", """{"id":"main"}""").text()
        assertTrue("\"weather\"" in screen && "\"live\"" in screen, screen)
        assertTrue(call("viewer", "get_screen", """{"id":"nope"}""")["isError"]!!.jsonPrimitive.content.toBoolean())

        val preview = call("viewer", "render_preview", """{"id":"main"}""")["content"]!!.jsonArray
        assertEquals("image", preview[0].jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("AQID", preview[0].jsonObject["data"]!!.jsonPrimitive.content)
    }

    @Test
    fun `save_draft accepts the screen as an object or a string and reports problems`() = mcpTest {
        val saved = call("editor", "save_draft", """{"id":"news","json":{"id":"news","title":"News"}}""")
        assertEquals("Draft saved.", saved.text())
        assertEquals("""{"id":"news","title":"News"}""", authoring.drafts["news"])

        val bad = call("editor", "save_draft", """{"id":"news","json":"{\"id\":\"other\"}"}""")
        assertTrue(bad["isError"]!!.jsonPrimitive.content.toBoolean())
        assertTrue("id: must be 'news'" in bad.text())

        assertEquals("Published.", call("editor", "publish", """{"id":"news"}""").text())
        val nav = """{"items":[{"id":"a","label":"A","icon":"home","screen":"a"}]}"""
        assertEquals("Navigation published.", call("editor", "set_navigation", """{"json":$nav}""").text())
        assertTrue("\"icon\":\"home\"" in call("viewer", "get_navigation", "{}").text())
        assertEquals(listOf("news"), authoring.published)
    }

    @Test
    fun `add_media takes a file of 5 MB, a third more in base64`() = mcpTest {
        val file = ByteArray(5 * 1024 * 1024)
        val base64 = Base64.getEncoder().encodeToString(file)
        assertTrue("/media/file" in call("editor", "add_media", """{"base64":"$base64"}""").text())
        assertEquals(file.size, authoring.mediaSize)
    }

    @Test
    fun `get_ai_traces and ai_probe return trace metadata and probe results`() = mcpTest {
        val listed = call("viewer", "get_ai_traces", """{"app":"default","limit":10}""").text()
        assertTrue("\"screenId\": \"main\"" in listed && "\"latencyMs\": 420" in listed, listed)
        val filtered = call("viewer", "get_ai_traces", """{"app":"other"}""").text()
        assertEquals("[]", filtered.trim())

        val probed = call("editor", "ai_probe", "{}").text()
        assertTrue("\"status\": \"redacted\"" in probed && "\"altered\": true" in probed, probed)
        assertTrue("[PERSON_NAME]" in probed, probed)
    }

    @Test
    fun `without a valid token nothing runs`() = mcpTest {
        assertEquals(HttpStatusCode.Unauthorized, rpc("wrong", "tools/list").status)
    }
}
