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
 * The component designer (T-057): the drawing page, its AI chat (T-062) and the debounced save of the
 * whole definition (a valid one becomes the draft). Mounted under `/admin/components/{id}`.
 */
internal fun Route.componentDesignRoutes(phoneRenderer: PhoneRenderer?, aiClient: ComponentAiClient) {
    get("/design") {
        val ctx = call.appContext
        val components = ctx.components ?: return@get call.componentNotFound()
        val stored = components.get(call.screenId) ?: return@get call.componentNotFound()
        val notice = COMPONENT_NOTICES.entries.firstOrNull { it.key in call.request.queryParameters }?.value.orEmpty()
        val json = stored.draftJson ?: stored.liveJson.orEmpty()
        val brand = ctx.settings[SettingsStore.BRAND]?.let { Json.decodeFromString(BrandConfig.serializer(), it) }
        call.respondTemplate(
            "admin/designer.ftl",
            call.page(stored.id) + mapOf(
                "id" to stored.id,
                "json" to json.scriptSafe(),
                "brand" to brandColors(brand).scriptSafe(),
                "sizePresets" to SIZE_PRESETS.map { it.model },
                "status" to screenStatus(stored),
                "notice" to notice,
                "hasDraft" to (stored.draftJson != null && stored.liveJson != null),
                *timeFields("draftUpdatedAt", stored.updatedAt).toTypedArray(),
                "history" to historyRows(components, stored.id),
                "phoneImage" to (phoneRenderer != null),
                "hasAi" to call.hasAi,
            ),
        )
    }
    post("/ai/chat") {
        val ctx = call.appContext
        val components = ctx.components ?: return@post call.componentNotFound()
        call.componentAiChat(components, ctx.settings, aiClient)
    }
    // The designer saves the whole definition as JSON on every change (debounced) and gets
    // the problems back; a valid one becomes the draft.
    post("/design") {
        val ctx = call.appContext
        val components = ctx.components ?: return@post call.componentNotFound()
        val stored = components.get(call.screenId) ?: return@post call.componentNotFound()
        val checked = checkComponent(stored.id, call.receiveText(), ctx.settings)
        if (checked.problems.isEmpty()) {
            components.saveDraft(stored.id, ComponentJson.encode(checked.definition!!))
        }
        val answer = buildJsonObject {
            put("saved", checked.problems.isEmpty())
            // The compiled RC JSON for the designer's "Remote Compose" tab.
            checked.definition?.let { put("body", it.body) }
            putJsonArray("problems") { checked.problems.forEach { add(JsonPrimitive(it)) } }
        }
        call.respondText(
            answer.toString(),
            ContentType.Application.Json,
            if (checked.problems.isEmpty()) HttpStatusCode.OK else HttpStatusCode.UnprocessableEntity,
        )
    }
}

/** The designer's AI chat (T-062): the model's reply plus, when it wrote a definition, the checked JSON. */
private suspend fun ApplicationCall.componentAiChat(
    components: ComponentStore,
    settings: SettingsStore,
    aiClient: ComponentAiClient,
) {
    val stored = components.get(screenId) ?: return componentNotFound()
    val config = serverSettings?.let { AiConfig.from(it) }
        ?: return aiError("AI provider is not configured. Configure Ollama or an OpenAI-compatible API in Agents.")
    val req = try {
        Json { ignoreUnknownKeys = true }.decodeFromString(AiChatRequest.serializer(), receiveText())
    } catch (e: Exception) {
        return aiError("Invalid chat request: ${e.message}")
    }
    if (req.messages.isEmpty()) return aiError("Message cannot be empty.")
    val invalidImage = req.messages.any { m ->
        !m.imageBase64.isNullOrBlank() && (
            m.imageBase64.length > ComponentAiClient.MAX_IMAGE_BASE64_CHARS ||
                (m.imageMime != null && m.imageMime !in ComponentAiClient.ALLOWED_IMAGE_MIMES)
            )
    }
    if (invalidImage) return aiError("Image must be PNG, JPEG, or WebP and at most 5 MB.")
    val currentJson = req.currentJson.ifBlank { stored.draftJson ?: stored.liveJson.orEmpty() }
    val brand = settings[SettingsStore.BRAND]?.let { Json.decodeFromString(BrandConfig.serializer(), it) }
    val reply = try {
        withContext(Dispatchers.IO) { aiClient.chat(config, stored.id, currentJson, brandColors(brand), req.messages) }
    } catch (e: Exception) {
        return aiError(e.message ?: "AI provider request failed.", HttpStatusCode.BadGateway)
    }
    val extracted = ComponentAiClient.extractJsonObject(reply)
    val answer = buildJsonObject {
        put("reply", reply)
        if (extracted != null) {
            val checked = checkComponent(stored.id, extracted, settings)
            put("json", checked.definition?.let(ComponentJson::encode) ?: extracted)
            putJsonArray("problems") { checked.problems.forEach { add(JsonPrimitive(it)) } }
        } else {
            putJsonArray("problems") {}
        }
    }
    respondText(answer.toString(), ContentType.Application.Json, HttpStatusCode.OK)
}

private suspend fun ApplicationCall.aiError(message: String, status: HttpStatusCode = HttpStatusCode.BadRequest) =
    respondText(buildJsonObject { put("error", message) }.toString(), ContentType.Application.Json, status)
