package io.composecast.server.admin

import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Base64
import kotlin.test.Test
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
}
