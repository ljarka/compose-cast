package io.composecast.server.admin

import io.composecast.protocol.ScreenDefinition
import io.composecast.server.sdk.DataLoader
import io.composecast.server.sdk.ImageLoader
import io.composecast.server.sdk.RenderContext
import io.composecast.server.sdk.composeCast
import io.composecast.server.store.ScreenStore
import io.composecast.templates.AppTemplate
import io.composecast.templates.AppTemplates
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.header
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.util.AttributeKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.slf4j.LoggerFactory
import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.time.Duration
import java.util.Base64
import javax.imageio.ImageIO

/** One laid-out semantic node reported by `preview-renderer` in bitmap pixels (T-069). */
data class RenderedLayoutNode(val description: String, val left: Int, val top: Int, val right: Int, val bottom: Int)

/** Bitmap dimensions and laid-out semantic nodes for a rendered phone frame (T-069). */
data class PhoneLayout(val width: Int, val height: Int, val nodes: List<RenderedLayoutNode>)

/** Result of rendering an RC document: the PNG bytes and optional measured layout bounds. */
data class PhoneRenderResult(val png: ByteArray, val layout: PhoneLayout? = null)

/**
 * T-048: turns a Remote Compose document into a PNG of the phone screen. The real implementation is
 * [HttpPhoneRenderer] (the optional `preview-renderer` service: sdk-android's player under
 * Robolectric). Throws when it cannot render; the message is shown in the phone frame.
 */
fun interface PhoneRenderer {
    fun png(document: ByteArray): ByteArray

    /** Renders [document] in dark or light theme; default ignores [dark] for simple test fakes. */
    fun png(document: ByteArray, dark: Boolean): ByteArray = png(document)

    /** Renders [document] and returns measured layout bounds when the renderer supports it (T-069). */
    fun renderWithLayout(document: ByteArray, dark: Boolean = false): PhoneRenderResult =
        PhoneRenderResult(png(document, dark), layout = null)
}

/** Calls the `preview-renderer` service at [baseUrl] (`POST /render[?theme=dark][&format=json]`). */
class HttpPhoneRenderer(
    baseUrl: String,
    private val client: HttpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build(),
) : PhoneRenderer {
    private val base = baseUrl.trimEnd('/')
    private val renderLight = URI.create("$base/render")
    private val renderDark = URI.create("$base/render?theme=dark")
    private val renderJsonLight = URI.create("$base/render?format=json")
    private val renderJsonDark = URI.create("$base/render?theme=dark&format=json")

    override fun png(document: ByteArray): ByteArray = png(document, dark = false)

    override fun png(document: ByteArray, dark: Boolean): ByteArray =
        post(if (dark) renderDark else renderLight, document).body()

    override fun renderWithLayout(document: ByteArray, dark: Boolean): PhoneRenderResult {
        val response = post(if (dark) renderJsonDark else renderJsonLight, document)
        val contentType = response.headers().firstValue("Content-Type").orElse("")
        // Older preview-renderer instances ignore format=json and return raw image/png: degrade gracefully.
        if (!contentType.contains("json", ignoreCase = true)) {
            return PhoneRenderResult(response.body(), layout = null)
        }
        val root = Json.parseToJsonElement(response.body().decodeToString()).jsonObject
        val png = Base64.getDecoder().decode(root.getValue("png").jsonPrimitive.content)
        val width = root.getValue("width").jsonPrimitive.int
        val height = root.getValue("height").jsonPrimitive.int
        val nodes = root["nodes"]?.jsonArray.orEmpty().map { element ->
            val obj = element.jsonObject
            RenderedLayoutNode(
                description = obj.getValue("d").jsonPrimitive.content,
                left = obj.getValue("l").jsonPrimitive.int,
                top = obj.getValue("t").jsonPrimitive.int,
                right = obj.getValue("r").jsonPrimitive.int,
                bottom = obj.getValue("b").jsonPrimitive.int,
            )
        }
        return PhoneRenderResult(png = png, layout = PhoneLayout(width, height, nodes))
    }

    private fun post(uri: URI, document: ByteArray): HttpResponse<ByteArray> {
        val request = HttpRequest.newBuilder(uri)
            .timeout(Duration.ofSeconds(20))
            .header("Content-Type", "application/octet-stream")
            .POST(HttpRequest.BodyPublishers.ofByteArray(document))
            .build()
        val response = try {
            client.send(request, HttpResponse.BodyHandlers.ofByteArray())
        } catch (e: java.io.IOException) {
            throw IllegalStateException(
                "the preview renderer at $base is not reachable (${e.javaClass.simpleName}). Start the " +
                    "preview-renderer container (docker compose up -d) or turn the preview off with " +
                    "COMPOSECAST_PREVIEW_RENDERER=0",
                e,
            )
        }
        check(response.statusCode() == 200) {
            "the preview renderer answered ${response.statusCode()}: ${response.body().decodeToString().take(200)}"
        }
        return response
    }
}

/**
 * Remembers the last [size] rendered frames (PNG + optional layout) by document hash + theme:
 * reloading the editor without a change (or fetching `phone-layout.json` right after `phone.png`)
 * does not ask the renderer again.
 */
class CachingPhoneRenderer(private val renderer: PhoneRenderer, private val size: Int = 64) : PhoneRenderer {
    private val cache = object : LinkedHashMap<String, PhoneRenderResult>(size, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PhoneRenderResult>) =
            this.size > this@CachingPhoneRenderer.size
    }

    override fun png(document: ByteArray): ByteArray = png(document, dark = false)

    override fun png(document: ByteArray, dark: Boolean): ByteArray {
        val key = cacheKey(document, dark)
        synchronized(cache) { cache[key] }?.let { return it.png }
        return renderer.png(document, dark).also { png ->
            synchronized(cache) { cache[key] = PhoneRenderResult(png, layout = null) }
        }
    }

    override fun renderWithLayout(document: ByteArray, dark: Boolean): PhoneRenderResult {
        val key = cacheKey(document, dark)
        synchronized(cache) { cache[key] }?.takeIf { it.layout != null }?.let { return it }
        return renderer.renderWithLayout(document, dark).also { result ->
            synchronized(cache) { cache[key] = result }
        }
    }

    private fun cacheKey(document: ByteArray, dark: Boolean): String {
        val prefix = if (dark) "dark:" else "light:"
        return prefix + MessageDigest.getInstance("SHA-256").digest(document).joinToString("") { "%02x".format(it) }
    }
}
