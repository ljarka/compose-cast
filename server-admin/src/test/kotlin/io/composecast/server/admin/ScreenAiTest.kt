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

    /** What the system prompt tells the model about modifiers, colors and bindings is what the validation does. */
    @Test
    fun `prompt rules match the screen validation`() {
        fun problems(component: String) = ScreenJson.check(
            """{"id":"s","title":"S","components":[{"type":"row","children":[$component]}]}""",
        ).problems
        // Allowed as the prompt says.
        listOf(
            """{"type":"text","text":"Hello Anna!","modifier":{"scroll":"vertical","padding":{"start":8}}}""",
            """{"type":"custom","component":"tile","args":{"n":"1"},"modifier":{"width":96,"height":96,"weight":1}}""",
            """{"type":"text","text":"x","color":"#FF5A00"}""",
            """{"type":"custom","component":"tile","args":{"bg":"{{brand.primaryColor}}"}}""",
        ).forEach { assertEquals(emptyList(), problems(it), it) }
        // Rejected, and named in the prompt as mistakes to avoid.
        listOf(
            """{"type":"text","text":"x","modifier":{"scroll":true}}""",
            """{"type":"text","text":"Hello {{user.name}}"}""",
            """{"type":"text","text":"x","color":"{{brand.primary}}"}""",
        ).forEach { assertTrue(problems(it).isNotEmpty(), "should be refused: $it") }
        val prompt = ScreenAi.systemPrompt(
            title = "S",
            components = kotlinx.serialization.json.JsonArray(emptyList()),
            dataSourceNames = emptyList(),
            parameterNames = emptyList(),
            valueNames = emptyList(),
            customComponents = emptyMap(),
            canCreateCustomComponents = true,
            brandColorsJson = "{}",
        )
        listOf("never true/false", "Never invent placeholders", "{{brand.<field>}}", "custom included")
            .forEach { assertContains(prompt, it) }
    }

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
        host.serverSettings[AppKeys.AI_PROVIDER] = "ollama"
        host.serverSettings[AppKeys.AI_BASE_URL] = "http://ai.example.com"
        host.serverSettings[AppKeys.AI_MODEL] = "test-model"
    }

    @Test
    fun `AI screen changes save a validated draft and preserve private configuration`() {
        configureAi()
        host.screens.publish("main", initialJson, by = "import")
        var sentToModel = ""
        val ai = fakeAi("```json\n$generated\n```") { sentToModel = it }

        host.run(aiClient = ai) { client ->
            val cookie = with(host) { client.loginAs(Role.EDITOR) }
            val page = client.get("/admin/apps/default/screens/main/visual") {
                header(HttpHeaders.Cookie, cookie)
            }.bodyAsText()
            assertContains(page, "AI screen assistant")
            assertContains(page, "/admin/apps/default/screens/main/visual/ai.js")
            // The screen's default page (/admin/apps/default/screens/{id}) renders the same editor: AI must show there too.
            val entry = client.get("/admin/apps/default/screens/main") {
                header(HttpHeaders.Cookie, cookie)
            }.bodyAsText()
            assertContains(entry, "/admin/apps/default/screens/main/visual/ai.js")
            assertFalse("AI is not configured" in entry)

            val response = client.post("/admin/apps/default/screens/main/visual/ai/chat") {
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
            val response = client.post("/admin/apps/default/screens/main/visual/ai/chat") {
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
            val staleUndo = client.post("/admin/apps/default/screens/main/visual/ai/undo") {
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

            val undo = client.post("/admin/apps/default/screens/main/visual/ai/undo") {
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

            val stale = client.post("/admin/apps/default/screens/main/visual/ai/chat") {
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

            val forbidden = client.post("/admin/apps/default/screens/main/visual/ai/chat") {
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

            val invalid = client.post("/admin/apps/default/screens/main/visual/ai/chat") {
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
        host.serverSettings[AppKeys.AI_PROVIDER] = "openai"
        host.serverSettings[AppKeys.AI_BASE_URL] = "http://ai.example.com/v1"
        host.serverSettings[AppKeys.AI_MODEL] = "vision-model"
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
            val rejected = client.post("/admin/apps/default/screens/main/visual/ai/chat") {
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

            val ok = client.post("/admin/apps/default/screens/main/visual/ai/chat") {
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

    @Test
    fun `AI screen chat creates newComponents, composes screen with them, and cleans them up on undo`() {
        configureAi()
        host.screens.publish("main", initialJson, by = "import")
        val existingHero = """
            {
              "id": "existing-badge",
              "title": "Existing Badge",
              "description": "Status pill",
              "version": 1,
              "rcVersion": "${io.composecast.server.sdk.CustomComponents.RC_VERSION}",
              "minApiLevel": 8,
              "params": { "label": { "type": "text", "default": "New" } },
              "design": {
                "width": 120,
                "height": 32,
                "cornerRadius": 16,
                "elements": [
                  { "id": "bg", "type": "rect", "x": 0, "y": 0, "w": 120, "h": 32, "fill": "#3B5BDB", "radius": 16 },
                  { "id": "t", "type": "text", "x": 8, "y": 6, "w": 104, "h": 20, "text": "{{params.label}}", "fontSize": 14, "fill": "#FFFFFF" }
                ]
              }
            }
        """.trimIndent()
        host.components.publish("existing-badge", existingHero, by = "import")

        val withNewComponent = """
            {
              "title": "Weather",
              "newComponents": [
                {
                  "id": "weather-hero",
                  "title": "Weather Hero",
                  "version": 1,
                  "rcVersion": "${io.composecast.server.sdk.CustomComponents.RC_VERSION}",
                  "minApiLevel": 8,
                  "params": { "city": { "type": "text" } },
                  "design": {
                    "width": 360,
                    "height": 120,
                    "cornerRadius": 16,
                    "elements": [
                      { "id": "bg", "type": "rect", "x": 0, "y": 0, "w": 360, "h": 120, "anchor": "stretch", "fill": "#1D4ED8", "radius": 16 },
                      { "id": "city", "type": "text", "x": 16, "y": 24, "w": 240, "h": 32, "text": "{{params.city}}", "fontSize": 24, "fill": "#FFFFFF" }
                    ]
                  }
                }
              ],
              "components": [
                { "type": "custom", "component": "weather-hero", "args": { "city": "Warsaw" } },
                { "type": "custom", "component": "existing-badge", "args": { "label": "Live" } }
              ]
            }
        """.trimIndent()

        var sentPrompt = ""
        val ai = fakeAi("```json\n$withNewComponent\n```") { sentPrompt = it }
        host.run(withComponents = true, aiClient = ai) { client ->
            val cookie = with(host) { client.loginAs(Role.EDITOR) }
            val response = client.post("/admin/apps/default/screens/main/visual/ai/chat") {
                header(HttpHeaders.Cookie, cookie)
                contentType(ContentType.Application.Json)
                setBody(
                    Json.encodeToString(
                        ScreenAiChatRequest.serializer(),
                        ScreenAiChatRequest(initialJson, listOf(AiChatMessage("user", "Build a weather screen"))),
                    ),
                )
            }
            assertEquals(HttpStatusCode.OK, response.status, response.bodyAsText())
            assertTrue(sentPrompt.contains("existing-badge"))
            assertTrue(sentPrompt.contains("label:text(default=New)"))
            assertTrue(sentPrompt.contains("newComponents"))

            val answer = Json.parseToJsonElement(response.bodyAsText()).jsonObject
            assertEquals(
                listOf("weather-hero"),
                answer["createdComponents"]!!.jsonArray.map {
                    it.jsonPrimitive.content
                },
            )
            assertTrue(host.components.live().containsKey("weather-hero"))
            assertTrue(host.screens.get("main")!!.draftJson!!.contains("weather-hero"))

            val undo = client.post("/admin/apps/default/screens/main/visual/ai/undo") {
                header(HttpHeaders.Cookie, cookie)
                contentType(ContentType.Application.Json)
                setBody(
                    Json.encodeToString(
                        ScreenAiUndoRequest.serializer(),
                        ScreenAiUndoRequest(
                            expectedJson = answer["json"]!!.jsonPrimitive.content,
                            previousJson = answer["previousJson"]!!.jsonPrimitive.content,
                            previousWasDraft = false,
                            createdComponents = listOf("weather-hero"),
                        ),
                    ),
                )
            }
            assertEquals(HttpStatusCode.OK, undo.status, undo.bodyAsText())
            assertNull(host.components.get("weather-hero"))
            assertTrue(host.components.live().containsKey("existing-badge"))
        }
    }

    @Test
    fun `AI screen chat rejects unknown custom component or missing required args without saving`() {
        configureAi()
        host.screens.publish("main", initialJson, by = "import")
        val broken = """
            {"title":"Broken","components":[{"type":"custom","component":"missing-widget","args":{}}]}
        """.trimIndent()
        host.run(withComponents = true, aiClient = fakeAi("```json\n$broken\n```")) { client ->
            val cookie = with(host) { client.loginAs(Role.EDITOR) }
            val response = client.post("/admin/apps/default/screens/main/visual/ai/chat") {
                header(HttpHeaders.Cookie, cookie)
                contentType(ContentType.Application.Json)
                setBody(
                    Json.encodeToString(
                        ScreenAiChatRequest.serializer(),
                        ScreenAiChatRequest(initialJson, listOf(AiChatMessage("user", "Use a widget"))),
                    ),
                )
            }
            assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
            assertTrue(response.bodyAsText().contains("missing-widget"))
            assertNull(host.screens.get("main")!!.draftJson)
        }
    }

    @Test
    fun `AI screen chat generates newImages, substitutes placeholders, and removes them on undo`() {
        configureAi()
        host.serverSettings[AppKeys.AI_IMAGE_PROVIDER] = "openai"
        host.serverSettings[AppKeys.AI_IMAGE_BASE_URL] = "http://img.example.com/v1"
        host.serverSettings[AppKeys.AI_IMAGE_MODEL] = "gpt-image-1"
        host.screens.publish("main", initialJson, by = "import")

        val pngBytes = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
        )
        val pngBase64 = java.util.Base64.getEncoder().encodeToString(pngBytes)
        val imageAi = ImageAiClient(
            transport = AiHttpTransport { _, _, _ ->
                200 to buildJsonObject {
                    put(
                        "data",
                        kotlinx.serialization.json.buildJsonArray {
                            add(buildJsonObject { put("b64_json", pngBase64) })
                        },
                    )
                }.toString()
            },
        )
        val withNewImage = """
            {
              "title": "Welcome",
              "newImages": [
                { "key": "hero", "prompt": "Warm sunrise illustration" }
              ],
              "components": [
                { "type": "image", "url": "{{newImage.hero}}", "alt": "Sunrise" }
              ]
            }
        """.trimIndent()

        var sentPrompt = ""
        val ai = fakeAi("```json\n$withNewImage\n```") { sentPrompt = it }
        host.run(withMedia = true, aiClient = ai, imageAiClient = imageAi) { client ->
            val cookie = with(host) { client.loginAs(Role.EDITOR) }
            val response = client.post("/admin/apps/default/screens/main/visual/ai/chat") {
                header(HttpHeaders.Cookie, cookie)
                contentType(ContentType.Application.Json)
                setBody(
                    Json.encodeToString(
                        ScreenAiChatRequest.serializer(),
                        ScreenAiChatRequest(initialJson, listOf(AiChatMessage("user", "Add a hero image"))),
                    ),
                )
            }
            assertEquals(HttpStatusCode.OK, response.status, response.bodyAsText())
            assertTrue(sentPrompt.contains("newImages"))

            val answer = Json.parseToJsonElement(response.bodyAsText()).jsonObject
            val createdImages = answer["createdImages"]!!.jsonArray
            assertEquals(1, createdImages.size)
            val mediaId = createdImages[0].jsonObject["id"]!!.jsonPrimitive.content
            val draft = host.screens.get("main")!!.draftJson!!
            assertTrue(draft.contains("/media/$mediaId"))
            assertFalse(draft.contains("{{newImage.hero}}"))
            assertTrue(host.media.get(mediaId) != null)

            val undo = client.post("/admin/apps/default/screens/main/visual/ai/undo") {
                header(HttpHeaders.Cookie, cookie)
                contentType(ContentType.Application.Json)
                setBody(
                    Json.encodeToString(
                        ScreenAiUndoRequest.serializer(),
                        ScreenAiUndoRequest(
                            expectedJson = answer["json"]!!.jsonPrimitive.content,
                            previousJson = answer["previousJson"]!!.jsonPrimitive.content,
                            previousWasDraft = false,
                            createdImages = listOf(mediaId),
                        ),
                    ),
                )
            }
            assertEquals(HttpStatusCode.OK, undo.status, undo.bodyAsText())
            assertNull(host.media.get(mediaId))
        }
    }
}
