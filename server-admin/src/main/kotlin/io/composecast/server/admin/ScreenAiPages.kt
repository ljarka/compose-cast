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

private const val MAX_SCREEN_NEW_IMAGES = 4
private val NEW_IMAGE_PLACEHOLDER = Regex("""\{\{newImage\.([a-z0-9][a-z0-9_-]{0,63})\}\}""")

private data class NewImageSpec(val key: String, val prompt: String)

private data class ScreenProposal(
    val screen: ScreenDefinition?,
    val candidateJson: String?,
    val newComponents: List<ComponentDefinition>,
    val newImages: List<NewImageSpec>,
    val problems: List<String>,
)

private fun validateScreenProposal(
    reply: String,
    root: JsonObject,
    screenId: String,
    existingComponents: Map<String, ComponentDefinition>,
    componentStore: ComponentStore?,
    canGenerateImages: Boolean,
    settings: SettingsStore,
): ScreenProposal {
    val generated = ComponentAiClient.extractJsonObject(reply)
        ?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
    val proposedTitle = generated?.get("title") as? JsonPrimitive
    val proposedComponents = generated?.get("components") as? JsonArray
    val (newDefinitions, componentProblems) = parseNewComponents(
        generated?.get("newComponents"),
        componentStore,
        settings,
    )
    val (newImages, imageProblems) = parseNewImages(generated?.get("newImages"), canGenerateImages)
    val candidate = if (proposedTitle?.isString == true && proposedComponents != null) {
        JsonObject(root + mapOf("title" to proposedTitle, "components" to proposedComponents))
    } else {
        null
    }
    val candidateJson = candidate?.toString()
    val declaredKeys = newImages.map { it.key }.toSet()
    val checkableJson = candidateJson?.let { json ->
        declaredKeys.fold(json) { acc, key -> acc.replace("{{newImage.$key}}", "/media/__pending_$key") }
    }
    val checked = checkableJson?.let { ScreenJson.check(it) }
    val next = checked?.screen
    val problems = buildList {
        addAll(componentProblems)
        addAll(imageProblems)
        if (next == null || next.id != screenId) {
            val probs = checked?.problems?.takeIf { it.isNotEmpty() }
                ?: listOf("AI response must contain a JSON object with a string title and a components array.")
            addAll(probs)
        } else {
            val available = existingComponents + newDefinitions.associateBy { it.id }
            addAll(customUseProblems(next, available))
            NEW_IMAGE_PLACEHOLDER.findAll(candidateJson.orEmpty()).map { it.groupValues[1] }.distinct().forEach { key ->
                if (key !in declaredKeys) {
                    add("components: references {{newImage.$key}} which is not declared in newImages")
                }
            }
        }
    }
    return ScreenProposal(next, candidateJson, newDefinitions, newImages, problems)
}

private fun parseNewImages(
    raw: kotlinx.serialization.json.JsonElement?,
    canGenerateImages: Boolean,
): Pair<List<NewImageSpec>, List<String>> {
    if (raw == null || raw is kotlinx.serialization.json.JsonNull) return emptyList<NewImageSpec>() to emptyList()
    val array = raw as? JsonArray
        ?: return emptyList<NewImageSpec>() to listOf("newImages: must be a JSON array")
    if (array.isEmpty()) return emptyList<NewImageSpec>() to emptyList()
    if (!canGenerateImages) {
        return emptyList<NewImageSpec>() to listOf("newImages: AI image generation is not configured")
    }
    if (array.size > MAX_SCREEN_NEW_IMAGES) {
        return emptyList<NewImageSpec>() to listOf("newImages: at most $MAX_SCREEN_NEW_IMAGES images per request")
    }
    val specs = mutableListOf<NewImageSpec>()
    val problems = mutableListOf<String>()
    val seen = mutableSetOf<String>()
    array.forEachIndexed { index, element ->
        val obj = element as? JsonObject
        if (obj == null) {
            problems += "newImages[$index]: must be a JSON object"
            return@forEachIndexed
        }
        val key = (obj["key"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim().orEmpty()
        val prompt = (obj["prompt"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim().orEmpty()
        when {
            !COMPONENT_ID.matches(key) ->
                problems += "newImages[$index]: key '$key' must match [a-z0-9][a-z0-9_-]{0,63}"
            !seen.add(key) -> problems += "newImages[$index]: duplicate key '$key'"
            prompt.isBlank() -> problems += "newImages[$index] ($key): prompt must not be blank"
            else -> specs += NewImageSpec(key, prompt)
        }
    }
    return specs to problems
}

private fun generateScreenImages(
    specs: List<NewImageSpec>,
    config: ImageAiConfig,
    media: MediaStore,
    client: ImageAiClient,
): List<Pair<String, SavedGeneratedImage>> {
    val generated = mutableListOf<Pair<String, SavedGeneratedImage>>()
    try {
        for (spec in specs) {
            generated += spec.key to client.generateAndStore(config, media, spec.prompt)
        }
    } catch (e: Exception) {
        generated.forEach { (_, img) -> runCatching { media.delete(img.id) } }
        throw e
    }
    return generated
}

private fun hasInvalidImage(messages: List<AiChatMessage>): Boolean = messages.any { m ->
    !m.imageBase64.isNullOrBlank() && (
        m.imageBase64.length > ComponentAiClient.MAX_IMAGE_BASE64_CHARS ||
            (m.imageMime != null && m.imageMime !in ComponentAiClient.ALLOWED_IMAGE_MIMES)
        )
}

private fun publishNewComponents(
    definitions: List<ComponentDefinition>,
    publishing: ScreenPublishing,
    by: String,
): Pair<List<String>, String?> {
    val createdIds = mutableListOf<String>()
    for (definition in definitions) {
        try {
            publishing.publishComponent(definition.id, ComponentJson.encode(definition), by)
            createdIds += definition.id
        } catch (e: PublishException) {
            createdIds.forEach { runCatching { publishing.deleteComponent(it) } }
            return emptyList<String>() to
                "newComponents (${definition.id}): ${e.message ?: "Could not publish component."}"
        }
    }
    return createdIds to null
}

private fun sameScreenConfiguration(expected: ScreenDefinition, previous: ScreenDefinition, screenId: String) =
    expected.id == screenId && previous.id == screenId &&
        expected.params == previous.params &&
        expected.data == previous.data &&
        expected.live == previous.live &&
        expected.lookups == previous.lookups &&
        expected.values == previous.values &&
        expected.error == previous.error

private fun parseNewComponents(
    raw: kotlinx.serialization.json.JsonElement?,
    componentStore: ComponentStore?,
    settings: SettingsStore,
): Pair<List<ComponentDefinition>, List<String>> {
    if (raw == null ||
        raw is kotlinx.serialization.json.JsonNull
    ) {
        return emptyList<ComponentDefinition>() to emptyList()
    }
    val array = raw as? JsonArray
        ?: return emptyList<ComponentDefinition>() to listOf("newComponents: must be a JSON array")
    if (array.isEmpty()) return emptyList<ComponentDefinition>() to emptyList()
    if (componentStore == null) {
        return emptyList<ComponentDefinition>() to listOf("newComponents: custom components are not enabled")
    }
    val definitions = mutableListOf<ComponentDefinition>()
    val problems = mutableListOf<String>()
    val seenIds = mutableSetOf<String>()
    array.forEachIndexed { index, element ->
        val obj = element as? JsonObject
        if (obj == null) {
            problems += "newComponents[$index]: must be a JSON object"
            return@forEachIndexed
        }
        val id = (obj["id"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim().orEmpty()
        if (!COMPONENT_ID.matches(id)) {
            problems += "newComponents[$index]: id '$id' must match [a-z0-9][a-z0-9_-]{0,63}"
            return@forEachIndexed
        }
        if (!seenIds.add(id)) {
            problems += "newComponents[$index]: duplicate component id '$id'"
            return@forEachIndexed
        }
        if (componentStore.get(id) != null) {
            problems += "newComponents[$index]: component '$id' already exists; reuse it or choose a new id"
            return@forEachIndexed
        }
        val checked = checkComponent(id, obj.toString(), settings)
        val definition = checked.definition
        if (definition == null || checked.problems.isNotEmpty()) {
            checked.problems.forEach { p -> problems += "newComponents[$index] ($id): $p" }
        } else {
            definitions += definition
        }
    }
    return definitions to problems
}

private fun customUseProblems(screen: ScreenDefinition, available: Map<String, ComponentDefinition>): List<String> =
    buildList {
        CustomComponents.uses(screen).forEach { (path, use) ->
            val def = available[use.component]
            if (def == null) {
                add("$path: unknown custom component '${use.component}'")
                return@forEach
            }
            use.args.keys.filter { it !in def.params }.forEach { key ->
                add("$path: unknown arg '$key' for custom component '${use.component}'")
            }
            def.params.filterValues { it.default == null }.keys.filter { it !in use.args }.forEach { key ->
                add("$path: missing required arg '$key' for custom component '${use.component}'")
            }
        }
    }

private fun usedCustomComponents(screens: ScreenStore): Set<String> = buildSet {
    screens.list().forEach { stored ->
        listOfNotNull(stored.liveJson, stored.draftJson).forEach { json ->
            ScreenJson.check(json).screen?.let { screen ->
                CustomComponents.uses(screen).forEach { (_, use) -> add(use.component) }
            }
        }
    }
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
