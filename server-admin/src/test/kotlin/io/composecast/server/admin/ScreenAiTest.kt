package io.composecast.server.admin

import io.composecast.protocol.Component
import io.composecast.protocol.DataSource
import io.composecast.protocol.Live
import io.composecast.protocol.ParamSpec
import io.composecast.protocol.ScreenDefinition
import io.composecast.protocol.ScreenJson
import io.composecast.protocol.ScreenValue
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ScreenAiTest {
    private val host = AdminTestHost()
    private val initial = ScreenDefinition(
        id = "main",
        title = "Shows",
        params = mapOf("category" to ParamSpec()),
        data = mapOf(
            "shows" to DataSource(
                url = "https://api.example.com/shows",
                headers = mapOf("Authorization" to "Bearer source-secret"),
            ),
        ),
        live = Live(),
        values = mapOf("page" to ScreenValue(default = "1", min = 1f, max = 10f)),
        components = listOf(Component.Text("Old screen")),
        error = listOf(Component.Text("Could not load shows")),
    )
    private val initialJson = ScreenJson.encode(initial)
    private val generated = """
        {"title":"Featured shows","components":[{"type":"column","spacing":12,"children":[{"type":"text","text":"Tonight"},
        {"type":"repeat","items":"shows","as":"show","template":[{"type":"card","children":[{"type":"text","text":"{{show.name}}"}]}]}]}]}
    """.trimIndent()

    private fun fakeAi(reply: String, onRequest: (String) -> Unit = {}) = ComponentAiClient { _, _, body ->
        onRequest(body)
        200 to buildJsonObject {
            put("message", buildJsonObject { put("content", reply) })
        }.toString()
    }

    private fun configureAi() {
        host.settings[AppKeys.AI_PROVIDER] = "ollama"
        host.settings[AppKeys.AI_BASE_URL] = "http://ai.example.com"
        host.settings[AppKeys.AI_MODEL] = "test-model"
    }

    @Test
    fun `AI screen changes save a validated draft and preserve private configuration`() {
        configureAi()
        host.screens.publish("main", initialJson, by = "import")
        var sentToModel = ""
        val ai = fakeAi("```json\n$generated\n```") { sentToModel = it }

        host.run(aiClient = ai) { client ->
            val cookie = with(host) { client.loginAs(Role.EDITOR) }
            val page = client.get("/admin/screens/main/visual") { header(HttpHeaders.Cookie, cookie) }.bodyAsText()
            assertContains(page, "AI screen assistant")
            assertContains(page, "/admin/screens/main/visual/ai.js")
            // The screen's default page (/admin/screens/{id}) renders the same editor: AI must show there too.
            val entry = client.get("/admin/screens/main") { header(HttpHeaders.Cookie, cookie) }.bodyAsText()
            assertContains(entry, "/admin/screens/main/visual/ai.js")
            assertFalse("AI is not configured" in entry)

            val response = client.post("/admin/screens/main/visual/ai/chat") {
                header(HttpHeaders.Cookie, cookie)
                contentType(ContentType.Application.Json)
                setBody(
                    Json.encodeToString(
                        ScreenAiChatRequest.serializer(),
                        ScreenAiChatRequest(initialJson, listOf(AiChatMessage("user", "Make a show list"))),
                    ),
                )
            }
            assertEquals(HttpStatusCode.OK, response.status, response.bodyAsText())
            val answer = Json.parseToJsonElement(response.bodyAsText()).jsonObject
            assertTrue(answer["problems"]!!.jsonArray.isEmpty())
            assertTrue(sentToModel.contains("shows"))
            assertFalse(sentToModel.contains("api.example.com"))
            assertFalse(sentToModel.contains("source-secret"))

            val saved = host.screens.get("main")!!.draftJson!!
            val screen = ScreenJson.decode(saved, "AI draft")
            assertEquals("Featured shows", screen.title)
            assertEquals(listOf("column"), screen.components.map { it::class.simpleName?.lowercase() })
            assertEquals(initial.params, screen.params)
            assertEquals(initial.data, screen.data)
            assertEquals(initial.live, screen.live)
            assertEquals(initial.values, screen.values)
            assertEquals(initial.error, screen.error)
            assertEquals(mapOf("main" to initialJson), host.screens.live())
            assertEquals(saved, host.updatedPreviews.single().second)
        }
    }

    @Test
    fun `undo restores the prior live screen only while the generated draft is unchanged`() {
        configureAi()
        host.screens.publish("main", initialJson, by = "import")
        host.run(aiClient = fakeAi("```json\n$generated\n```")) { client ->
            val cookie = with(host) { client.loginAs(Role.EDITOR) }
            val response = client.post("/admin/screens/main/visual/ai/chat") {
                header(HttpHeaders.Cookie, cookie)
                contentType(ContentType.Application.Json)
                setBody(
                    Json.encodeToString(
                        ScreenAiChatRequest.serializer(),
                        ScreenAiChatRequest(initialJson, listOf(AiChatMessage("user", "Create a new screen"))),
                    ),
                )
            }
            val answer = Json.parseToJsonElement(response.bodyAsText()).jsonObject
            assertFalse(answer["previousWasDraft"]!!.jsonPrimitive.content.toBoolean())

            val changedSinceAi = ScreenJson.encode(initial.copy(title = "Edited after AI"))
            host.screens.saveDraft("main", changedSinceAi)
            val staleUndo = client.post("/admin/screens/main/visual/ai/undo") {
                header(HttpHeaders.Cookie, cookie)
                contentType(ContentType.Application.Json)
                setBody(
                    Json.encodeToString(
                        ScreenAiUndoRequest.serializer(),
                        ScreenAiUndoRequest(
                            expectedJson = answer["json"]!!.jsonPrimitive.content,
                            previousJson = answer["previousJson"]!!.jsonPrimitive.content,
                            previousWasDraft = false,
                        ),
                    ),
                )
            }
            assertEquals(HttpStatusCode.Conflict, staleUndo.status)
            assertEquals(changedSinceAi, host.screens.get("main")!!.draftJson)
            host.screens.saveDraft("main", answer["json"]!!.jsonPrimitive.content)

            val undo = client.post("/admin/screens/main/visual/ai/undo") {
                header(HttpHeaders.Cookie, cookie)
                contentType(ContentType.Application.Json)
                setBody(
                    Json.encodeToString(
                        ScreenAiUndoRequest.serializer(),
                        ScreenAiUndoRequest(
                            expectedJson = answer["json"]!!.jsonPrimitive.content,
                            previousJson = answer["previousJson"]!!.jsonPrimitive.content,
                            previousWasDraft = false,
                        ),
                    ),
                )
            }
            assertEquals(HttpStatusCode.OK, undo.status)
            assertNull(host.screens.get("main")!!.draftJson)
            assertEquals(initialJson, host.screens.get("main")!!.liveJson)
            assertEquals(initialJson, host.updatedPreviews.last().second)
        }
    }

    @Test
    fun `AI rejects stale or invalid results and viewers cannot generate a screen`() {
        configureAi()
        host.screens.publish("main", initialJson, by = "import")
        var aiCalled = false
        val ai = fakeAi("""{"title":"Broken","components":[{"type":"unknown"}]}""") { aiCalled = true }

        host.run(aiClient = ai) { client ->
            val editor = with(host) { client.loginAs(Role.EDITOR) }
            val viewer = with(host) { client.loginAs(Role.VIEWER) }

            val stale = client.post("/admin/screens/main/visual/ai/chat") {
                header(HttpHeaders.Cookie, editor)
                contentType(ContentType.Application.Json)
                setBody(
                    Json.encodeToString(
                        ScreenAiChatRequest.serializer(),
                        ScreenAiChatRequest(
                            initialJson.replace("Shows", "Stale"),
                            listOf(AiChatMessage("user", "Change it")),
                        ),
                    ),
                )
            }
            assertEquals(HttpStatusCode.Conflict, stale.status)
            assertFalse(aiCalled)

            val forbidden = client.post("/admin/screens/main/visual/ai/chat") {
                header(HttpHeaders.Cookie, viewer)
                contentType(ContentType.Application.Json)
                setBody(
                    Json.encodeToString(
                        ScreenAiChatRequest.serializer(),
                        ScreenAiChatRequest(initialJson, listOf(AiChatMessage("user", "Change it"))),
                    ),
                )
            }
            assertEquals(HttpStatusCode.Forbidden, forbidden.status)

            val invalid = client.post("/admin/screens/main/visual/ai/chat") {
                header(HttpHeaders.Cookie, editor)
                contentType(ContentType.Application.Json)
                setBody(
                    Json.encodeToString(
                        ScreenAiChatRequest.serializer(),
                        ScreenAiChatRequest(initialJson, listOf(AiChatMessage("user", "Change it"))),
                    ),
                )
            }
            assertEquals(HttpStatusCode.UnprocessableEntity, invalid.status)
            assertTrue(invalid.bodyAsText().contains("type"))
            assertNull(host.screens.get("main")!!.draftJson)
            assertEquals(initialJson, host.screens.get("main")!!.liveJson)
        }
    }

    @Test
    fun `AI screen chat forwards inspiration images and rejects unsupported image MIME types`() {
        host.settings[AppKeys.AI_PROVIDER] = "openai"
        host.settings[AppKeys.AI_BASE_URL] = "http://ai.example.com/v1"
        host.settings[AppKeys.AI_MODEL] = "vision-model"
        host.screens.publish("main", initialJson, by = "import")
        var sentBody = ""
        val ai = ComponentAiClient { _, _, body ->
            sentBody = body
            200 to buildJsonObject {
                put(
                    "choices",
                    kotlinx.serialization.json.buildJsonArray {
                        add(
                            buildJsonObject {
                                put("message", buildJsonObject { put("content", "```json\n$generated\n```") })
                            },
                        )
                    },
                )
            }.toString()
        }

        host.run(aiClient = ai) { client ->
            val cookie = with(host) { client.loginAs(Role.EDITOR) }
            val rejected = client.post("/admin/screens/main/visual/ai/chat") {
                header(HttpHeaders.Cookie, cookie)
                contentType(ContentType.Application.Json)
                setBody(
                    Json.encodeToString(
                        ScreenAiChatRequest.serializer(),
                        ScreenAiChatRequest(
                            initialJson,
                            listOf(
                                AiChatMessage(
                                    role = "user",
                                    content = "Use this",
                                    imageBase64 = "AAAA",
                                    imageMime = "image/svg+xml",
                                ),
                            ),
                        ),
                    ),
                )
            }
            assertEquals(HttpStatusCode.BadRequest, rejected.status)
            assertTrue(sentBody.isEmpty())

            val ok = client.post("/admin/screens/main/visual/ai/chat") {
                header(HttpHeaders.Cookie, cookie)
                contentType(ContentType.Application.Json)
                setBody(
                    Json.encodeToString(
                        ScreenAiChatRequest.serializer(),
                        ScreenAiChatRequest(
                            initialJson,
                            listOf(
                                AiChatMessage(
                                    role = "user",
                                    content = "Use this",
                                    imageBase64 = "iVBORw0KGgo=",
                                    imageMime = "image/png",
                                ),
                            ),
                        ),
                    ),
                )
            }
            assertEquals(HttpStatusCode.OK, ok.status, ok.bodyAsText())
            assertTrue(sentBody.contains("data:image/png;base64,iVBORw0KGgo="))
        }
    }
}
