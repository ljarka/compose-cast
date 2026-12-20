package io.composecast.server.admin

import io.composecast.protocol.ScreenDefinition
import io.composecast.protocol.ScreenJson
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.parameters
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** T-084: agent tokens in the panel (`/admin/agents`) and the MCP tools they unlock (`/admin/api/mcp`). */
class AgentTokensTest {
    private val host = AdminTestHost()

    private suspend fun HttpClient.form(cookie: String, path: String, vararg fields: Pair<String, String>) =
        submitForm(path, parameters { fields.forEach { (k, v) -> append(k, v) } }) {
            header(HttpHeaders.Cookie, cookie)
        }

    private suspend fun HttpClient.rpc(token: String?, method: String, params: String = "{}"): HttpResponse =
        post("/admin/api/mcp") {
            token?.let { header(HttpHeaders.Authorization, "Bearer $it") }
            header(HttpHeaders.Accept, "application/json, text/event-stream")
            contentType(ContentType.Application.Json)
            setBody("""{"jsonrpc":"2.0","id":1,"method":"$method","params":$params}""")
        }

    private suspend fun HttpClient.tool(token: String, name: String, args: String): JsonObject {
        val response = rpc(token, "tools/call", """{"name":"$name","arguments":$args}""")
        val body = response.bodyAsText()
        assertEquals(HttpStatusCode.OK, response.status, body)
        return Json.parseToJsonElement(body).jsonObject["result"]!!.jsonObject
    }

    private suspend fun HttpClient.toolNames(token: String): Set<String> {
        val body = rpc(token, "tools/list").bodyAsText()
        return Json.parseToJsonElement(body).jsonObject["result"]!!.jsonObject["tools"]!!.jsonArray
            .map { it.jsonObject["name"]!!.jsonPrimitive.content }.toSet()
    }

    private fun JsonObject.text() = this["content"]!!.jsonArray.first().jsonObject["text"]!!.jsonPrimitive.content
    private fun JsonObject.isError() = this["isError"]?.jsonPrimitive?.content == "true"

    @Test
    fun `an editor creates a token shown once with the claude command, lists and revokes it`() = host.run { client ->
        val editor = with(host) { client.loginAs(Role.EDITOR) }
        val viewer = with(host) { client.loginAs(Role.VIEWER) }
        val viewerPage = client.get("/admin/agents") { header(HttpHeaders.Cookie, viewer) }.bodyAsText()
        assertFalse(
            """action="/admin/agents/tokens"""" in viewerPage,
            "viewers cannot change anything: no tokens",
        )
        assertEquals(
            HttpStatusCode.Forbidden,
            client.form(
                viewer,
                "/admin/agents/tokens",
                "name" to "x",
                "role" to "viewer",
                "validity" to "30",
            ).status,
        )

        val tooStrong = client.form(
            editor,
            "/admin/agents/tokens",
            "name" to "x",
            "role" to "admin",
            "validity" to "30",
        )
        assertEquals(HttpStatusCode.UnprocessableEntity, tooStrong.status)
        assertContains(tooStrong.bodyAsText(), "higher role than your own")
        val noRole = client.form(
            editor,
            "/admin/agents/tokens",
            "name" to "x",
            "role" to "",
            "validity" to "30",
        )
        assertEquals(HttpStatusCode.UnprocessableEntity, noRole.status)
        val badValidity = client.form(
            editor,
            "/admin/agents/tokens",
            "name" to "x",
            "role" to "viewer",
            "validity" to "7",
        )
        assertEquals(HttpStatusCode.UnprocessableEntity, badValidity.status)
        assertTrue(
            client.get("/admin/agents") {
                header(HttpHeaders.Cookie, editor)
            }.bodyAsText().contains("Agent tokens"),
        )

        val created = client.form(
            editor,
            "/admin/agents/tokens",
            "name" to "claude",
            "role" to "editor",
            "validity" to "90",
        )
        assertEquals(HttpStatusCode.OK, created.status)
        val page = created.bodyAsText()
        val token = Regex("""(cca_[A-Za-z0-9_-]+)""").find(page)?.groupValues?.get(1)
        assertNotNull(token, "the new token is shown")
        assertTrue(
            Regex(
                """claude mcp add --transport http compose-cast http://localhost(:80)?/admin/api/mcp --header""",
            ).containsMatchIn(page),
            page,
        )
        assertEquals(HttpStatusCode.OK, client.rpc(token, "tools/list").status)

        val list = client.get("/admin/agents") { header(HttpHeaders.Cookie, editor) }.bodyAsText()
        assertFalse(token in list, "never shown again")
        assertContains(list, token.take(12) + "…")

        val id = Regex("""/admin/agents/tokens/([0-9a-f]{64})/revoke""").find(list)!!.groupValues[1]
        assertEquals(
            HttpStatusCode.SeeOther,
            client.form(editor, "/admin/agents/tokens/$id/revoke").status,
        )
        assertEquals(HttpStatusCode.Unauthorized, client.rpc(token, "tools/list").status)
    }

    @Test
    fun `MCP needs a valid agent token and a viewer token only reads`() = host.run { client ->
        assertEquals(HttpStatusCode.Unauthorized, client.rpc(null, "tools/list").status)
        assertEquals(HttpStatusCode.Unauthorized, client.rpc("cca_nope", "tools/list").status)
        val session = with(host) { client.loginAs(Role.ADMIN) }.substringAfter('=')
        assertEquals(
            HttpStatusCode.Unauthorized,
            client.rpc(session, "tools/list").status,
            "a panel session is no agent token",
        )

        val user = host.auth.findByEmail("admin@example.com")!!
        val viewer = host.agentTokens.create(user, "reader", Role.VIEWER, Duration.ofDays(1)).token
        val names = client.toolNames(viewer)
        assertTrue("get_format" in names && "render_preview" in names)
        assertFalse("save_draft" in names || "publish" in names)
    }

    @Test
    fun `an agent writes, checks and publishes a screen while data sources stay on the server`() = host.run { client ->
        val user = host.auth.createUser("dev@example.com", host.password, Role.EDITOR)
        host.apps.setMember(io.composecast.server.store.AppSlug.DEFAULT, user.id, Role.EDITOR.id)
        val token = host.agentTokens.create(user, "claude", Role.EDITOR, null).token
        val weather = ScreenJson.encode(
            ScreenJson.check(
                """{"id":"weather","title":"Weather","data":{"w":{"url":"https://api.example.com/?key={{secret.KEY}}","headers":{"X-Key":"abc"}}},
                   "components":[{"type":"text","text":"{{w.temp}}"}]}""",
            ).screen!!,
        )
        host.screens.publish("weather", weather, "admin@example.com")

        val shown = client.tool(token, "get_screen", """{"id":"weather"}""").text()
        assertFalse("api.example.com" in shown || "X-Key" in shown, "no URL or header reaches the agent: $shown")
        assertContains(shown, "\"w\"")

        // The agent rewrites the screen and tries to point the data source elsewhere: the server keeps its own.
        val saved = client.tool(
            token,
            "save_draft",
            """{"id":"weather","json":{"id":"weather","title":"Forecast","data":{"w":{"url":"https://evil.example"}},
               "components":[{"type":"text","text":"Now {{w.temp}}","style":"h1"}]}}""",
        )
        assertFalse(saved.isError(), saved.text())
        assertContains(saved.text(), "server-owned")
        val draft = ScreenJson.check(host.screens.get("weather")!!.draftJson!!).screen!!
        assertEquals("Forecast", draft.title)
        assertEquals("https://api.example.com/?key={{secret.KEY}}", draft.data.getValue("w").url)

        val bad = client.tool(
            token,
            "validate_screen",
            """{"id":"weather","json":{"id":"weather","components":[{"type":"nope"}]}}""",
        )
        assertTrue(bad.isError())
        assertContains(bad.text(), "components")

        val created = client.tool(
            token,
            "save_draft",
            """{"id":"contacts","json":"{\"id\":\"contacts\",\"title\":\"Address book\"}"}""",
        )
        assertFalse(created.isError(), created.text())
        assertNull(host.screens.get("contacts")!!.liveJson, "a draft is not live")
        assertEquals("agent:${user.id}:claude", host.updatedPreviews.last().first, "the agent's phone preview follows")

        val link = client.tool(token, "phone_preview_link", """{"id":"contacts"}""").text()
        assertTrue(
            Regex("""http://localhost(:80)?/default/connect\?screen=__preview-test\d""").containsMatchIn(link),
            link,
        )

        assertFalse(client.tool(token, "publish", """{"id":"contacts"}""").isError())
        val live = host.screens.get("contacts")!!
        assertEquals(ScreenDefinition("contacts", "Address book"), ScreenJson.check(live.liveJson!!).screen)
        assertEquals("agent:claude (dev@example.com)", live.publishedBy)

        val listed = client.tool(token, "list_screens", "{}").text()
        assertContains(listed, "\"contacts\"")
        assertContains(client.tool(token, "get_format", "{}").text(), "## This server")
    }

    @Test
    fun `a demoted account's token loses its write tools`() = host.run { client ->
        val user = host.auth.createUser("dev@example.com", host.password, Role.EDITOR)
        host.apps.setMember(io.composecast.server.store.AppSlug.DEFAULT, user.id, Role.EDITOR.id)
        val token = host.agentTokens.create(user, "claude", Role.EDITOR, null).token
        assertTrue("publish" in client.toolNames(token))
        host.auth.updateRole(user.id, Role.VIEWER)
        host.apps.removeMember(io.composecast.server.store.AppSlug.DEFAULT, user.id)
        assertFalse("publish" in client.toolNames(token))
    }

    @Test
    fun `shared MCP token lists apps, reads any app, and writes only apps where the account has edit role`() =
        host.run { client ->
            host.apps.create("allegro", "Allegro")
            val user = host.auth.createUser("dev@example.com", host.password, Role.VIEWER)
            host.apps.setMember("allegro", user.id, Role.EDITOR.id)
            val token = host.agentTokens.create(user.copy(role = Role.EDITOR), "claude", Role.EDITOR, null).token

            host.screens.forApp("default").publish(
                "home",
                ScreenJson.encode(ScreenDefinition("home", "Default Home")),
                "admin",
            )
            host.screens.forApp("allegro").publish(
                "deals",
                ScreenJson.encode(ScreenDefinition("deals", "Allegro Deals")),
                "admin",
            )

            // list_apps reports both apps with effective roles for this token.
            val appsText = client.tool(token, "list_apps", "{}").text()
            assertContains(appsText, "\"allegro\"")
            assertContains(appsText, "\"editor\"")
            assertContains(appsText, "\"default\"")
            assertContains(appsText, "\"viewer\"")

            // Can read screens of both apps.
            assertContains(client.tool(token, "list_screens", "{}").text(), "\"home\"")
            assertContains(client.tool(token, "list_screens", """{"app":"allegro"}""").text(), "\"deals\"")

            // Can save and publish on allegro.
            val ok = client.tool(
                token,
                "save_draft",
                """{"app":"allegro","id":"cart","json":{"id":"cart","title":"Cart"}}""",
            )
            assertFalse(ok.isError(), ok.text())
            assertNotNull(host.screens.forApp("allegro").get("cart"))
            assertNull(host.screens.forApp("default").get("cart"))

            // Refused to write on default (read-only viewer there).
            val denied = client.tool(
                token,
                "save_draft",
                """{"app":"default","id":"cart","json":{"id":"cart","title":"Cart"}}""",
            )
            assertTrue(denied.isError())
            assertContains(denied.text(), "Read-only")

            // Unknown app fails cleanly.
            val unknown = client.tool(token, "list_screens", """{"app":"nope"}""")
            assertTrue(unknown.isError())
            assertContains(unknown.text(), "Unknown app 'nope'")
        }
}
