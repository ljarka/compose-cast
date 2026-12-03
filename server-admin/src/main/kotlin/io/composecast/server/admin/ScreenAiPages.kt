package io.composecast.server.admin

import io.composecast.protocol.BrandConfig
import io.composecast.protocol.ComponentDefinition
import io.composecast.protocol.ComponentJson
import io.composecast.protocol.ScreenDefinition
import io.composecast.protocol.ScreenJson
import io.composecast.server.sdk.CustomComponents
import io.composecast.server.store.ComponentStore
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
    val existingComponents = customComponents()
    val prompt = ScreenAi.systemPrompt(
        title = initialScreen.title,
        components = root["components"] as? JsonArray ?: JsonArray(emptyList()),
        dataSourceNames = initialScreen.data.keys.sorted(),
        parameterNames = initialScreen.params.keys.sorted(),
        valueNames = initialScreen.values.keys.sorted(),
        customComponents = existingComponents,
        canCreateCustomComponents = componentStore != null,
        brandColorsJson = brandColors(brand),
    )
    val reply = try {
        withContext(Dispatchers.IO) { aiClient.chat(config, prompt, req.messages) }
    } catch (e: Exception) {
        return respondAiError(e.message ?: "AI provider request failed.", HttpStatusCode.BadGateway)
    }

    val proposal = validateScreenProposal(reply, root, stored.id, existingComponents, componentStore, settings)
    if (proposal.problems.isNotEmpty() || proposal.screen == null) {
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

    val (createdIds, publishProblem) = publishNewComponents(proposal.newComponents, publishing, adminUser.email)
    if (publishProblem != null) {
        return respondAiValidation(reply, listOf(publishProblem))
    }

    val saved = ScreenJson.encode(proposal.screen)
    screens.saveDraft(stored.id, saved)
    publishing.updatePreview(saved, adminUser.previewOwner)
    respondText(
        buildJsonObject {
            put("reply", reply)
            put("json", saved)
            put("previousJson", canonicalInitial)
            put("previousWasDraft", stored.draftJson != null)
            putJsonArray("createdComponents") { createdIds.forEach { add(JsonPrimitive(it)) } }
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

private data class ScreenProposal(
    val screen: ScreenDefinition?,
    val newComponents: List<ComponentDefinition>,
    val problems: List<String>,
)

private fun validateScreenProposal(
    reply: String,
    root: JsonObject,
    screenId: String,
    existingComponents: Map<String, ComponentDefinition>,
    componentStore: ComponentStore?,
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
    val candidate = if (proposedTitle?.isString == true && proposedComponents != null) {
        JsonObject(root + mapOf("title" to proposedTitle, "components" to proposedComponents))
    } else {
        null
    }
    val checked = candidate?.let { ScreenJson.check(it.toString()) }
    val next = checked?.screen
    val problems = buildList {
        addAll(componentProblems)
        if (next == null || next.id != screenId) {
            val probs = checked?.problems?.takeIf { it.isNotEmpty() }
                ?: listOf("AI response must contain a JSON object with a string title and a components array.")
            addAll(probs)
        } else {
            val available = existingComponents + newDefinitions.associateBy { it.id }
            addAll(customUseProblems(next, available))
        }
    }
    return ScreenProposal(next, newDefinitions, problems)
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
