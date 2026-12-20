package io.composecast.server.admin

import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** T-083: the phone sends an inspiration image with a message; the model sees it, the chat shows it. */
internal class MobileImagesTest : MobileChatTestBase() {
    private val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3)
    private val pngBase64 = Base64.getEncoder().encodeToString(png)
    private val reply =
        "Done.\n```json\n{\"title\":\"Events\",\"components\":[{\"type\":\"text\",\"text\":\"Hi\"}]}\n```"

    private fun request(message: String, base64: String? = pngBase64, mime: String? = "image/png") =
        Json.encodeToString(ChatRequest.serializer(), ChatRequest(message, base64, mime))

    /** The images of each user message the model got in request [index] (null = none). */
    private fun imagesSent(index: Int) = Json.parseToJsonElement(sentToModel[index]).jsonObject["messages"]!!
        .jsonArray.map { it.jsonObject }.filter { it["role"]!!.jsonPrimitive.content == "user" }
        .map { it["images"]?.jsonArray?.single()?.jsonPrimitive?.content }

    @Test
    fun `an image goes to the model, is kept with the message and only the newest one is sent again`() {
        configureAi()
        seedScreen()
        repeat(3) { replies += reply }
        host.run(aiClient = ai) { client ->
            val token = client.signIn()
            val first = client.call(HttpMethod.Post, "/screens/events/chat", token, request(""))
            assertEquals(HttpStatusCode.OK, first.status, first.bodyAsText())
            assertEquals(listOf(pngBase64), imagesSent(0))
            val userTurn = json(first.bodyAsText())["turns"]!!.jsonArray.first().jsonObject
            assertEquals(IMAGE_ONLY_MESSAGE, userTurn["text"]!!.jsonPrimitive.content, "an image alone needs no text")
            assertTrue(userTurn["hasImage"]!!.jsonPrimitive.content.toBoolean())

            val image = client.call(HttpMethod.Get, "/screens/events/turns/${userTurn["id"]}/image", token)
            assertEquals("image/png", image.headers[HttpHeaders.ContentType])
            assertEquals(png.toList(), image.readRawBytes().toList())

            client.chat(token, "Darker")
            assertEquals(listOf(pngBase64, null), imagesSent(1), "the image stays in the history")

            val second = png + byteArrayOf(4)
            client.call(
                HttpMethod.Post,
                "/screens/events/chat",
                token,
                request("Like this", Base64.getEncoder().encodeToString(second)),
            )
            val sent = imagesSent(2)
            assertEquals(listOf(null, null, Base64.getEncoder().encodeToString(second)), sent, "only the newest")
            assertTrue(sentToModel[2].contains(EARLIER_IMAGE_NOTE.replace("\"", "\\\"")))
        }
    }

    @Test
    fun `a broken or disguised image is refused and nothing is asked or saved`() {
        configureAi()
        seedScreen()
        host.run(aiClient = ai) { client ->
            val token = client.signIn()
            val html = Base64.getEncoder().encodeToString("<html>".toByteArray())
            listOf(
                request("x", html, "image/png"),
                request("x", pngBase64, "image/jpeg"),
                request("x", pngBase64, "image/gif"),
                request("x", "not base64!", "image/png"),
                request("x", pngBase64, null),
            ).forEach { body ->
                val response = client.call(HttpMethod.Post, "/screens/events/chat", token, body)
                assertEquals(HttpStatusCode.BadRequest, response.status, body)
                assertEquals("invalid_image", json(response.bodyAsText())["code"]!!.jsonPrimitive.content)
            }
            assertTrue(sentToModel.isEmpty())
            assertTrue(host.chat.turns("events", 1).isEmpty() && host.chat.turns("events", 2).isEmpty())
        }
    }

    @Test
    fun `a message without an image has no image to fetch`() {
        configureAi()
        seedScreen()
        replies += reply
        host.run(aiClient = ai) { client ->
            val token = client.signIn()
            val turn = json(client.chat(token, "A list").bodyAsText())["turns"]!!.jsonArray.first().jsonObject
            assertFalse(turn["hasImage"]!!.jsonPrimitive.content.toBoolean())
            val image = client.call(HttpMethod.Get, "/screens/events/turns/${turn["id"]}/image", token)
            assertEquals(HttpStatusCode.NotFound, image.status)
        }
    }

    @Test
    fun `openai provider gets follow-up text verbatim after an image turn and warns on redaction`() {
        val openAiPayloads = mutableListOf<String>()
        val openAiReplies = ArrayDeque(
            listOf(
                reply,
                "Twoja wiadomość zawiera tylko pusty znacznik `[PERSON_NAME]`.\n```json\n" +
                    """{"questions":[{"id":"change","label":"Co zmienić?","kind":"text"}]}""" +
                    "\n```",
                "Nic nie zmieniałem.\n```json\n" +
                    """{"questions":[{"id":"change","label":"Co zmienić?","kind":"text"}]}""" +
                    "\n```",
            ),
        )
        val openAiClient = ComponentAiClient { _, _, body ->
            openAiPayloads += body
            val content = openAiReplies.removeFirst()
            200 to buildJsonObject {
                put(
                    "choices",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put("message", buildJsonObject { put("content", content) })
                            },
                        )
                    },
                )
            }.toString()
        }
        host.serverSettings[AppKeys.AI_PROVIDER] = "openai"
        host.serverSettings[AppKeys.AI_BASE_URL] = "https://openrouter.ai/api/v1"
        host.serverSettings[AppKeys.AI_MODEL] = "anthropic/claude-sonnet-5.5"
        seedScreen("details", "Szczegóły")

        val largeJpeg = ByteArray(110_818).also {
            it[0] = 0xFF.toByte()
            it[1] = 0xD8.toByte()
            it[2] = 0xFF.toByte()
            it[it.lastIndex - 1] = 0xFF.toByte()
            it[it.lastIndex] = 0xD9.toByte()
        }
        val largeJpegBase64 = Base64.getEncoder().encodeToString(largeJpeg)

        host.run(aiClient = openAiClient) { client ->
            val token = client.signIn()
            val first = client.call(
                HttpMethod.Post,
                "/screens/details/chat",
                token,
                request("stwórz ekran offer details na podstawie tego obrazka", largeJpegBase64, "image/jpeg"),
            )
            assertEquals(HttpStatusCode.OK, first.status, first.bodyAsText())

            val second = client.chat(token, "pokazuje się tylko zdjęcie", screen = "details")
            assertEquals(HttpStatusCode.OK, second.status, second.bodyAsText())
            val secondBody = json(second.bodyAsText())
            val secondTurns = secondBody["turns"]!!.jsonArray.map { it.jsonObject }
            val warningTurn = secondTurns.last()
            assertEquals("event", warningTurn["role"]!!.jsonPrimitive.content)
            assertContains(warningTurn["text"]!!.jsonPrimitive.content, "[PERSON_NAME]")
            assertContains(warningTurn["text"]!!.jsonPrimitive.content, "PII")

            val secondSent = Json.parseToJsonElement(openAiPayloads[1]).jsonObject["messages"]!!.jsonArray
            assertEquals(4, secondSent.size)
            assertEquals("user", secondSent[1].jsonObject["role"]!!.jsonPrimitive.content)
            val turn1Parts = secondSent[1].jsonObject["content"]!!.jsonArray
            assertEquals(
                "stwórz ekran offer details na podstawie tego obrazka",
                turn1Parts[0].jsonObject["text"]!!.jsonPrimitive.content,
            )
            assertTrue(
                turn1Parts[1].jsonObject["image_url"]!!.jsonObject["url"]!!.jsonPrimitive.content
                    .startsWith("data:image/jpeg;base64,"),
            )
            assertEquals("assistant", secondSent[2].jsonObject["role"]!!.jsonPrimitive.content)
            assertEquals("user", secondSent[3].jsonObject["role"]!!.jsonPrimitive.content)
            assertEquals("pokazuje się tylko zdjęcie", secondSent[3].jsonObject["content"]!!.jsonPrimitive.content)

            val third = client.chat(token, "jak to?", screen = "details")
            assertEquals(HttpStatusCode.OK, third.status, third.bodyAsText())
            val thirdSent = Json.parseToJsonElement(openAiPayloads[2]).jsonObject["messages"]!!.jsonArray
            // The diagnostic event note is never sent back to the model in history.
            assertEquals(6, thirdSent.size)
            assertEquals("pokazuje się tylko zdjęcie", thirdSent[3].jsonObject["content"]!!.jsonPrimitive.content)
            assertEquals("jak to?", thirdSent[5].jsonObject["content"]!!.jsonPrimitive.content)
        }
    }

    @Test
    fun `redaction warning is suppressed when the user typed the placeholder themselves`() {
        assertEquals(
            null,
            providerRedactionWarning("Replace [PERSON_NAME] with Anna", "I see [PERSON_NAME] in your prompt."),
        )
    }
}
