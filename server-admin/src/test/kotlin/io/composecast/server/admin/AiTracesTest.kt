package io.composecast.server.admin

import io.composecast.protocol.ScreenDefinition
import io.composecast.protocol.ScreenJson
import io.composecast.server.store.AiTraceStore
import io.composecast.server.store.AppSlug
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * T-095: per-turn AI chat traces (editor + phone), Agents traces UI, and provider probe
 * (`POST /admin/agents/probe`, MCP `get_ai_traces` & `ai_probe`).
 */
internal class AiTracesTest : MobileChatTestBase() {
    private val okReply =
        "Updated.\n```json\n{\"title\":\"Events\",\"components\":[{\"type\":\"text\",\"text\":\"Hello\"}]}\n```"
    private val questionReply =
        "Quick question.\n```json\n{\"questions\":[{\"id\":\"q\",\"label\":\"Pick\",\"kind\":\"text\"}]}\n```"
    private val invalidReply =
        "Broken.\n```json\n{\"title\":\"Events\",\"components\":[{\"type\":\"not_a_component\"}]}\n```"
    private val redactedQuestionReply =
        "Twoja wiadomość zawiera tylko `[PERSON_NAME]`.\n```json\n" +
            "{\"questions\":[{\"id\":\"q\",\"label\":\"Co zmienić?\",\"kind\":\"text\"}]}\n```"

    private fun openAiResponse(content: String): String = buildJsonObject {
        put(
            "choices",
            buildJsonArray {
                add(buildJsonObject { put("message", buildJsonObject { put("content", content) }) })
            },
        )
    }.toString()

    private suspend fun HttpClient.mcpTool(token: String, name: String, args: String = "{}"): JsonObject {
        val response = post("/admin/api/mcp") {
            header(HttpHeaders.Authorization, "Bearer $token")
            header(HttpHeaders.Accept, "application/json, text/event-stream")
            contentType(ContentType.Application.Json)
            setBody("""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"$name","arguments":$args}}""")
        }
        val body = response.bodyAsText()
        assertEquals(HttpStatusCode.OK, response.status, body)
        return Json.parseToJsonElement(body).jsonObject["result"]!!.jsonObject
    }

    private fun JsonObject.text() = this["content"]!!.jsonArray.first().jsonObject["text"]!!.jsonPrimitive.content

    @Test
    fun `phone chat records ok, question, invalid, redacted, and failure traces without storing user text`() {
        val nextResponses = ArrayDeque(
            listOf(
                200 to openAiResponse(okReply),
                200 to openAiResponse(questionReply),
                200 to openAiResponse(invalidReply),
                200 to openAiResponse(redactedQuestionReply),
                502 to """{"error":"upstream secret payload: secret-user-prompt-body"}""",
            ),
        )
        val fakeClient = ComponentAiClient { _, _, _ -> nextResponses.removeFirst() }
        host.serverSettings[AppKeys.AI_PROVIDER] = "openai"
        host.serverSettings[AppKeys.AI_BASE_URL] = "https://openrouter.ai/api/v1"
        host.serverSettings[AppKeys.AI_MODEL] = "anthropic/claude-sonnet"
        seedScreen("events", "Events")

        host.run(aiClient = fakeClient) { client ->
            val token = client.signIn()
            val secretPhrase = "secret-user-prompt-body"

            assertEquals(HttpStatusCode.OK, client.chat(token, "$secretPhrase 1").status)
            assertEquals(HttpStatusCode.OK, client.chat(token, "$secretPhrase 2").status)
            assertEquals(HttpStatusCode.OK, client.chat(token, "$secretPhrase 3").status)
            val redactedResp = client.chat(token, "pokazuje się tylko zdjęcie")
            assertEquals(HttpStatusCode.OK, redactedResp.status)
            // The 6c147fc chat event warning keeps working alongside the trace.
            val redactedTurns = json(redactedResp.bodyAsText())["turns"]!!.jsonArray.map { it.jsonObject }
            assertEquals("event", redactedTurns.last()["role"]!!.jsonPrimitive.content)
            assertContains(redactedTurns.last()["text"]!!.jsonPrimitive.content, "[PERSON_NAME]")

            assertEquals(HttpStatusCode.BadGateway, client.chat(token, "$secretPhrase 5").status)

            val traces = host.traces.list()
            assertEquals(5, traces.size)
            // Newest first: failure, redacted, invalid, question, ok.
            assertEquals(
                listOf(
                    AiTraceStore.STATUS_FAILURE,
                    AiTraceStore.STATUS_REDACTED,
                    AiTraceStore.STATUS_INVALID,
                    AiTraceStore.STATUS_QUESTION,
                    AiTraceStore.STATUS_OK,
                ),
                traces.map { it.status },
            )
            assertEquals("AI provider returned HTTP 502", traces[0].detail)
            assertNull(traces[0].turnId, "failed provider call saves no chat turn")
            assertEquals("[PERSON_NAME]", traces[1].detail)
            assertNotNull(traces[1].turnId)
            assertNotNull(traces[2].detail)
            assertNotNull(traces[2].turnId)
            assertNull(traces[3].detail)
            assertNotNull(traces[3].turnId)
            assertNull(traces[4].detail)
            assertNotNull(traces[4].turnId)

            traces.forEach { t ->
                assertEquals(AppSlug.DEFAULT, t.appId)
                assertEquals("events", t.screenId)
                assertEquals("openai", t.provider)
                assertEquals("anthropic/claude-sonnet", t.model)
                assertTrue(t.requestBytes > 0)
                assertTrue(t.messagesCount >= 1)
                assertFalse(secretPhrase in t.detail.orEmpty(), "user message body must never appear in traces")
                assertFalse("upstream secret payload" in t.detail.orEmpty(), "raw error payload must never be stored")
            }
        }
    }

    @Test
    fun `visual editor chat records traces including redacted status`() {
        val nextReplies = ArrayDeque(
            listOf(
                okReply,
                "I only received `[EMAIL_ADDRESS]` instead of your instructions.",
            ),
        )
        val fakeClient = ComponentAiClient { _, _, _ -> 200 to openAiResponse(nextReplies.removeFirst()) }
        host.serverSettings[AppKeys.AI_PROVIDER] = "openai"
        host.serverSettings[AppKeys.AI_BASE_URL] = "https://api.example.com/v1"
        host.serverSettings[AppKeys.AI_MODEL] = "gpt-test"
        val initial = ScreenJson.encode(ScreenDefinition(id = "home", title = "Home"))
        host.screens.publish("home", initial, "admin@example.com")

        host.run(aiClient = fakeClient) { client ->
            val editor = with(host) { client.loginAs(Role.EDITOR) }
            val first = client.post("/admin/apps/default/screens/home/visual/ai/chat") {
                header(HttpHeaders.Cookie, editor)
                contentType(ContentType.Application.Json)
                setBody(
                    Json.encodeToString(
                        ScreenAiChatRequest.serializer(),
                        ScreenAiChatRequest(
                            expectedJson = initial,
                            messages = listOf(AiChatMessage("user", "private editor prompt")),
                        ),
                    ),
                )
            }
            assertEquals(HttpStatusCode.OK, first.status, first.bodyAsText())

            val updated = host.screens.get("home")!!.draftJson!!
            val second = client.post("/admin/apps/default/screens/home/visual/ai/chat") {
                header(HttpHeaders.Cookie, editor)
                contentType(ContentType.Application.Json)
                setBody(
                    Json.encodeToString(
                        ScreenAiChatRequest.serializer(),
                        ScreenAiChatRequest(
                            expectedJson = updated,
                            messages = listOf(AiChatMessage("user", "send alerts to me")),
                        ),
                    ),
                )
            }
            assertEquals(HttpStatusCode.UnprocessableEntity, second.status, second.bodyAsText())

            val traces = host.traces.list()
            assertEquals(2, traces.size)
            assertEquals(AiTraceStore.STATUS_REDACTED, traces[0].status)
            assertEquals("[EMAIL_ADDRESS]", traces[0].detail)
            assertNull(traces[0].turnId)
            assertEquals(AiTraceStore.STATUS_OK, traces[1].status)
            assertEquals("home", traces[1].screenId)
            assertFalse("private editor prompt" in traces.joinToString { it.detail.orEmpty() })
        }
    }

    @Test
    fun `agents page shows traces and Test provider probes healthy vs redacting providers`() {
        val probeReplies = ArrayDeque(
            listOf(
                200 to openAiResponse(PROBE_CANARY),
                200 to openAiResponse("pokazuje się tylko zdjęcie | [PERSON_NAME] | [EMAIL_ADDRESS] | +48 500 100 200"),
            ),
        )
        val fakeClient = ComponentAiClient { _, _, _ -> probeReplies.removeFirst() }
        host.serverSettings[AppKeys.AI_PROVIDER] = "openai"
        host.serverSettings[AppKeys.AI_BASE_URL] = "https://openrouter.ai/api/v1"
        host.serverSettings[AppKeys.AI_MODEL] = "claude-sonnet"

        host.run(aiClient = fakeClient) { client ->
            val viewer = with(host) { client.loginAs(Role.VIEWER) }
            val editor = with(host) { client.loginAs(Role.EDITOR) }

            val viewerPage = client.get("/admin/agents") { header(HttpHeaders.Cookie, viewer) }.bodyAsText()
            assertContains(viewerPage, "id=\"traces\"")
            assertContains(viewerPage, "No AI traces yet.")
            assertFalse("/admin/agents/probe" in viewerPage, "viewers get no probe button")
            assertEquals(
                HttpStatusCode.Forbidden,
                client.post("/admin/agents/probe") { header(HttpHeaders.Cookie, viewer) }.status,
            )

            val okProbe = client.post("/admin/agents/probe") { header(HttpHeaders.Cookie, editor) }
            assertEquals(HttpStatusCode.SeeOther, okProbe.status)
            assertEquals("/admin/agents?probed=ok#traces", okProbe.headers[HttpHeaders.Location])

            val afterOk = client.get("/admin/agents?probed=ok") { header(HttpHeaders.Cookie, editor) }.bodyAsText()
            assertContains(afterOk, "Provider probe OK")
            assertContains(afterOk, AiTraceStore.PROBE_SCREEN_ID)
            assertContains(afterOk, "claude-sonnet")

            val redProbe = client.post("/admin/agents/probe") { header(HttpHeaders.Cookie, editor) }
            assertEquals(HttpStatusCode.SeeOther, redProbe.status)
            assertEquals("/admin/agents?probed=redacted#traces", redProbe.headers[HttpHeaders.Location])

            val afterRed = client.get("/admin/agents?probed=redacted") {
                header(HttpHeaders.Cookie, editor)
            }.bodyAsText()
            assertContains(afterRed, "Provider probe detected redaction")
            assertContains(afterRed, "[PERSON_NAME], [EMAIL_ADDRESS]")
        }
    }

    @Test
    fun `MCP ai_probe detects healthy, redacting, and failing providers and get_ai_traces lists them`() {
        val probeReplies = ArrayDeque(
            listOf(
                200 to openAiResponse(PROBE_CANARY),
                200 to
                    openAiResponse(
                        "pokazuje się tylko zdjęcie | [PERSON_NAME] | jan.kowalski@example.com | +48 500 100 200",
                    ),
                503 to """{"error":"service overloaded raw payload"}""",
            ),
        )
        val fakeClient = ComponentAiClient { _, _, _ -> probeReplies.removeFirst() }
        host.serverSettings[AppKeys.AI_PROVIDER] = "openai"
        host.serverSettings[AppKeys.AI_BASE_URL] = "https://openrouter.ai/api/v1"
        host.serverSettings[AppKeys.AI_MODEL] = "claude-sonnet"
        host.apps.create("shop", "Shop")
        host.traces.append(
            AiTraceStore.NewTrace(
                appId = "shop",
                screenId = "cart",
                userId = 1,
                provider = "openai",
                model = "claude-sonnet",
                requestBytes = 900,
                messagesCount = 1,
                status = AiTraceStore.STATUS_OK,
                latencyMs = 250,
            ),
        )

        host.run(aiClient = fakeClient) { client ->
            val admin = host.auth.createUser("admin@example.com", host.password, Role.ADMIN)
            val editorToken = host.agentTokens.create(admin, "ed", Role.EDITOR, null).token
            val viewerToken = host.agentTokens.create(admin, "view", Role.VIEWER, null).token

            val healthy = Json.parseToJsonElement(client.mcpTool(editorToken, "ai_probe").text()).jsonObject
            assertEquals("ok", healthy["status"]!!.jsonPrimitive.content)
            assertEquals("false", healthy["altered"]!!.jsonPrimitive.content)

            val redacted = Json.parseToJsonElement(client.mcpTool(editorToken, "ai_probe").text()).jsonObject
            assertEquals("redacted", redacted["status"]!!.jsonPrimitive.content)
            assertEquals("true", redacted["altered"]!!.jsonPrimitive.content)
            assertContains(redacted["detail"]!!.jsonPrimitive.content, "[PERSON_NAME]")

            val failed = Json.parseToJsonElement(client.mcpTool(editorToken, "ai_probe").text()).jsonObject
            assertEquals("failure", failed["status"]!!.jsonPrimitive.content)
            assertEquals("AI provider returned HTTP 503", failed["detail"]!!.jsonPrimitive.content)

            // Viewer reads traces (all or filtered by app).
            val allTraces = Json.parseToJsonElement(
                client.mcpTool(viewerToken, "get_ai_traces", """{"limit":10}""").text(),
            )
                .jsonArray
            assertEquals(4, allTraces.size)
            assertEquals(AiTraceStore.PROBE_SCREEN_ID, allTraces[0].jsonObject["screenId"]!!.jsonPrimitive.content)
            assertEquals("failure", allTraces[0].jsonObject["status"]!!.jsonPrimitive.content)
            assertEquals("redacted", allTraces[1].jsonObject["status"]!!.jsonPrimitive.content)
            assertEquals("ok", allTraces[2].jsonObject["status"]!!.jsonPrimitive.content)

            val shopTraces = Json.parseToJsonElement(
                client.mcpTool(viewerToken, "get_ai_traces", """{"app":"shop"}""").text(),
            ).jsonArray
            assertEquals(1, shopTraces.size)
            assertEquals("cart", shopTraces[0].jsonObject["screenId"]!!.jsonPrimitive.content)

            val unknownApp = client.mcpTool(viewerToken, "get_ai_traces", """{"app":"nope"}""")
            assertEquals("true", unknownApp["isError"]?.jsonPrimitive?.content)
        }
    }
}
