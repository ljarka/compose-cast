package io.composecast.server.admin

import io.composecast.protocol.BrandConfig
import io.composecast.protocol.ComponentDefinition
import io.composecast.protocol.ComponentJson
import io.composecast.protocol.ScreenDefinition
import io.composecast.protocol.ScreenJson
import io.composecast.server.sdk.CustomComponents
import io.composecast.server.store.ComponentStore
import io.composecast.server.store.MediaStore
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
    if (hasInvalidImage(req.messages)) {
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
    val componentStore = application.attributes.getOrNull(ComponentStoreKey)
    val mediaStore = application.attributes.getOrNull(MediaStoreKey)
    val imageConfig = if (mediaStore != null) ImageAiConfig.from(settings) else null
    val existingComponents = customComponents()
    val prompt = ScreenAi.systemPrompt(
        title = initialScreen.title,
        components = root["components"] as? JsonArray ?: JsonArray(emptyList()),
        dataSourceNames = initialScreen.data.keys.sorted(),
        parameterNames = initialScreen.params.keys.sorted(),
        valueNames = initialScreen.values.keys.sorted(),
        customComponents = existingComponents,
        canCreateCustomComponents = componentStore != null,
        canGenerateImages = imageConfig != null,
        brandColorsJson = brandColors(brand),
    )
    val reply = try {
        withContext(Dispatchers.IO) { aiClient.chat(config, prompt, req.messages) }
    } catch (e: Exception) {
        return respondAiError(e.message ?: "AI provider request failed.", HttpStatusCode.BadGateway)
    }

    val proposal = validateScreenProposal(
        reply = reply,
        root = root,
        screenId = stored.id,
        existingComponents = existingComponents,
        componentStore = componentStore,
        canGenerateImages = imageConfig != null,
        settings = settings,
    )
    if (proposal.problems.isNotEmpty() || proposal.screen == null || proposal.candidateJson == null) {
        return respondAiValidation(reply, proposal.problems)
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

    applyScreenProposal(
        stored = stored,
        canonicalInitial = canonicalInitial,
        reply = reply,
        proposal = proposal,
        imageConfig = imageConfig,
        mediaStore = mediaStore,
        screens = screens,
        publishing = publishing,
    )
}

private suspend fun ApplicationCall.applyScreenProposal(
    stored: ScreenStore.StoredScreen,
    canonicalInitial: String,
    reply: String,
    proposal: ScreenProposal,
    imageConfig: ImageAiConfig?,
    mediaStore: MediaStore?,
    screens: ScreenStore,
    publishing: ScreenPublishing,
) {
    val generatedImages = if (proposal.newImages.isNotEmpty() && imageConfig != null && mediaStore != null) {
        val imageAiClient = application.attributes.getOrNull(ImageAiClientKey) ?: ImageAiClient()
        try {
            withContext(Dispatchers.IO) {
                generateScreenImages(proposal.newImages, imageConfig, mediaStore, imageAiClient)
            }
        } catch (e: Exception) {
            return respondAiError(e.message ?: "Image generation failed.", HttpStatusCode.BadGateway)
        }
    } else {
        emptyList()
    }

    val finalScreen = if (generatedImages.isEmpty()) {
        proposal.screen!!
    } else {
        var substituted = proposal.candidateJson!!
        generatedImages.forEach { (key, savedImg) ->
            substituted = substituted.replace("{{newImage.$key}}", savedImg.url)
        }
        ScreenJson.check(substituted).screen ?: run {
            generatedImages.forEach { (_, savedImg) -> mediaStore?.delete(savedImg.id) }
            return respondAiValidation(reply, listOf("Screen became invalid after inserting generated image URLs."))
        }
    }

    val (createdIds, publishProblem) = publishNewComponents(proposal.newComponents, publishing, adminUser.email)
    if (publishProblem != null) {
        generatedImages.forEach { (_, savedImg) -> mediaStore?.delete(savedImg.id) }
        return respondAiValidation(reply, listOf(publishProblem))
    }

    val saved = ScreenJson.encode(finalScreen)
    draftUndoHistory.record(stored.id, DraftUndoHistory.Snapshot(canonicalInitial, ""), saved)
    screens.saveDraft(stored.id, saved)
    publishing.updatePreview(saved, adminUser.previewOwner)
    respondText(
        buildJsonObject {
            put("reply", reply)
            put("json", saved)
            put("previousJson", canonicalInitial)
            put("previousWasDraft", stored.draftJson != null)
            putJsonArray("createdComponents") { createdIds.forEach { add(JsonPrimitive(it)) } }
            putJsonArray("createdImages") {
                generatedImages.forEach { (_, img) ->
                    add(
                        buildJsonObject {
                            put("id", img.id)
                            put("url", img.url)
                            put("previewUrl", img.previewUrl)
                        },
                    )
                }
            }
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
    if (req.createdComponents.isNotEmpty()) {
        val stillUsed = usedCustomComponents(screens)
        req.createdComponents.distinct().forEach { componentId ->
            if (componentId !in stillUsed) {
                runCatching { publishing.deleteComponent(componentId) }
            }
        }
    }
    val mediaStore = application.attributes.getOrNull(MediaStoreKey)
    if (req.createdImages.isNotEmpty() && mediaStore != null) {
        val allScreenJson = screens.list().flatMap { listOfNotNull(it.liveJson, it.draftJson) }
        req.createdImages.distinct().forEach { mediaId ->
            if (allScreenJson.none { it.contains("/media/$mediaId") }) {
                runCatching { mediaStore.delete(mediaId) }
            }
        }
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
