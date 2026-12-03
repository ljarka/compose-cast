package io.composecast.server.admin

import io.composecast.protocol.BrandConfig
import io.composecast.protocol.ScreenDefinition
import io.composecast.protocol.ScreenJson
import io.composecast.server.store.ScreenStore
import io.composecast.server.store.SettingsStore
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

private val LenientJson = Json { ignoreUnknownKeys = true }

/** Screen-level AI routes mounted below `/admin/screens/{id}/visual` (T-062, ADR 0036). */
internal fun Route.screenAiPages(
    screens: ScreenStore,
    settings: SettingsStore,
    publishing: ScreenPublishing,
    aiClient: ComponentAiClient,
) {
    get("/ai.js") {
        val js = checkNotNull(ScreenAi::class.java.getResource("/admin-assets/screen-ai.js")) {
            "missing resource admin-assets/screen-ai.js"
        }.readBytes()
        call.respondText(js.decodeToString(), ContentType.Application.JavaScript)
    }
    post("/ai/chat") {
        call.screenAiChat(screens, settings, publishing, aiClient)
    }
    post("/ai/undo") {
        call.undoScreenAi(screens, publishing)
    }
}

private suspend fun ApplicationCall.screenAiChat(
    screens: ScreenStore,
    settings: SettingsStore,
    publishing: ScreenPublishing,
    aiClient: ComponentAiClient,
) {
    val config = AiConfig.from(settings)
        ?: return respondAiError(
            "AI provider is not configured. Configure Ollama or OpenAI-compatible API in Settings.",
            HttpStatusCode.BadRequest,
        )
    val req = try {
        LenientJson.decodeFromString(ScreenAiChatRequest.serializer(), receiveText())
    } catch (e: Exception) {
        return respondAiError("Invalid chat request: ${e.message}", HttpStatusCode.BadRequest)
    }
    if (req.messages.isEmpty()) return respondAiError("Message cannot be empty.", HttpStatusCode.BadRequest)
    val invalidImage = req.messages.firstOrNull { m ->
        !m.imageBase64.isNullOrBlank() && (
            m.imageBase64.length > ComponentAiClient.MAX_IMAGE_BASE64_CHARS ||
                (m.imageMime != null && m.imageMime !in ComponentAiClient.ALLOWED_IMAGE_MIMES)
            )
    }
    if (invalidImage != null) {
        return respondAiError("Image must be PNG, JPEG, or WebP and at most 5 MB.", HttpStatusCode.BadRequest)
    }

    val stored = screens.get(screenId)
        ?: return respondText("No screen '$screenId'", status = HttpStatusCode.NotFound)
    val initialJson = stored.draftJson ?: stored.liveJson.orEmpty()
    val initialScreen = ScreenJson.check(initialJson).screen
        ?: return respondAiError(
            "Save a valid screen before asking AI to change it.",
            HttpStatusCode.UnprocessableEntity,
        )
    val canonicalInitial = ScreenJson.encode(initialScreen)
    val expected = ScreenJson.check(req.expectedJson).screen?.let(ScreenJson::encode)
    if (expected != canonicalInitial) {
        return respondAiError(
            "The screen changed or has unsaved edits. Save or reload it before asking AI.",
            HttpStatusCode.Conflict,
        )
    }

    val root = Json.parseToJsonElement(canonicalInitial) as JsonObject
    val brand = settings[SettingsStore.BRAND]?.let { Json.decodeFromString(BrandConfig.serializer(), it) }
    val prompt = ScreenAi.systemPrompt(
        title = initialScreen.title,
        components = root["components"] as? JsonArray ?: JsonArray(emptyList()),
        dataSourceNames = initialScreen.data.keys.sorted(),
        parameterNames = initialScreen.params.keys.sorted(),
        valueNames = initialScreen.values.keys.sorted(),
        customComponentIds = customComponents().keys.sorted(),
        brandColorsJson = brandColors(brand),
    )
    val reply = try {
        withContext(Dispatchers.IO) { aiClient.chat(config, prompt, req.messages) }
    } catch (e: Exception) {
        return respondAiError(e.message ?: "AI provider request failed.", HttpStatusCode.BadGateway)
    }

    val generated = ComponentAiClient.extractJsonObject(reply)
        ?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
    val proposedTitle = generated?.get("title") as? JsonPrimitive
    val proposedComponents = generated?.get("components") as? JsonArray
    val candidate = if (proposedTitle?.isString == true && proposedComponents != null) {
        JsonObject(root + mapOf("title" to proposedTitle, "components" to proposedComponents))
    } else {
        null
    }
    val checked = candidate?.let { ScreenJson.check(it.toString()) }
    val next = checked?.screen
    if (next == null || next.id != stored.id) {
        val problems = checked?.problems?.takeIf { it.isNotEmpty() }
            ?: listOf("AI response must contain a JSON object with a string title and a components array.")
        return respondAiValidation(reply, problems)
    }

    val latest = screens.get(stored.id)
    val latestJson = latest?.draftJson ?: latest?.liveJson.orEmpty()
    val canonicalLatest = ScreenJson.check(latestJson).screen?.let(ScreenJson::encode)
    if (canonicalLatest != canonicalInitial) {
        return respondAiError(
            "The screen changed while AI was working. Nothing was saved; try again.",
            HttpStatusCode.Conflict,
        )
    }

    val saved = ScreenJson.encode(next)
    screens.saveDraft(stored.id, saved)
    publishing.updatePreview(saved, adminUser.previewOwner)
    respondText(
        buildJsonObject {
            put("reply", reply)
            put("json", saved)
            put("previousJson", canonicalInitial)
            put("previousWasDraft", stored.draftJson != null)
            putJsonArray("problems") {}
        }.toString(),
        ContentType.Application.Json,
    )
}

private suspend fun ApplicationCall.undoScreenAi(screens: ScreenStore, publishing: ScreenPublishing) {
    val req = try {
        Json.decodeFromString(ScreenAiUndoRequest.serializer(), receiveText())
    } catch (e: Exception) {
        return respondAiError("Invalid undo request: ${e.message}", HttpStatusCode.BadRequest)
    }
    val stored = screens.get(screenId)
        ?: return respondText("No screen '$screenId'", status = HttpStatusCode.NotFound)
    if (stored.draftJson != req.expectedJson) {
        return respondAiError(
            "The screen has changed since this suggestion. Undo newer changes first.",
            HttpStatusCode.Conflict,
        )
    }
    val expected = ScreenJson.check(req.expectedJson).screen
    val previous = ScreenJson.check(req.previousJson).screen
    if (expected == null || previous == null || !sameScreenConfiguration(expected, previous, stored.id)) {
        return respondAiError("The previous screen cannot be restored safely.", HttpStatusCode.UnprocessableEntity)
    }

    if (req.previousWasDraft) {
        screens.saveDraft(stored.id, ScreenJson.encode(previous))
    } else {
        screens.discardDraft(stored.id)
    }
    val restored = screens.get(stored.id)?.let { it.draftJson ?: it.liveJson.orEmpty() }.orEmpty()
    publishing.updatePreview(restored, adminUser.previewOwner)
    respondText(
        buildJsonObject {
            put("saved", true)
            put("json", restored)
        }.toString(),
        ContentType.Application.Json,
    )
}

private fun sameScreenConfiguration(expected: ScreenDefinition, previous: ScreenDefinition, screenId: String) =
    expected.id == screenId && previous.id == screenId &&
        expected.params == previous.params &&
        expected.data == previous.data &&
        expected.live == previous.live &&
        expected.lookups == previous.lookups &&
        expected.values == previous.values &&
        expected.error == previous.error

private suspend fun ApplicationCall.respondAiError(message: String, status: HttpStatusCode) = respondText(
    buildJsonObject { put("error", message) }.toString(),
    ContentType.Application.Json,
    status,
)

private suspend fun ApplicationCall.respondAiValidation(reply: String, problems: List<String>) = respondText(
    buildJsonObject {
        put("reply", reply)
        putJsonArray("problems") { problems.forEach { add(JsonPrimitive(it)) } }
    }.toString(),
    ContentType.Application.Json,
    HttpStatusCode.UnprocessableEntity,
)
