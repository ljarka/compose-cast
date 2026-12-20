package io.composecast.server.admin

import io.composecast.protocol.BrandConfig
import io.composecast.protocol.ComponentDefinition
import io.composecast.protocol.ComponentDesign
import io.composecast.protocol.ComponentJson
import io.composecast.protocol.ComponentParam
import io.composecast.server.sdk.CustomComponents
import io.composecast.server.store.ComponentStore
import io.composecast.server.store.ScreenStore
import io.composecast.server.store.SettingsStore
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.freemarker.respondTemplate
import io.ktor.server.request.receiveParameters
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.util.AttributeKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.net.URLEncoder

/**
 * `/admin/components/{id}/phone.png` (the editor's phone image) and `thumb.png` (the Components list:
 * the component alone, cut and scaled, cached by the browser with an ETag).
 */
internal fun Route.componentPreviewRoutes(phoneRenderer: PhoneRenderer) {
    get("/phone.png") {
        val ctx = call.appContext
        val components = ctx.components
            ?: return@get call.respondBytes(ByteArray(0), ContentType.Text.Plain, HttpStatusCode.NotFound)
        val stored = components.get(call.screenId)
            ?: return@get call.respondBytes(ByteArray(0), ContentType.Text.Plain, HttpStatusCode.NotFound)
        val json = stored.draftJson ?: stored.liveJson.orEmpty()
        val dark = call.request.queryParameters["theme"] == "dark"
        val png = try {
            phoneRenderer.png(ctx.publishing.componentDocument(json), dark)
        } catch (e: Exception) {
            return@get call.respondBytes(
                placeholderSvg("No preview of this component", e.message.orEmpty(), dark).toByteArray(),
                ContentType.Image.SVG,
            )
        }
        call.respondBytes(png, ContentType.Image.PNG)
    }
    // The Components list: the component alone, cut from the phone image and scaled down.
    get("/thumb.png") {
        val ctx = call.appContext
        val components = ctx.components
            ?: return@get call.respondBytes(ByteArray(0), ContentType.Text.Plain, HttpStatusCode.NotFound)
        val stored = components.get(call.screenId)
            ?: return@get call.respondBytes(ByteArray(0), ContentType.Text.Plain, HttpStatusCode.NotFound)
        val json = stored.draftJson ?: stored.liveJson.orEmpty()
        val dark = call.request.queryParameters["theme"] == "dark"
        val png = try {
            val document = withContext(Dispatchers.IO) { ctx.publishing.componentDocument(json) }
            if (call.notModified(previewEtag(document, dark, "component-thumb"))) return@get
            withContext(Dispatchers.IO) { componentThumbnail(phoneRenderer.png(document, dark)) }
        } catch (e: Exception) {
            return@get call.respondBytes(
                placeholderSvg("No preview of this component", e.message.orEmpty(), dark).toByteArray(),
                ContentType.Image.SVG,
            )
        }
        call.respondPreviewPng(png)
    }
}
