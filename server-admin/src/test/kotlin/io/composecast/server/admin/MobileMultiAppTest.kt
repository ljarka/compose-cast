package io.composecast.server.admin

import io.composecast.protocol.ComponentDefinition
import io.composecast.protocol.ComponentDesign
import io.composecast.protocol.ComponentJson
import io.composecast.protocol.DesignElement
import io.composecast.protocol.DesignElementType
import io.composecast.protocol.ScreenDefinition
import io.composecast.protocol.ScreenJson
import io.composecast.server.sdk.CustomComponents
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** T-092: multi-app mobile API — server-root auth, per-app screen isolation, and read-only enforcement. */
internal class MobileMultiAppTest : MobileChatTestBase() {
    @Test
    fun `mobile API signs in at server root, isolates screens per app, and refuses writes on read-only apps`() =
        host.run(aiClient = ai) { client ->
            host.apps.create("allegro", "Allegro")
            val user = host.auth.createUser("alice@example.com", host.password, Role.VIEWER)
            host.apps.setMember("allegro", user.id, Role.EDITOR.id)

            // Login succeeds because alice can edit allegro, and returns both apps with effective roles.
            val loginRes = client.post("$api/login") {
                contentType(ContentType.Application.Json)
                setBody("""{"email":"alice@example.com","password":"${host.password}"}""")
            }
            assertEquals(HttpStatusCode.OK, loginRes.status, loginRes.bodyAsText())
            val loginBody = json(loginRes.bodyAsText())
            val token = loginBody["token"]!!.jsonPrimitive.content
            val loginApps = loginBody["apps"]!!.jsonArray.associate {
                it.jsonObject["slug"]!!.jsonPrimitive.content to it.jsonObject["canEdit"]!!.jsonPrimitive.content
            }
            assertEquals("true", loginApps["allegro"])
            assertEquals("false", loginApps["default"])

            // GET /me returns the same per-app roles without logging in again.
            val me = client.call(HttpMethod.Get, "/me", token)
            assertEquals(HttpStatusCode.OK, me.status)
            assertContains(me.bodyAsText(), "\"allegro\"")

            // Can create a screen on allegro; default does not see it.
            val created = client.call(
                HttpMethod.Post,
                "/apps/allegro/screens",
                token,
                """{"id":"deals","title":"Deals"}""",
            )
            assertEquals(HttpStatusCode.Created, created.status, created.bodyAsText())
            val allegroList = json(client.call(HttpMethod.Get, "/apps/allegro/screens", token).bodyAsText())
            assertEquals("true", allegroList["canEdit"]!!.jsonPrimitive.content)
            assertEquals(
                listOf("deals"),
                allegroList["screens"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.content },
            )

            // Can list default read-only (canEdit = false), but cannot create or chat on default.
            val defaultList = json(client.call(HttpMethod.Get, "/apps/default/screens", token).bodyAsText())
            assertEquals("false", defaultList["canEdit"]!!.jsonPrimitive.content)
            assertTrue(defaultList["screens"]!!.jsonArray.isEmpty())

            val denied = client.call(
                HttpMethod.Post,
                "/apps/default/screens",
                token,
                """{"id":"nope","title":"Nope"}""",
            )
            assertEquals(HttpStatusCode.Forbidden, denied.status)
            assertEquals("read_only", json(denied.bodyAsText())["code"]!!.jsonPrimitive.content)

            // Unknown app returns 404 unknown_app.
            val missing = client.call(HttpMethod.Get, "/apps/missing/screens", token)
            assertEquals(HttpStatusCode.NotFound, missing.status)
            assertEquals("unknown_app", json(missing.bodyAsText())["code"]!!.jsonPrimitive.content)
        }

    /**
     * Review fix: the phone chat of app B must see B's custom components only, never the default
     * app's (it used to fall back to the default app's component and media stores).
     */
    @Test
    fun `the phone chat of an app prompts with that app's custom components only`() =
        host.run(aiClient = ai, withComponents = true) { client ->
            configureAi()
            host.apps.create("allegro", "Allegro")
            host.components.publish("homepromo", component("homepromo"), by = "a@x")
            host.components.forApp("allegro").publish("dealcard", component("dealcard"), by = "a@x")
            host.screens.forApp("allegro")
                .saveDraft("deals", ScreenJson.encode(ScreenDefinition(id = "deals", title = "Deals")))
            val user = host.auth.createUser("bob@example.com", host.password, Role.VIEWER)
            host.apps.setMember("allegro", user.id, Role.EDITOR.id)
            val token = json(
                client.post("$api/login") {
                    contentType(ContentType.Application.Json)
                    setBody("""{"email":"bob@example.com","password":"${host.password}"}""")
                }.bodyAsText(),
            )["token"]!!.jsonPrimitive.content
            replies +=
                "Here you go.\n```json\n{\"title\":\"Deals\",\"components\":[{\"type\":\"text\",\"text\":\"Hi\"}]}\n```"

            val response = client.call(
                HttpMethod.Post,
                "/apps/allegro/screens/deals/chat",
                token,
                """{"message":"Add a greeting"}""",
            )

            assertEquals(HttpStatusCode.OK, response.status, response.bodyAsText())
            val prompt = sentToModel.single()
            assertContains(prompt, "dealcard")
            assertFalse("homepromo" in prompt, "the default app's component leaked into another app's prompt")
        }

    private fun component(id: String) = ComponentJson.encode(
        ComponentDefinition(
            id = id,
            title = id,
            rcVersion = CustomComponents.RC_VERSION,
            design = ComponentDesign(
                height = 120f,
                cornerRadius = 16f,
                elements = listOf(
                    DesignElement(id = "bg", type = DesignElementType.Rect, w = 360f, h = 120f, fill = "#3B5BDB"),
                ),
            ),
        ),
    )
}
