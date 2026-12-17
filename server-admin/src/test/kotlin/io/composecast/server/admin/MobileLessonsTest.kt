package io.composecast.server.admin

import io.composecast.protocol.ScreenDefinition
import io.composecast.protocol.ScreenJson
import io.ktor.client.HttpClient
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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** T-080 (ADR 0050): lessons in the phone chat: learnt after a fix, approved by the author, counted. */
class MobileLessonsTest {
    private val host = AdminTestHost()
    private val api = AdminPanelTest.MOBILE_API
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
        host.settings[AppKeys.AI_PROVIDER] = "ollama"
        host.settings[AppKeys.AI_BASE_URL] = "http://ai.example.com"
        host.settings[AppKeys.AI_MODEL] = "test-model"
    }

    private fun json(response: String) = Json.parseToJsonElement(response).jsonObject

    private suspend fun HttpClient.signIn(email: String = "editor@example.com"): String {
        host.auth.createUser(email, host.password, Role.EDITOR)
        val response = post("$api/login") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":"$email","password":"${host.password}"}""")
        }
        return json(response.bodyAsText())["token"]!!.jsonPrimitive.content
    }

    private suspend fun HttpClient.call(
        method: HttpMethod,
        path: String,
        token: String,
        body: String? = null,
    ): HttpResponse = request("$api$path") {
        this.method = method
        header(HttpHeaders.Authorization, "Bearer $token")
        body?.let {
            contentType(ContentType.Application.Json)
            setBody(it)
        }
    }

    private suspend fun HttpClient.chat(token: String, message: String) =
        call(HttpMethod.Post, "/screens/events/chat", token, """{"message":"$message"}""")

    private fun seedScreen() =
        host.screens.saveDraft("events", ScreenJson.encode(ScreenDefinition(id = "events", title = "Events")))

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

    @Test
    fun `a fixed mistake becomes a lesson the author approves, used and counted in later prompts`() {
        configureAi()
        seedScreen()
        fun progress(prose: String, value: String) =
            "$prose\n```json\n{\"title\":\"Events\",\"components\":[{\"type\":\"progress\",\"value\":$value}]}\n```"
        val refused = progress("Oops.", "68")
        val fixedProgress = progress("Fixed.", "\"68\"")
        replies += refused
        replies += fixedProgress
        replies +=
            "{\"lesson\":\"Write progress value as a string, e.g. \\\"68\\\".\",\"protocolChange\":\"Accept JSON numbers in progress.value.\"}"
        host.run(aiClient = ai) { client ->
            val token = client.signIn()
            client.chat(token, "progress bar")
            val state = json(client.chat(token, "Fix errors").bodyAsText())
            assertContains(sentToModel[2], "progress.value", message = "the lesson prompt names the signature")
            val lesson = host.lessons.find("progress.value")!!
            assertFalse(lesson.approved)
            assertEquals("Accept JSON numbers in progress.value.", lesson.protocolSuggestion)
            val fixTurn = state["turns"]!!.jsonArray.last().jsonObject
            val lessonEvents = events(fixTurn["a2ui"]!!.jsonArray.map { it.jsonObject })
                .filter { it.first.startsWith("lesson") }
            assertEquals(
                listOf(
                    ChatA2ui.LESSON_DISMISS to mapOf("lessonId" to "${lesson.id}"),
                    ChatA2ui.LESSON_APPROVE to mapOf("lessonId" to "${lesson.id}"),
                ),
                lessonEvents,
            )
            assertContains(fixTurn["a2ui"].toString(), "Suggested protocol change")

            // Another person cannot decide about it; the author can.
            val other = client.signIn(email = "other@example.com")
            assertEquals(
                HttpStatusCode.NotFound,
                client.call(HttpMethod.Post, "/screens/events/lessons/${lesson.id}/approve", other).status,
            )
            val approved = client.call(HttpMethod.Post, "/screens/events/lessons/${lesson.id}/approve", token)
            assertEquals(HttpStatusCode.OK, approved.status, approved.bodyAsText())
            assertTrue(host.lessons.get(lesson.id)!!.approved)
            assertContains(approved.bodyAsText(), "Lesson saved")

            // In the next prompt, counted as used and helpful (progress used, no repeat).
            replies += fixedProgress
            client.chat(token, "again")
            assertContains(sentToModel.last(), "Write progress value as a string")
            assertEquals(1, host.lessons.get(lesson.id)!!.uses)
            assertEquals(0, host.lessons.get(lesson.id)!!.repeats)
            // A repeat of the same error is counted as such.
            replies += refused
            client.chat(token, "and again")
            assertEquals(1, host.lessons.get(lesson.id)!!.repeats)
        }
    }

    @Test
    fun `dismissing a lesson removes it`() {
        configureAi()
        seedScreen()
        replies += "x\n```json\n{\"title\":\"Events\",\"components\":[{\"type\":\"gauge\",\"value\":5}]}\n```"
        replies += "y\n```json\n{\"title\":\"Events\",\"components\":[{\"type\":\"gauge\",\"value\":\"5\"}]}\n```"
        replies += "{\"lesson\":\"Quote the value.\",\"protocolChange\":null}"
        host.run(aiClient = ai) { client ->
            val token = client.signIn()
            client.chat(token, "gauge")
            client.chat(token, "fix")
            val lesson = host.lessons.find("gauge.value")!!
            assertEquals("gauge: Quote the value.", lesson.text, "the server names the component")
            assertEquals(null, lesson.protocolSuggestion)
            val dismissed = client.call(HttpMethod.Post, "/screens/events/lessons/${lesson.id}/dismiss", token)
            assertEquals(HttpStatusCode.OK, dismissed.status)
            assertEquals(null, host.lessons.get(lesson.id))
            assertFalse("lesson_approve" in dismissed.bodyAsText())
        }
    }

    @Test
    fun `the same error fixed again moves the waiting lesson's card to the new turn`() {
        configureAi()
        seedScreen()
        val refused = "x\n```json\n{\"title\":\"Events\",\"components\":[{\"type\":\"gauge\",\"value\":5}]}\n```"
        val fixed = "y\n```json\n{\"title\":\"Events\",\"components\":[{\"type\":\"gauge\",\"value\":\"5\"}]}\n```"
        replies += refused
        replies += fixed
        replies += "{\"lesson\":\"gauge: quote the value.\",\"protocolChange\":null}"
        replies += refused
        replies += fixed // no lesson prompt this time: the lesson exists
        host.run(aiClient = ai) { client ->
            val token = client.signIn()
            client.chat(token, "gauge")
            client.chat(token, "fix")
            val first = host.lessons.find("gauge.value")!!
            client.chat(token, "gauge again")
            val state = json(client.chat(token, "fix again").bodyAsText())
            val moved = host.lessons.get(first.id)!!
            assertEquals(2, moved.occurrences)
            val lastTurn = state["turns"]!!.jsonArray.last().jsonObject
            assertEquals(lastTurn["id"]!!.jsonPrimitive.content.toInt(), moved.turnId)
            assertTrue(
                events(lastTurn["a2ui"]!!.jsonArray.map { it.jsonObject }).any {
                    it.first ==
                        ChatA2ui.LESSON_APPROVE
                },
            )
            assertTrue(replies.isEmpty())
        }
    }
}
