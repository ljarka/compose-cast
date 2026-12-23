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
import java.nio.ByteBuffer
import java.nio.ByteOrder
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

    @Test
    fun `an admin token builds a whole app - create, brand, component, media and home screen`() =
        host.run(withComponents = true, withMedia = true) { client ->
            val admin = host.auth.findByEmail("admin@example.com") ?: host.auth.createUser(
                "admin@example.com",
                host.password,
                Role.ADMIN,
            )
            val token = host.agentTokens.create(admin, "builder", Role.ADMIN, null).token
            val names = client.toolNames(token)
            assertTrue(
                names.containsAll(
                    listOf(
                        "create_app", "set_brand", "set_home_screen", "get_component", "save_component",
                        "publish_component", "list_media", "add_media", "copy_media",
                    ),
                ),
                names.toString(),
            )

            // create_app: a new app; a taken or reserved slug is refused.
            val created = client.tool(token, "create_app", """{"slug":"inpost","name":"InPost"}""")
            assertFalse(created.isError(), created.text())
            assertEquals("InPost", host.apps.get("inpost")?.name)
            assertTrue(client.tool(token, "create_app", """{"slug":"inpost","name":"Again"}""").isError())
            assertTrue(client.tool(token, "create_app", """{"slug":"admin","name":"Admin"}""").isError())

            // set_app_alias: a live link to an existing app and a published screen.
            assertFalse(client.tool(token, "set_app_alias", """{"alias":"live","app":"inpost"}""").isError())
            assertEquals("inpost", host.apps.alias("live")?.app)
            assertTrue(client.tool(token, "set_app_alias", """{"alias":"live","app":"nope"}""").isError())
            val noScreen = client.tool(token, "set_app_alias", """{"alias":"live","app":"inpost","screen":"x"}""")
            assertContains(noScreen.text(), "no published screen 'x'")

            // set_brand: checked, live, renames the app; get_brand full shows it back.
            val badBrand = client.tool(
                token,
                "set_brand",
                """{"app":"inpost","json":{"name":"InPost","primaryColor":"yellow","secondaryColor":"#404041"}}""",
            )
            assertTrue(badBrand.isError())
            assertContains(badBrand.text(), "primaryColor")
            val brand = client.tool(
                token,
                "set_brand",
                """{"app":"inpost","json":{"name":"InPost Paczkomaty","primaryColor":"#FFCD00","secondaryColor":"#404041"}}""",
            )
            assertFalse(brand.isError(), brand.text())
            assertEquals("InPost Paczkomaty", host.apps.get("inpost")?.name)
            assertContains(client.tool(token, "get_brand", """{"app":"inpost","full":true}""").text(), "#FFCD00")

            // Custom component: draft, then live; screens of that app can use it.
            val component = """{"id":"tag","description":"A tag","rcVersion":"1.0.0-alpha26",
                "params":{"label":{"description":"text"}},"body":{"type":"text","text":"{{params.label}}"}}"""
            val saved = client.tool(token, "save_component", """{"app":"inpost","id":"tag","json":$component}""")
            assertFalse(saved.isError(), saved.text())
            assertNull(host.components.forApp("inpost").get("tag")?.liveJson)
            val published = client.tool(token, "publish_component", """{"app":"inpost","id":"tag"}""")
            assertFalse(published.isError(), published.text())
            assertNotNull(host.components.forApp("inpost").get("tag")?.liveJson)
            assertNull(host.components.get("tag"), "the default app does not get it")
            assertContains(client.tool(token, "get_component", """{"app":"inpost","id":"tag"}""").text(), "A tag")

            // Media: an upload is sniffed and stored per app; copy_media brings it to another app.
            val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3)
            val b64 = java.util.Base64.getEncoder().encodeToString(png)
            assertTrue(client.tool(token, "add_media", """{"app":"inpost","base64":"bm90IGFuIGltYWdl"}""").isError())
            val added = client.tool(token, "add_media", """{"app":"inpost","base64":"$b64","description":"logo"}""")
            assertFalse(added.isError(), added.text())
            val mediaId = Regex("/media/(img-[0-9a-f]+\\.png)").find(added.text())!!.groupValues[1]
            assertEquals("image/png", host.media.forApp("inpost").get(mediaId)?.contentType)
            assertContains(client.tool(token, "list_media", """{"app":"inpost"}""").text(), mediaId)
            val copied = client.tool(token, "copy_media", """{"app":"default","from_app":"inpost","id":"$mediaId"}""")
            assertFalse(copied.isError(), copied.text())
            assertEquals("logo", host.media.forApp("default").get(mediaId)?.prompt)

            // A 3D model (T-105) is stored too, unless a screen could not show it: then the reason comes back.
            val model = client.tool(token, "add_media", """{"app":"inpost","base64":"${glb(TRIANGLES)}"}""")
            assertFalse(model.isError(), model.text())
            val modelId = Regex("/media/(model-[0-9a-f]+\\.glb)").find(model.text())!!.groupValues[1]
            assertEquals("model/gltf-binary", host.media.forApp("inpost").get(modelId)?.contentType)
            val lines = client.tool(token, "add_media", """{"app":"inpost","base64":"${glb(LINES)}"}""")
            assertTrue(lines.isError())
            assertContains(lines.text(), "This 3D model cannot be shown: ")
            assertContains(lines.text(), "triangles")

            // Home screen: only a published one.
            client.tool(token, "save_draft", """{"app":"inpost","id":"home","json":{"id":"home","title":"Home"}}""")
            val early = client.tool(token, "set_home_screen", """{"app":"inpost","id":"home"}""")
            assertTrue(early.isError())
            assertContains(early.text(), "Publish 'home' first")
            client.tool(token, "publish", """{"app":"inpost","id":"home"}""")
            val home = client.tool(token, "set_home_screen", """{"app":"inpost","id":"home"}""")
            assertFalse(home.isError(), home.text())
            assertEquals("home", host.settings.forApp("inpost")[io.composecast.server.store.SettingsStore.HOME_SCREEN])

            // delete_screen: not the home screen; another app's screen with the same id stays.
            val refused = client.tool(token, "delete_screen", """{"app":"inpost","id":"home"}""")
            assertTrue(refused.isError(), refused.text())
            client.tool(token, "save_draft", """{"app":"inpost","id":"promo","json":{"id":"promo","title":"Promo"}}""")
            client.tool(token, "publish", """{"app":"inpost","id":"promo"}""")
            host.screens.publish("promo", ScreenJson.encode(ScreenDefinition("promo", "Default promo")), "admin")
            val deleted = client.tool(token, "delete_screen", """{"app":"inpost","id":"promo"}""")
            assertFalse(deleted.isError(), deleted.text())
            assertNull(host.screens.forApp("inpost").get("promo"))
            assertNotNull(host.screens.get("promo"), "the default app's screen with the same id stays")
            assertTrue(client.tool(token, "delete_screen", """{"app":"inpost","id":"promo"}""").isError())
        }

    @Test
    fun `an editor token cannot create apps or change the brand`() = host.run(withComponents = true) { client ->
        host.apps.create("shop", "Shop")
        val user = host.auth.createUser("ed@example.com", host.password, Role.VIEWER)
        host.apps.setMember("shop", user.id, Role.EDITOR.id)
        val token = host.agentTokens.create(user.copy(role = Role.EDITOR), "claude", Role.EDITOR, null).token
        val names = client.toolNames(token)
        assertFalse("create_app" in names)
        assertTrue("save_component" in names && "set_brand" in names)
        val brand = client.tool(
            token,
            "set_brand",
            """{"app":"shop","json":{"name":"X","primaryColor":"#000000","secondaryColor":"#000000"}}""",
        )
        assertTrue(brand.isError())
        assertContains(brand.text(), "Only admins")
        assertEquals("Shop", host.apps.get("shop")?.name)
        // An admin-role token stays no server admin while the account itself is not one.
        val capped = host.agentTokens.create(user.copy(role = Role.ADMIN), "cap", Role.ADMIN, null).token
        assertFalse("create_app" in client.toolNames(capped))
    }

    /** The smallest `.glb` file as base64: three points drawn in the glTF primitive [mode]. */
    private fun glb(mode: Int): String {
        fun little(size: Int, write: ByteBuffer.() -> Unit) =
            ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).apply(write).array()
        val points = little(36) { listOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f).forEach(::putFloat) }
        val json = """{"asset":{"version":"2.0"},"nodes":[{"mesh":0}],
            "meshes":[{"primitives":[{"attributes":{"POSITION":0},"mode":$mode}]}],
            "accessors":[{"bufferView":0,"componentType":5126,"type":"VEC3","count":3}],
            "bufferViews":[{"buffer":0,"byteLength":36}],"buffers":[{"byteLength":36}]}"""
        val text = json.padEnd((json.length + 3) / 4 * 4).toByteArray()
        val file = little(28 + text.size + points.size) {
            put("glTF".toByteArray()).putInt(2).putInt(capacity())
            putInt(text.size).put("JSON".toByteArray()).put(text)
            putInt(points.size).put("BIN\u0000".toByteArray()).put(points)
        }
        return java.util.Base64.getEncoder().encodeToString(file)
    }

    private companion object {
        const val LINES = 1
        const val TRIANGLES = 4
    }
}
