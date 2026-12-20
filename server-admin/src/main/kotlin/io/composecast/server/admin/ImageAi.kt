package io.composecast.server.admin

import io.composecast.server.sdk.HttpImageLoader
import io.composecast.server.sdk.ImageLoader
import io.composecast.server.store.MediaStore
import io.composecast.server.store.ServerSettingsStore
import io.ktor.http.CacheControl
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.util.AttributeKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.SecureRandom
import java.time.Duration
import java.util.Base64
import javax.imageio.ImageIO
import kotlin.math.max
import kotlin.math.roundToInt

internal val MediaStoreKey = AttributeKey<MediaStore>("composecast.media")
internal val ImageAiClientKey = AttributeKey<ImageAiClient>("composecast.imageAi")

internal data class ImageAiConfig(
    val provider: String,
    val baseUrl: String,
    val model: String,
    val apiKey: String = "",
) {
    companion object {
        fun from(settings: ServerSettingsStore): ImageAiConfig? {
            val provider = settings[AppKeys.AI_IMAGE_PROVIDER]?.trim()?.lowercase().orEmpty()
            val baseUrl = settings[AppKeys.AI_IMAGE_BASE_URL]?.trim()?.trimEnd('/').orEmpty()
            val model = settings[AppKeys.AI_IMAGE_MODEL]?.trim().orEmpty()
            if (provider.isEmpty() || baseUrl.isEmpty() || model.isEmpty()) return null
            val apiKey = settings[AppKeys.AI_IMAGE_API_KEY]?.trim().orEmpty()
            return ImageAiConfig(provider = provider, baseUrl = baseUrl, model = model, apiKey = apiKey)
        }
    }
}

internal class GeneratedImage(val bytes: ByteArray, val contentType: String)

internal data class SavedGeneratedImage(
    val id: String,
    val url: String,
    val previewUrl: String,
    val contentType: String,
)

@Serializable
internal data class GenerateImageRequest(val prompt: String = "")

/**
 * Generates images via OpenRouter (`/chat/completions` with `modalities: ["image", "text"]`)
 * or OpenAI-compatible (`/images/generations`) APIs.
 */
internal class ImageAiClient(
    private val transport: AiHttpTransport = DefaultTransport,
    private val imageLoader: ImageLoader = HttpImageLoader(),
) {
    fun generate(config: ImageAiConfig, prompt: String): GeneratedImage {
        val trimmed = prompt.trim()
        require(trimmed.isNotEmpty()) { "Prompt cannot be empty." }
        return when (config.provider) {
            "openai" -> if (usesChatImageModalities(config.baseUrl)) {
                generateOpenRouter(config, trimmed)
            } else {
                generateOpenAi(config, trimmed)
            }
            else -> error("Unsupported AI image provider: ${config.provider}")
        }
    }

    private fun usesChatImageModalities(baseUrl: String): Boolean {
        val host = runCatching { URI(baseUrl).host?.lowercase() }.getOrNull().orEmpty()
        return baseUrl.endsWith("/chat/completions") || host == "openrouter.ai" || host.endsWith(".openrouter.ai")
    }

    fun generateAndStore(
        config: ImageAiConfig,
        media: MediaStore,
        prompt: String,
        previewBase: String = "/admin",
    ): SavedGeneratedImage {
        val generated = downscaleIfLarge(generate(config, prompt))
        val ext = when (generated.contentType) {
            "image/jpeg" -> "jpg"
            "image/webp" -> "webp"
            else -> "png"
        }
        val id = "img-${randomHex(12)}.$ext"
        media.save(id, generated.contentType, generated.bytes, prompt.trim())
        return SavedGeneratedImage(
            id = id,
            url = "/media/$id",
            previewUrl = "$previewBase/media/$id",
            contentType = generated.contentType,
        )
    }

    private fun generateOpenRouter(config: ImageAiConfig, prompt: String): GeneratedImage {
        val payload = buildJsonObject {
            put("model", config.model)
            put(
                "modalities",
                buildJsonArray {
                    add(JsonPrimitive("image"))
                    add(JsonPrimitive("text"))
                },
            )
            put(
                "messages",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("role", "user")
                            put("content", prompt)
                        },
                    )
                },
            )
        }
        val url = if (config.baseUrl.endsWith("/chat/completions")) {
            config.baseUrl
        } else {
            "${config.baseUrl}/chat/completions"
        }
        val (status, body) = transport.postJson(url, authHeaders(config), payload.toString())
        check(status in 200..299) { "Image AI provider returned HTTP $status: ${body.take(300)}" }
        val root = Json.parseToJsonElement(body).jsonObject
        val message = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonObject
        val imageUrl = extractOpenRouterImageUrl(message)
            ?: error("Image AI provider returned no image in the response.")
        return decodeImageUrl(imageUrl)
    }

    private fun generateOpenAi(config: ImageAiConfig, prompt: String): GeneratedImage {
        val payload = buildJsonObject {
            put("model", config.model)
            put("prompt", prompt)
            put("n", 1)
            if (!config.model.startsWith("gpt-image")) {
                put("response_format", "b64_json")
            }
        }
        val url = if (config.baseUrl.endsWith("/images/generations")) {
            config.baseUrl
        } else {
            "${config.baseUrl}/images/generations"
        }
        val (status, body) = transport.postJson(url, authHeaders(config), payload.toString())
        check(status in 200..299) { "Image AI provider returned HTTP $status: ${body.take(300)}" }
        val root = Json.parseToJsonElement(body).jsonObject
        val first = root["data"]?.jsonArray?.firstOrNull()?.jsonObject
            ?: error("Image AI provider returned an empty data array.")
        val b64 = first["b64_json"]?.jsonPrimitive?.contentOrNull
        if (!b64.isNullOrBlank()) {
            return validateBytes(Base64.getDecoder().decode(b64), null)
        }
        val remoteUrl = first["url"]?.jsonPrimitive?.contentOrNull
            ?: error("Image AI provider returned neither b64_json nor url.")
        return decodeImageUrl(remoteUrl)
    }

    private fun extractOpenRouterImageUrl(message: JsonObject?): String? {
        if (message == null) return null
        val images = message["images"] as? JsonArray
        images?.firstOrNull()?.jsonObject?.let { img ->
            val nested = img["image_url"]?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull
            if (!nested.isNullOrBlank()) return nested
            val direct = img["url"]?.jsonPrimitive?.contentOrNull
            if (!direct.isNullOrBlank()) return direct
        }
        val content = message["content"] as? JsonArray
        content?.forEach { part ->
            val obj = part as? JsonObject ?: return@forEach
            val nested = obj["image_url"]?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull
            if (!nested.isNullOrBlank()) return nested
        }
        return null
    }

    private fun decodeImageUrl(url: String): GeneratedImage {
        if (url.startsWith("data:")) {
            val comma = url.indexOf(',')
            require(comma > 5 && url.substring(5, comma).contains(";base64")) {
                "Image AI returned an unsupported data URI."
            }
            val mime = url.substring(5, url.indexOf(';')).trim().lowercase()
            val bytes = Base64.getDecoder().decode(url.substring(comma + 1).replace("\\s".toRegex(), ""))
            return validateBytes(bytes, mime)
        }
        val bytes = imageLoader.load(url)
        return validateBytes(bytes, null)
    }

    private fun validateBytes(bytes: ByteArray, declaredMime: String?): GeneratedImage {
        require(bytes.isNotEmpty()) { "Generated image was empty." }
        require(bytes.size <= MAX_GENERATED_IMAGE_BYTES) { "Generated image exceeded 5 MB limit." }
        val detected = detectMime(bytes)
            ?: declaredMime?.takeIf { it in ComponentAiClient.ALLOWED_IMAGE_MIMES }
            ?: error("Generated image must be PNG, JPEG, or WebP.")
        return GeneratedImage(bytes, detected)
    }

    private fun authHeaders(config: ImageAiConfig): Map<String, String> = buildMap {
        put("Content-Type", "application/json")
        if (config.apiKey.isNotBlank()) put("Authorization", "Bearer ${config.apiKey}")
    }

    companion object {
        const val MAX_GENERATED_IMAGE_BYTES = 5 * 1024 * 1024

        /**
         * Longest side kept for AI-generated images (1024 px ≈ 4 MB RGBA max): keeps images sharp
         * on phones while preventing a few generated images from hitting Remote Compose's 20 MB
         * per-document bitmap limit (and bloating SQLite).
         */
        const val MAX_GENERATED_IMAGE_DIM = 1024
        private val RNG = SecureRandom()

        internal fun downscaleIfLarge(image: GeneratedImage, maxDim: Int = MAX_GENERATED_IMAGE_DIM): GeneratedImage {
            val decoded = runCatching { ImageIO.read(ByteArrayInputStream(image.bytes)) }.getOrNull() ?: return image
            val longest = max(decoded.width, decoded.height)
            if (longest <= maxDim) return image
            val scale = maxDim.toDouble() / longest.toDouble()
            val newW = max(1, (decoded.width * scale).roundToInt())
            val newH = max(1, (decoded.height * scale).roundToInt())
            val hasAlpha = decoded.colorModel.hasAlpha()
            val target = BufferedImage(
                newW,
                newH,
                if (hasAlpha) BufferedImage.TYPE_INT_ARGB else BufferedImage.TYPE_INT_RGB,
            )
            val g = target.createGraphics()
            try {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
                g.drawImage(decoded, 0, 0, newW, newH, null)
            } finally {
                g.dispose()
            }
            val out = ByteArrayOutputStream()
            val (format, mime) = if (hasAlpha) "png" to "image/png" else "jpg" to "image/jpeg"
            if (!ImageIO.write(target, format, out)) return image
            return GeneratedImage(out.toByteArray(), mime)
        }

        internal fun randomHex(bytes: Int): String {
            val buf = ByteArray(bytes)
            RNG.nextBytes(buf)
            return buf.joinToString("") { "%02x".format(it) }
        }

        internal fun detectMime(bytes: ByteArray): String? = when {
            bytes.size >= 4 &&
                bytes[0] == 0x89.toByte() &&
                bytes[1] == 0x50.toByte() &&
                bytes[2] == 0x4E.toByte() &&
                bytes[3] == 0x47.toByte() -> "image/png"
            bytes.size >= 3 &&
                bytes[0] == 0xFF.toByte() &&
                bytes[1] == 0xD8.toByte() &&
                bytes[2] == 0xFF.toByte() -> "image/jpeg"
            bytes.size >= 12 &&
                bytes[0] == 'R'.code.toByte() &&
                bytes[1] == 'I'.code.toByte() &&
                bytes[2] == 'F'.code.toByte() &&
                bytes[3] == 'F'.code.toByte() &&
                bytes[8] == 'W'.code.toByte() &&
                bytes[9] == 'E'.code.toByte() &&
                bytes[10] == 'B'.code.toByte() &&
                bytes[11] == 'P'.code.toByte() -> "image/webp"
            else -> null
        }

        private val DefaultTransport = AiHttpTransport { url, headers, body ->
            val client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build()
            val builder = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(120))
                .POST(HttpRequest.BodyPublishers.ofString(body))
            headers.forEach { (k, v) -> builder.header(k, v) }
            val response = try {
                client.send(builder.build(), HttpResponse.BodyHandlers.ofString())
            } catch (e: Exception) {
                throw IllegalStateException("Could not reach image AI provider: ${e.message}", e)
            }
            response.statusCode() to response.body()
        }
    }
}

private val LenientImageJson = Json { ignoreUnknownKeys = true }

internal fun Route.mediaRoutes(settings: ServerSettingsStore, imageAiClient: ImageAiClient) {
    route("/media") {
        get("/{id}") {
            val media = call.appContext.media ?: return@get call.respond(HttpStatusCode.NotFound)
            val id = call.parameters["id"].orEmpty()
            val stored = media.get(id) ?: return@get call.respond(HttpStatusCode.NotFound)
            call.response.header(
                HttpHeaders.CacheControl,
                CacheControl.MaxAge(maxAgeSeconds = 31_536_000).toString(),
            )
            call.respondBytes(stored.bytes, ContentType.parse(stored.contentType))
        }
        post("/generate") {
            val media = call.appContext.media ?: return@post call.respond(HttpStatusCode.NotFound)
            call.generateMediaImage(media, settings, imageAiClient)
        }
    }
}

private suspend fun ApplicationCall.generateMediaImage(
    media: MediaStore,
    settings: ServerSettingsStore,
    imageAiClient: ImageAiClient,
) {
    val config = ImageAiConfig.from(settings)
        ?: return respondText(
            buildJsonObject {
                put("error", "AI image generation is not configured. Configure an image model in Agents.")
            }.toString(),
            ContentType.Application.Json,
            HttpStatusCode.BadRequest,
        )
    val req = try {
        LenientImageJson.decodeFromString(GenerateImageRequest.serializer(), receiveText())
    } catch (e: Exception) {
        return respondText(
            buildJsonObject { put("error", "Invalid request: ${e.message}") }.toString(),
            ContentType.Application.Json,
            HttpStatusCode.BadRequest,
        )
    }
    if (req.prompt.isBlank()) {
        return respondText(
            buildJsonObject { put("error", "Prompt cannot be empty.") }.toString(),
            ContentType.Application.Json,
            HttpStatusCode.BadRequest,
        )
    }
    val saved = try {
        withContext(Dispatchers.IO) {
            imageAiClient.generateAndStore(config, media, req.prompt, previewBase = appBase.ifEmpty { "/admin" })
        }
    } catch (e: Exception) {
        return respondText(
            buildJsonObject { put("error", e.message ?: "Image generation failed.") }.toString(),
            ContentType.Application.Json,
            HttpStatusCode.BadGateway,
        )
    }
    respondText(
        buildJsonObject {
            put("id", saved.id)
            put("url", saved.url)
            put("previewUrl", saved.previewUrl)
            put("contentType", saved.contentType)
        }.toString(),
        ContentType.Application.Json,
    )
}
