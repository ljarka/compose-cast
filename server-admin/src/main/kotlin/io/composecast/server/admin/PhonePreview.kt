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

/** Set by [adminRoutes] when a renderer is configured: pages show the phone frame. */
internal val PhoneRendererKey = AttributeKey<PhoneRenderer>("composecast.phoneRenderer")

/** True when the editor should show the phone frame (a renderer is configured). */
internal val ApplicationCall.hasPhonePreview: Boolean get() = application.attributes.contains(PhoneRendererKey)

/**
 * `GET /admin/screens/{id}/phone.png`: the screen as the editor shows it (draft, else live) on a
 * phone. `GET /admin/screens/{id}/thumb.png`: the same, [THUMB_WIDTH] px wide, for the Screens
 * list. Errors come back as an SVG in the same frame (still an image), never as a broken image.
 */
internal fun Route.phonePreview(renderer: PhoneRenderer) {
    get("/screens/{id}/phone.png") {
        val ctx = call.appContext
        val png = call.screenPng(ctx.screens, ctx.publishing, renderer) ?: return@get
        call.respondBytes(png, ContentType.Image.PNG)
    }
    get("/screens/{id}/phone-layout.json") {
        val ctx = call.appContext
        call.respondScreenLayout(ctx.screens, ctx.publishing, renderer)
    }
    get("/screens/{id}/phone-chrome.json") {
        val ctx = call.appContext
        call.respondPhoneChrome(ctx.screens, ctx.publishing)
    }
    get("/screens/{id}/preview.rc") {
        val ctx = call.appContext
        call.respondScreenRc(ctx.screens, ctx.publishing)
    }
    get("/screens/{id}/thumb.png") {
        val ctx = call.appContext
        val png = call.screenPng(ctx.screens, ctx.publishing, renderer, etagVariant = "thumb$THUMB_WIDTH") ?: return@get
        val thumb = try {
            withContext(Dispatchers.Default) { thumbnail(png, THUMB_WIDTH) }
        } catch (e: Exception) {
            return@get call.placeholder("No phone preview", e.message.orEmpty())
        }
        call.respondPreviewPng(thumb)
    }
    get("/templates/{template}/screens/{screen}/phone.png") {
        val png = call.templateScreenPng(renderer) ?: return@get
        call.respondBytes(png, ContentType.Image.PNG)
    }
    get("/templates/{template}/screens/{screen}/thumb.png") {
        val png = call.templateScreenPng(renderer, etagVariant = "thumb$TEMPLATE_THUMB_WIDTH") ?: return@get
        val thumb = try {
            withContext(Dispatchers.Default) { thumbnail(png, TEMPLATE_THUMB_WIDTH) }
        } catch (e: Exception) {
            return@get call.placeholder("No phone preview", e.message.orEmpty())
        }
        call.respondPreviewPng(thumb)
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

/** Renders a bundled template screen offline with its fixtures and brand into a phone PNG. */
private suspend fun ApplicationCall.templateScreenPng(
    renderer: PhoneRenderer,
    etagVariant: String? = null,
): ByteArray? {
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
        val document = withContext(Dispatchers.IO) { templateDocument(template, screen) }
        if (etagVariant != null && notModified(previewEtag(document, dark, etagVariant))) return null
        withContext(Dispatchers.IO) { renderer.png(document, dark) }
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
        includable { id -> template.screens.firstOrNull { it.id == id } }
        screen(screen)
    }
    return requireNotNull(registry.render(screen.id, RenderContext())).document
}

/** The screen's phone PNG, or null after answering 404 / a placeholder SVG. */
private suspend fun ApplicationCall.screenPng(
    screens: ScreenStore,
    publishing: ScreenPublishing,
    renderer: PhoneRenderer,
    etagVariant: String? = null,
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
        val document = withContext(Dispatchers.IO) { publishing.document(json) }
        if (etagVariant != null && notModified(previewEtag(document, dark, etagVariant))) return null
        withContext(Dispatchers.IO) { renderer.png(document, dark) }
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

private suspend fun ApplicationCall.respond404() =
    respondBytes(ByteArray(0), ContentType.Text.Plain, HttpStatusCode.NotFound)

private suspend fun ApplicationCall.placeholder(title: String, detail: String, dark: Boolean = false) {
    response.header("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'")
    respondBytes(placeholderSvg(title, detail, dark).toByteArray(), ContentType.Image.SVG)
}

private val log = LoggerFactory.getLogger("io.composecast.server.admin.PhonePreview")
