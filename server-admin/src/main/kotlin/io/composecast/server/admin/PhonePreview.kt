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
            throw IllegalStateException("the preview renderer is not reachable (${e.javaClass.simpleName})", e)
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

/** Set by [adminRoutes] when a renderer is configured: pages show the phone frame. */
internal val PhoneRendererKey = AttributeKey<PhoneRenderer>("composecast.phoneRenderer")

/** True when the editor should show the phone frame (a renderer is configured). */
internal val ApplicationCall.hasPhonePreview: Boolean get() = application.attributes.contains(PhoneRendererKey)

/**
 * `GET /admin/screens/{id}/phone.png`: the screen as the editor shows it (draft, else live) on a
 * phone. `GET /admin/screens/{id}/thumb.png`: the same, [THUMB_WIDTH] px wide, for the Screens
 * list. Errors come back as an SVG in the same frame (still an image), never as a broken image.
 */
internal fun Route.phonePreview(screens: ScreenStore, publishing: ScreenPublishing, renderer: PhoneRenderer) {
    get("/screens/{id}/phone.png") {
        val png = call.screenPng(screens, publishing, renderer) ?: return@get
        call.respondBytes(png, ContentType.Image.PNG)
    }
    get("/screens/{id}/phone-layout.json") {
        call.respondScreenLayout(screens, publishing, renderer)
    }
    get("/screens/{id}/preview.rc") {
        call.respondScreenRc(screens, publishing)
    }
    get("/rc-player/{path...}") {
        call.respondRcPlayerAsset()
    }
    get("/screens/{id}/thumb.png") {
        val png = call.screenPng(screens, publishing, renderer) ?: return@get
        val thumb = try {
            withContext(Dispatchers.Default) { thumbnail(png, THUMB_WIDTH) }
        } catch (e: Exception) {
            return@get call.placeholder("No phone preview", e.message.orEmpty())
        }
        call.respondBytes(thumb, ContentType.Image.PNG)
    }
    get("/templates/{template}/screens/{screen}/phone.png") {
        val png = call.templateScreenPng(renderer) ?: return@get
        call.respondBytes(png, ContentType.Image.PNG)
    }
    get("/templates/{template}/screens/{screen}/thumb.png") {
        val png = call.templateScreenPng(renderer) ?: return@get
        val thumb = try {
            withContext(Dispatchers.Default) { thumbnail(png, TEMPLATE_THUMB_WIDTH) }
        } catch (e: Exception) {
            return@get call.placeholder("No phone preview", e.message.orEmpty())
        }
        call.respondBytes(thumb, ContentType.Image.PNG)
    }
}

/** Width of the Templates page phone thumbnails in pixels (shown at 110 CSS px: sharp on 2x displays). */
internal const val TEMPLATE_THUMB_WIDTH = 220

/**
 * Returns the compiled Remote Compose binary of the screen's saved draft (else live) for the
 * interactive Wasm player.
 */
private suspend fun ApplicationCall.respondScreenRc(screens: ScreenStore, publishing: ScreenPublishing) {
    val stored = screens.get(screenId) ?: return respond404()
    val saved = stored.draftJson ?: stored.liveJson ?: return respond404()
    val bytes = try {
        withContext(Dispatchers.IO) { publishing.document(saved) }
    } catch (e: Exception) {
        return respondText(e.message ?: "Cannot build this screen", status = HttpStatusCode.UnprocessableEntity)
    }
    respondBytes(bytes, ContentType.Application.OctetStream)
}

private const val RC_PLAYER_VERSION = "4.7.0"
private const val RC_PLAYER_UPSTREAM = "https://unpkg.com/@yschimke/remote-compose-player-cmp@$RC_PLAYER_VERSION/dist/"
private val RC_PLAYER_PATH = Regex("[a-zA-Z0-9._/-]+")
private val rcPlayerCacheDir = java.nio.file.Path.of(
    System.getProperty("java.io.tmpdir"),
    "composecast-rc-player-$RC_PLAYER_VERSION",
)
private val rcPlayerHttp = HttpClient.newBuilder()
    .connectTimeout(Duration.ofSeconds(15))
    .followRedirects(HttpClient.Redirect.NORMAL)
    .build()

/**
 * Same-origin caching proxy for `@yschimke/remote-compose-player-cmp`'s `dist/` assets so the
 * interactive Wasm preview iframe runs on the same origin as `/admin` without third-party framing
 * issues or bundling 23 MB of Wasm in the server image.
 */
private suspend fun ApplicationCall.respondRcPlayerAsset() {
    val parts = parameters.getAll("path").orEmpty()
    val rel = parts.joinToString("/")
    if (rel.isEmpty() || !RC_PLAYER_PATH.matches(rel) || ".." in parts || rel.startsWith("/")) {
        return respond404()
    }
    val bytes = withContext(Dispatchers.IO) {
        val cached = rcPlayerCacheDir.resolve(rel).normalize()
        if (!cached.startsWith(rcPlayerCacheDir)) return@withContext null
        if (java.nio.file.Files.isRegularFile(cached)) {
            return@withContext java.nio.file.Files.readAllBytes(cached)
        }
        val req = HttpRequest.newBuilder(URI.create(RC_PLAYER_UPSTREAM + rel))
            .timeout(Duration.ofSeconds(60))
            .GET()
            .build()
        val res = rcPlayerHttp.send(req, HttpResponse.BodyHandlers.ofByteArray())
        if (res.statusCode() != 200) return@withContext null
        val data = res.body()
        java.nio.file.Files.createDirectories(cached.parent)
        val tmp = cached.resolveSibling("${cached.fileName}.${System.nanoTime()}.tmp")
        java.nio.file.Files.write(tmp, data)
        java.nio.file.Files.move(
            tmp,
            cached,
            java.nio.file.StandardCopyOption.REPLACE_EXISTING,
            java.nio.file.StandardCopyOption.ATOMIC_MOVE,
        )
        data
    } ?: return respond404()
    val payload = if (rel == "index.html") injectDragToScroll(bytes) else bytes
    respondBytes(payload, rcPlayerContentType(rel))
}

/**
 * Injects a tiny drag-to-wheel bridge into `/admin/rc-player/index.html` so dragging with a mouse
 * scrolls the Compose Multiplatform Wasm canvas just like the static phone preview, without
 * interfering with normal clicks/taps.
 */
internal fun injectDragToScroll(htmlBytes: ByteArray): ByteArray {
    val html = htmlBytes.decodeToString()
    val marker = "</body>"
    val idx = html.lastIndexOf(marker, ignoreCase = true)
    val patched = if (idx >= 0) {
        html.substring(0, idx) + RC_PLAYER_DRAG_SCROLL_SCRIPT + html.substring(idx)
    } else {
        html + RC_PLAYER_DRAG_SCROLL_SCRIPT
    }
    return patched.toByteArray()
}

private val RC_PLAYER_DRAG_SCROLL_SCRIPT = """
<style>
  #rcPlayer { cursor: grab; }
  #rcPlayer.cc-dragging { cursor: grabbing; }
</style>
<script>
(function () {
  var down = false, dragging = false, startX = 0, startY = 0, lastX = 0, lastY = 0, suppressClick = false;
  var activeCanvas = null;
  function findCanvas(e) {
    if (e && typeof e.composedPath === "function") {
      var path = e.composedPath();
      for (var i = 0; i < path.length; i++) {
        if (path[i] && path[i].tagName === "CANVAS") return path[i];
      }
    }
    var root = document.getElementById("rcPlayer");
    if (root) {
      var direct = root.querySelector("canvas") || (root.shadowRoot && root.shadowRoot.querySelector("canvas"));
      if (direct) return direct;
      var nodes = root.querySelectorAll("*");
      for (var j = 0; j < nodes.length; j++) {
        if (nodes[j].shadowRoot) {
          var nested = nodes[j].shadowRoot.querySelector("canvas");
          if (nested) return nested;
        }
      }
    }
    return document.querySelector("canvas");
  }
  window.addEventListener("pointerdown", function (e) {
    if (e.pointerType !== "mouse" || e.button !== 0) return;
    var c = findCanvas(e);
    if (!c) return;
    activeCanvas = c;
    down = true;
    dragging = false;
    startX = lastX = e.clientX;
    startY = lastY = e.clientY;
  }, true);
  window.addEventListener("pointermove", function (e) {
    if (!down || !activeCanvas) return;
    var dx = e.clientX - lastX;
    var dy = e.clientY - lastY;
    if (!dragging && Math.hypot(e.clientX - startX, e.clientY - startY) > 6) {
      dragging = true;
      var host = document.getElementById("rcPlayer");
      if (host) host.classList.add("cc-dragging");
    }
    if (!dragging) return;
    lastX = e.clientX;
    lastY = e.clientY;
    activeCanvas.dispatchEvent(new WheelEvent("wheel", {
      deltaX: -dx,
      deltaY: -dy,
      deltaMode: 0,
      clientX: e.clientX,
      clientY: e.clientY,
      bubbles: true,
      cancelable: true,
      composed: true
    }));
  }, true);
  function endDrag() {
    if (!down) return;
    if (dragging) suppressClick = true;
    down = false;
    dragging = false;
    activeCanvas = null;
    var host = document.getElementById("rcPlayer");
    if (host) host.classList.remove("cc-dragging");
  }
  window.addEventListener("pointerup", endDrag, true);
  window.addEventListener("pointercancel", endDrag, true);
  window.addEventListener("blur", endDrag, true);
  window.addEventListener("click", function (e) {
    if (!suppressClick) return;
    suppressClick = false;
    e.stopImmediatePropagation();
    e.preventDefault();
  }, true);
})();
</script>
""".trimIndent()

private fun rcPlayerContentType(path: String): ContentType = when (path.substringAfterLast('.', "").lowercase()) {
    "html" -> ContentType.Text.Html
    "js", "mjs" -> ContentType("text", "javascript")
    "wasm" -> ContentType("application", "wasm")
    "json" -> ContentType.Application.Json
    "css" -> ContentType.Text.CSS
    "ttf" -> ContentType("font", "ttf")
    "otf" -> ContentType("font", "otf")
    "woff2" -> ContentType("font", "woff2")
    else -> ContentType.Application.OctetStream
}

/** Renders a bundled template screen offline with its fixtures and brand into a phone PNG. */
private suspend fun ApplicationCall.templateScreenPng(renderer: PhoneRenderer): ByteArray? {
    val template = AppTemplates[parameters["template"].orEmpty()] ?: run {
        respond404()
        return null
    }
    val screen = template.screens.firstOrNull { it.id == parameters["screen"].orEmpty() } ?: run {
        respond404()
        return null
    }
    val dark = request.queryParameters["theme"] == "dark"
    return try {
        withContext(Dispatchers.IO) { renderer.png(templateDocument(template, screen), dark) }
    } catch (e: Exception) {
        log.warn("Template preview of '${template.id}/${screen.id}' failed: ${e.message}")
        placeholder("No phone preview", e.message.orEmpty(), dark)
        null
    }
}

/** Compiles [screen] of [template] with its bundled fixtures and brand colors (no network calls). */
internal fun templateDocument(template: AppTemplate, screen: ScreenDefinition): ByteArray {
    val data = DataLoader { request ->
        template.fixture(request.url) ?: throw PublishException("no fixture for ${request.url}")
    }
    val placeholderPng = templateImagePlaceholder(template.brand?.surfaceColor, template.brand?.primaryColor)
    val images = ImageLoader { _ -> placeholderPng }
    val registry = composeCast(images, data, env = { null }) {
        template.brand?.let { brand(it) }
        screen(screen)
    }
    return requireNotNull(registry.render(screen.id, RenderContext())).document
}

private fun templateImagePlaceholder(surfaceHex: String?, accentHex: String?): ByteArray {
    val w = 640
    val h = 400
    val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
    val g = img.createGraphics()
    try {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        val base = parseColorOr(surfaceHex, Color(0xEE, 0xF1, 0xF6))
        val accent = parseColorOr(accentHex, Color(0x64, 0x74, 0x8B))
        val topLeft = blend(base, accent, 0.14f)
        val bottomRight = blend(base, accent, 0.30f)
        g.paint = java.awt.GradientPaint(0f, 0f, topLeft, w.toFloat(), h.toFloat(), bottomRight)
        g.fillRect(0, 0, w, h)
        // Subtle soft ambient blobs in the background.
        g.color = Color(accent.red, accent.green, accent.blue, 26)
        g.fillOval(w - 260, -90, 340, 340)
        g.color = Color(accent.red, accent.green, accent.blue, 18)
        g.fillOval(-110, h - 220, 300, 300)
        // Crisp minimalist landscape/image glyph in the center.
        val cx = w / 2
        val cy = h / 2
        g.color = Color(accent.red, accent.green, accent.blue, 96)
        g.stroke = java.awt.BasicStroke(5f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND)
        g.drawRoundRect(cx - 56, cy - 42, 112, 84, 18, 18)
        g.fillOval(cx - 34, cy - 22, 16, 16)
        g.drawPolyline(
            intArrayOf(cx - 42, cx - 10, cx + 10, cx + 26, cx + 44),
            intArrayOf(cy + 26, cy - 2, cy + 14, cy + 2, cy + 26),
            5,
        )
    } finally {
        g.dispose()
    }
    return ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
}

private fun blend(a: Color, b: Color, ratio: Float): Color {
    val inv = 1f - ratio
    return Color(
        (a.red * inv + b.red * ratio).toInt().coerceIn(0, 255),
        (a.green * inv + b.green * ratio).toInt().coerceIn(0, 255),
        (a.blue * inv + b.blue * ratio).toInt().coerceIn(0, 255),
    )
}

private fun parseColorOr(hex: String?, fallback: Color): Color {
    val clean = hex?.trim()?.removePrefix("#") ?: return fallback
    val rgb = when (clean.length) {
        6 -> clean
        8 -> clean.substring(2)
        else -> return fallback
    }
    return rgb.toIntOrNull(16)?.let { Color(it) } ?: fallback
}

/** The screen's phone PNG, or null after answering 404 / a placeholder SVG. */
private suspend fun ApplicationCall.screenPng(
    screens: ScreenStore,
    publishing: ScreenPublishing,
    renderer: PhoneRenderer,
): ByteArray? {
    val stored = screens.get(screenId) ?: run {
        respond404()
        return null
    }
    val saved = stored.draftJson ?: stored.liveJson.orEmpty()
    // `?node=` (the editor's selection) frames that component in this image only; nothing is saved.
    val json = request.queryParameters["node"]?.let { PreviewHighlight.apply(saved, it) } ?: saved
    val dark = request.queryParameters["theme"] == "dark"
    return try {
        withContext(Dispatchers.IO) { renderer.png(publishing.document(json), dark) }
    } catch (e: PublishException) {
        placeholder("Cannot build this screen", e.message.orEmpty(), dark)
        null
    } catch (e: Exception) {
        log.warn("Phone preview of '${stored.id}' failed: ${e.message}")
        placeholder("No phone preview", e.message.orEmpty(), dark)
        null
    }
}

/**
 * `GET /admin/screens/{id}/phone-layout.json` (T-069): measured bounding boxes for every tagged
 * component on the phone preview, in bitmap pixel coordinates, pre-order (parents before children).
 * Returns an empty node list when the renderer does not report layout or fails to render.
 */
private suspend fun ApplicationCall.respondScreenLayout(
    screens: ScreenStore,
    publishing: ScreenPublishing,
    renderer: PhoneRenderer,
) {
    val stored = screens.get(screenId) ?: return respond404()
    val saved = stored.draftJson ?: stored.liveJson.orEmpty()
    val dark = request.queryParameters["theme"] == "dark"
    val layout = try {
        val tagged = PreviewLayoutTags.apply(saved)
        withContext(Dispatchers.IO) { renderer.renderWithLayout(publishing.document(tagged), dark).layout }
    } catch (e: Exception) {
        log.debug("Phone layout of '${stored.id}' unavailable: ${e.message}")
        null
    }
    val root = runCatching { Json.parseToJsonElement(saved) as? JsonObject }.getOrNull()
    val payload = buildJsonObject {
        put("width", layout?.width ?: 0)
        put("height", layout?.height ?: 0)
        put(
            "nodes",
            buildJsonArray {
                for (node in layout?.nodes.orEmpty()) {
                    val path = PreviewLayoutTags.pathFromDescription(node.description) ?: continue
                    val obj = root?.let { ScreenTree.get(it, path) as? JsonObject }
                    add(
                        buildJsonObject {
                            put("path", path)
                            put("type", obj?.let(ScreenTree::displayType) ?: "component")
                            put("l", node.left)
                            put("t", node.top)
                            put("r", node.right)
                            put("b", node.bottom)
                        },
                    )
                }
            },
        )
    }
    respondText(payload.toString(), ContentType.Application.Json)
}

/** Width of the Screens list thumbnails in pixels (shown at 90 CSS px: sharp on 2x displays). */
internal const val THUMB_WIDTH = 180

/**
 * [png] scaled to [width] px (aspect kept), halving first so the small image stays smooth
 * (one bilinear step from 1078 px would skip pixels).
 */
internal fun thumbnail(png: ByteArray, width: Int): ByteArray {
    var image: BufferedImage = requireNotNull(ImageIO.read(ByteArrayInputStream(png))) { "not an image" }
    val height = (image.height.toLong() * width / image.width).toInt().coerceAtLeast(1)
    while (image.width / 2 >= width) image = scaled(image, image.width / 2, image.height / 2)
    image = scaled(image, width, height)
    return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
}

/**
 * A component's phone PNG cut to the component (the screen background below it removed, judged by
 * the bottom left pixel, plus a small margin), then scaled to [width] px: for the Components list.
 */
internal fun componentThumbnail(png: ByteArray, width: Int = COMPONENT_THUMB_WIDTH): ByteArray {
    val image = requireNotNull(ImageIO.read(ByteArrayInputStream(png))) { "not an image" }
    val background = image.getRGB(0, image.height - 1)
    var last = image.height - 1
    while (last > 0 && (0 until image.width).all { x -> image.getRGB(x, last) == background }) last--
    val height = (last + 1 + image.height / 100).coerceIn(1, image.height)
    val cut = image.getSubimage(0, 0, image.width, height)
    return thumbnail(ByteArrayOutputStream().also { ImageIO.write(cut, "png", it) }.toByteArray(), width)
}

/** Width of the Components list thumbnails in pixels (shown at 180 CSS px). */
internal const val COMPONENT_THUMB_WIDTH = 360

private fun scaled(source: BufferedImage, width: Int, height: Int): BufferedImage {
    val target = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
    val g = target.createGraphics()
    try {
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        g.drawImage(source, 0, 0, width, height, null)
    } finally {
        g.dispose()
    }
    return target
}

private suspend fun ApplicationCall.respond404() =
    respondBytes(ByteArray(0), ContentType.Text.Plain, HttpStatusCode.NotFound)

/** A phone-sized SVG with [title] and [detail]; text is XML-escaped and scripts are blocked (CSP). */
private suspend fun ApplicationCall.placeholder(title: String, detail: String, dark: Boolean = false) {
    response.header("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'")
    respondBytes(placeholderSvg(title, detail, dark).toByteArray(), ContentType.Image.SVG)
}

internal fun placeholderSvg(title: String, detail: String, dark: Boolean = false): String {
    val bg = if (dark) "#141218" else "#f4f4f6"
    val fg = if (dark) "#e6e0e9" else "#1d1d1f"
    val muted = if (dark) "#9a9aa2" else "#6b6b76"
    val font = """text-anchor="middle" font-family="system-ui, sans-serif""""
    val lines = detail.chunkedWords(34).take(8).mapIndexed { i, line ->
        """<text x="205" y="${470 + i * 26}" $font font-size="18" fill="$muted">${line.xml()}</text>"""
    }
    return """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 411 914" width="411" height="914">""" +
        """<rect width="411" height="914" fill="$bg"/>""" +
        """<text x="205" y="430" $font font-size="22" font-weight="600" fill="$fg">${title.xml()}</text>""" +
        lines.joinToString("") + "</svg>"
}

private fun String.xml() = replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

/** Greedy word wrap to lines of at most [width] characters (long words are cut). */
private fun String.chunkedWords(width: Int): List<String> {
    val lines = mutableListOf<String>()
    var line = ""
    for (word in split(Regex("\\s+")).filter { it.isNotEmpty() }.flatMap { it.chunked(width) }) {
        line = when {
            line.isEmpty() -> word
            line.length + 1 + word.length <= width -> "$line $word"
            else -> {
                lines += line
                word
            }
        }
    }
    if (line.isNotEmpty()) lines += line
    return lines
}

private val log = LoggerFactory.getLogger("io.composecast.server.admin.PhonePreview")
