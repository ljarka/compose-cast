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
internal class MobileLessonsTest : MobileChatTestBase() {
    @Test
    fun `a fixed mistake becomes a lesson the author approves, used and counted in later prompts`() {
        configureAi()
        seedScreen()
        fun gauge(prose: String, label: String) =
            "$prose\n```json\n{\"title\":\"Events\",\"components\":[{\"type\":\"gauge\",\"value\":\"68\",\"label\":$label}]}\n```"
        val refused = gauge("Oops.", "68")
        val fixedGauge = gauge("Fixed.", "\"68\"")
        replies += refused
        replies += fixedGauge
        replies +=
            "{\"lesson\":\"Write gauge label as a string, e.g. \\\"68\\\".\",\"protocolChange\":\"Accept JSON numbers in gauge.label.\"}"
        host.run(aiClient = ai) { client ->
            val token = client.signIn()
            client.chat(token, "gauge")
            val state = json(client.chat(token, "Fix errors").bodyAsText())
            assertContains(sentToModel[2], "gauge.label", message = "the lesson prompt names the signature")
            val lesson = host.lessons.find("gauge.label")!!
            assertFalse(lesson.approved)
            assertEquals("Accept JSON numbers in gauge.label.", lesson.protocolSuggestion)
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

            // In the next prompt, counted as used and helpful (gauge used, no repeat).
            replies += fixedGauge
            client.chat(token, "again")
            assertContains(sentToModel.last(), "Write gauge label as a string")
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
        replies += "x\n```json\n{\"title\":\"Events\",\"components\":[{\"type\":\"gauge\",\"value\":\"5\",\"label\":5}]}\n```"
        replies += "y\n```json\n{\"title\":\"Events\",\"components\":[{\"type\":\"gauge\",\"value\":\"5\",\"label\":\"5\"}]}\n```"
        replies += "{\"lesson\":\"Quote the label.\",\"protocolChange\":null}"
        host.run(aiClient = ai) { client ->
            val token = client.signIn()
            client.chat(token, "gauge")
            client.chat(token, "fix")
            val lesson = host.lessons.find("gauge.label")!!
            assertEquals("gauge: Quote the label.", lesson.text, "the server names the component")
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
        val refused = "x\n```json\n{\"title\":\"Events\",\"components\":[{\"type\":\"gauge\",\"value\":\"5\",\"label\":5}]}\n```"
        val fixed = "y\n```json\n{\"title\":\"Events\",\"components\":[{\"type\":\"gauge\",\"value\":\"5\",\"label\":\"5\"}]}\n```"
        replies += refused
        replies += fixed
        replies += "{\"lesson\":\"gauge: quote the label.\",\"protocolChange\":null}"
        replies += refused
        replies += fixed // no lesson prompt this time: the lesson exists
        host.run(aiClient = ai) { client ->
            val token = client.signIn()
            client.chat(token, "gauge")
            client.chat(token, "fix")
            val first = host.lessons.find("gauge.label")!!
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
