package io.composecast.server.admin

import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ImageAiTest {
    private val host = AdminTestHost()
    private val pngBytes = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
    )
    private val pngBase64 = Base64.getEncoder().encodeToString(pngBytes)

    @Test
    fun `OpenRouter base URL uses chat modalities with its own image config, stores asset, and serves it`() {
        host.serverSettings[AppKeys.AI_BASE_URL] = "https://other.example.com/v1"
        host.serverSettings[AppKeys.AI_API_KEY] = "sk-chat-key-must-not-be-used"
        host.serverSettings[AppKeys.AI_IMAGE_PROVIDER] = "openai"
        host.serverSettings[AppKeys.AI_IMAGE_BASE_URL] = "https://openrouter.ai/api/v1"
        host.serverSettings[AppKeys.AI_IMAGE_MODEL] = "google/gemini-2.5-flash-image-preview"
        host.serverSettings[AppKeys.AI_IMAGE_API_KEY] = "sk-or-image-secret"

        var sentUrl = ""
        var sentAuth = ""
        var sentBody = ""
        val client = ImageAiClient(
            transport = AiHttpTransport { url, headers, body ->
                sentUrl = url
                sentAuth = headers["Authorization"].orEmpty()
                sentBody = body
                200 to buildJsonObject {
                    put(
                        "choices",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put(
                                        "message",
                                        buildJsonObject {
                                            put(
                                                "images",
                                                buildJsonArray {
                                                    add(
                                                        buildJsonObject {
                                                            put(
                                                                "image_url",
                                                                buildJsonObject {
                                                                    put("url", "data:image/png;base64,$pngBase64")
                                                                },
                                                            )
                                                        },
                                                    )
                                                },
                                            )
                                        },
                                    )
                                },
                            )
                        },
                    )
                }.toString()
            },
        )

        host.run(withMedia = true, imageAiClient = client) { http ->
            val cookie = with(host) { http.loginAs(Role.EDITOR) }
            val resp = http.post("/admin/apps/default/media/generate") {
                header(HttpHeaders.Cookie, cookie)
                contentType(ContentType.Application.Json)
                setBody("""{"prompt":"Sunny mountain landscape"}""")
            }
            assertEquals(HttpStatusCode.OK, resp.status, resp.bodyAsText())
            assertEquals("https://openrouter.ai/api/v1/chat/completions", sentUrl)
            assertEquals("Bearer sk-or-image-secret", sentAuth)
            assertTrue(sentBody.contains("\"modalities\":[\"image\",\"text\"]"))

            val json = Json.parseToJsonElement(resp.bodyAsText()).jsonObject
            val id = json["id"]!!.jsonPrimitive.content
            val url = json["url"]!!.jsonPrimitive.content
            val previewUrl = json["previewUrl"]!!.jsonPrimitive.content
            assertEquals("/media/$id", url)
            assertEquals("/admin/apps/default/media/$id", previewUrl)

            val stored = assertNotNull(host.media.get(id))
            assertContentEquals(pngBytes, stored.bytes)

            val served = http.get(previewUrl) { header(HttpHeaders.Cookie, cookie) }
            assertEquals(HttpStatusCode.OK, served.status)
            assertContentEquals(pngBytes, served.bodyAsBytes())
        }
    }

    @Test
    fun `OpenAI images endpoint decodes b64_json and viewers cannot generate images`() {
        host.serverSettings[AppKeys.AI_IMAGE_PROVIDER] = "openai"
        host.serverSettings[AppKeys.AI_IMAGE_BASE_URL] = "https://api.openai.com/v1"
        host.serverSettings[AppKeys.AI_IMAGE_MODEL] = "gpt-image-1"
        host.serverSettings[AppKeys.AI_IMAGE_API_KEY] = "sk-img"

        var sentUrl = ""
        val client = ImageAiClient(
            transport = AiHttpTransport { url, _, _ ->
                sentUrl = url
                200 to buildJsonObject {
                    put(
                        "data",
                        buildJsonArray {
                            add(buildJsonObject { put("b64_json", pngBase64) })
                        },
                    )
                }.toString()
            },
        )

        host.run(withMedia = true, imageAiClient = client) { http ->
            val viewer = with(host) { http.loginAs(Role.VIEWER) }
            val forbidden = http.post("/admin/apps/default/media/generate") {
                header(HttpHeaders.Cookie, viewer)
                contentType(ContentType.Application.Json)
                setBody("""{"prompt":"Cat"}""")
            }
            assertEquals(HttpStatusCode.Forbidden, forbidden.status)

            val editor = with(host) { http.loginAs(Role.EDITOR) }
            val ok = http.post("/admin/apps/default/media/generate") {
                header(HttpHeaders.Cookie, editor)
                contentType(ContentType.Application.Json)
                setBody("""{"prompt":"Cat"}""")
            }
            assertEquals(HttpStatusCode.OK, ok.status, ok.bodyAsText())
            assertEquals("https://api.openai.com/v1/images/generations", sentUrl)
        }
    }

    @Test
    fun `oversized AI-generated images are downscaled before storing`() {
        val huge = java.io.ByteArrayOutputStream().also {
            javax.imageio.ImageIO.write(
                java.awt.image.BufferedImage(2048, 1536, java.awt.image.BufferedImage.TYPE_INT_RGB),
                "png",
                it,
            )
        }.toByteArray()
        val resized = ImageAiClient.downscaleIfLarge(GeneratedImage(huge, "image/png"))
        val decoded = javax.imageio.ImageIO.read(java.io.ByteArrayInputStream(resized.bytes))
        assertEquals(1024, decoded.width)
        assertEquals(768, decoded.height)
        assertEquals("image/jpeg", resized.contentType)
    }
}
