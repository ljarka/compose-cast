package io.composecast.server.admin

import io.composecast.protocol.BrandConfig
import io.composecast.protocol.ScreenDefinition
import io.composecast.protocol.ScreenJson
import io.composecast.server.store.MediaStore
import io.composecast.server.store.ScreenStore
import io.composecast.server.store.SettingsStore
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/**
 * One screen AI turn (T-062, ADR 0036) without HTTP formatting, shared by the visual editor's chat
 * (`ScreenAiPages`) and the phone authoring chat (`MobileApi`, T-079).
 */
internal sealed interface ScreenAiOutcome {
    /** Nothing was asked or saved. */
    data class Failure(val message: String, val status: HttpStatusCode) : ScreenAiOutcome

    /** The model answered, but its screen was not valid: nothing was saved. */
    data class Invalid(val reply: String, val problems: List<String>) : ScreenAiOutcome

    /** The model asked clarifying questions (A2UI form in the phone chat): nothing was saved. */
    data class Question(val reply: String, val questions: List<ClarifyingQuestion>) : ScreenAiOutcome

    /** The proposal was saved as the draft of the screen. */
    data class Applied(
        val reply: String,
        val savedJson: String,
        val previousJson: String,
        val previousWasDraft: Boolean,
        val createdComponents: List<String>,
        val createdImages: List<SavedGeneratedImage>,
        /** T-082: the empty screens created as navigate targets (id → JSON). */
        val createdScreens: Map<String, String> = emptyMap(),
        /** The designer prompt of the turn (T-080: the lesson prompt quotes its rules). */
        val systemPrompt: String = "",
    ) : ScreenAiOutcome {
        /** What [undoScreenAiChange] needs to put the screen back. */
        val undo: ScreenAiUndoRequest
            get() = ScreenAiUndoRequest(
                expectedJson = savedJson,
                previousJson = previousJson,
                previousWasDraft = previousWasDraft,
                createdComponents = createdComponents,
                createdImages = createdImages.map { it.id },
                createdScreens = createdScreens,
            )
    }

    companion object {
        val notConfigured = Failure(
            "AI provider is not configured. Configure Ollama or an OpenAI-compatible API in Agents.",
            HttpStatusCode.BadRequest,
        )
    }
}

internal sealed interface ScreenAiUndoOutcome {
    data class Failure(val failure: ScreenAiOutcome.Failure) : ScreenAiUndoOutcome

    /** The draft-else-live JSON after the undo. */
    data class Restored(val json: String) : ScreenAiUndoOutcome
}

/**
 * Asks the model to change screen [ApplicationCall.screenId] and saves a valid answer as its draft.
 * [expectedJson]: the screen the caller shows (the editor's textarea); null = whatever is stored
 * (the phone shows no JSON). Either way a change made while the model works is refused.
 */
internal suspend fun ApplicationCall.screenAiTurn(
    screens: ScreenStore,
    settings: SettingsStore,
    publishing: ScreenPublishing,
    aiClient: ComponentAiClient,
    messages: List<AiChatMessage>,
    expectedJson: String?,
    canAskQuestions: Boolean = false,
): ScreenAiOutcome {
    val server = serverSettings ?: return ScreenAiOutcome.notConfigured
    val config = AiConfig.from(server) ?: return ScreenAiOutcome.notConfigured
    if (messages.isEmpty()) return ScreenAiOutcome.Failure("Message cannot be empty.", HttpStatusCode.BadRequest)
    if (hasInvalidImage(messages)) {
        return ScreenAiOutcome.Failure(
            "Image must be PNG, JPEG, or WebP and at most 5 MB.",
            HttpStatusCode.BadRequest,
        )
    }

    val stored = screens.get(screenId)
        ?: return ScreenAiOutcome.Failure("No screen '$screenId'", HttpStatusCode.NotFound)
    val initialJson = stored.draftJson ?: stored.liveJson.orEmpty()
    val initialScreen = ScreenJson.check(initialJson).screen
        ?: return ScreenAiOutcome.Failure(
            "Save a valid screen before asking AI to change it.",
            HttpStatusCode.UnprocessableEntity,
        )
    val canonicalInitial = ScreenJson.encode(initialScreen)
    if (expectedJson != null) {
        val expected = ScreenJson.check(expectedJson).screen?.let(ScreenJson::encode)
        if (expected != canonicalInitial) {
            return ScreenAiOutcome.Failure(
                "The screen changed or has unsaved edits. Save or reload it before asking AI.",
                HttpStatusCode.Conflict,
            )
        }
    }

    val root = Json.parseToJsonElement(canonicalInitial) as JsonObject
    val brand = settings[SettingsStore.BRAND]?.let { Json.decodeFromString(BrandConfig.serializer(), it) }
    val componentStore = appContextOrNull?.components ?: application.attributes.getOrNull(ComponentStoreKey)
    val mediaStore = appContextOrNull?.media ?: application.attributes.getOrNull(MediaStoreKey)
    val imageConfig = if (mediaStore != null) ImageAiConfig.from(server) else null
    val existingComponents = customComponents()
    val allScreens = screens.list().associate { it.id to screenTitle(it) }
    val basePrompt = ScreenAi.systemPrompt(
        title = initialScreen.title,
        components = root["components"] as? JsonArray ?: JsonArray(emptyList()),
        dataSourceNames = initialScreen.data.keys.sorted(),
        parameterNames = initialScreen.params.keys.sorted(),
        valueNames = initialScreen.values.keys.sorted(),
        customComponents = existingComponents,
        canCreateCustomComponents = componentStore != null,
        canGenerateImages = imageConfig != null,
        canAskQuestions = canAskQuestions,
        brandColorsJson = brandColors(brand),
    ) + screensPromptSection(allScreens, stored.id, canAskQuestions)
    // T-080: approved lessons go into every screen prompt; their counters see every turn.
    val lessonStore = application.attributes.getOrNull(AiLessonStoreKey)
    val lessons = lessonStore?.approved().orEmpty()
    val prompt = basePrompt + lessonsPromptSection(lessons)
    val reply = try {
        withContext(Dispatchers.IO) { aiClient.chat(config, prompt, messages) }
    } catch (e: Exception) {
        return ScreenAiOutcome.Failure(e.message ?: "AI provider request failed.", HttpStatusCode.BadGateway)
    }
    if (canAskQuestions) {
        val questions = clarifyingQuestions(reply)
        if (questions.isNotEmpty()) return ScreenAiOutcome.Question(reply, questions)
    }

    val proposal = validateScreenProposal(
        reply = reply,
        root = root,
        screenId = stored.id,
        existingComponents = existingComponents,
        componentStore = componentStore,
        canGenerateImages = imageConfig != null,
        settings = settings,
        existingScreens = allScreens.keys,
    )
    lessonStore?.let { recordLessonUses(it, lessons, reply, proposal.problems) }
    if (proposal.problems.isNotEmpty() || proposal.screen == null || proposal.candidateJson == null) {
        return ScreenAiOutcome.Invalid(reply, proposal.problems)
    }

    val latest = screens.get(stored.id)
    val latestJson = latest?.draftJson ?: latest?.liveJson.orEmpty()
    val canonicalLatest = ScreenJson.check(latestJson).screen?.let(ScreenJson::encode)
    if (canonicalLatest != canonicalInitial) {
        return ScreenAiOutcome.Failure(
            "The screen changed while AI was working. Nothing was saved; try again.",
            HttpStatusCode.Conflict,
        )
    }

    return applyScreenProposal(
        stored = stored,
        canonicalInitial = canonicalInitial,
        reply = reply,
        proposal = proposal,
        imageConfig = imageConfig,
        mediaStore = mediaStore,
        screens = screens,
        publishing = publishing,
    ).let { if (it is ScreenAiOutcome.Applied) it.copy(systemPrompt = basePrompt) else it }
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
): ScreenAiOutcome {
    val generatedImages = if (proposal.newImages.isNotEmpty() && imageConfig != null && mediaStore != null) {
        val imageAiClient = application.attributes.getOrNull(ImageAiClientKey) ?: ImageAiClient()
        try {
            withContext(Dispatchers.IO) {
                generateScreenImages(proposal.newImages, imageConfig, mediaStore, imageAiClient)
            }
        } catch (e: Exception) {
            return ScreenAiOutcome.Failure(e.message ?: "Image generation failed.", HttpStatusCode.BadGateway)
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
            return ScreenAiOutcome.Invalid(
                reply,
                listOf("Screen became invalid after inserting generated image URLs."),
            )
        }
    }

    val (createdIds, publishProblem) = publishNewComponents(proposal.newComponents, publishing, adminUser.email)
    if (publishProblem != null) {
        generatedImages.forEach { (_, savedImg) -> mediaStore?.delete(savedImg.id) }
        return ScreenAiOutcome.Invalid(reply, listOf(publishProblem))
    }

    val saved = ScreenJson.encode(finalScreen)
    draftUndoHistory.record(stored.id, DraftUndoHistory.Snapshot(canonicalInitial, ""), saved, screens.appId)
    screens.saveDraft(stored.id, saved)
    // T-082: navigate targets that do not exist yet become empty drafts, designed in their own chat.
    val createdScreens = proposal.newScreens.filter { screens.get(it.id) == null }.associate { spec ->
        val json = ScreenJson.encode(ScreenDefinition(id = spec.id, title = spec.title))
        screens.saveDraft(spec.id, json)
        spec.id to json
    }
    publishing.updatePreview(saved, adminUser.previewOwner)
    return ScreenAiOutcome.Applied(
        reply = reply,
        savedJson = saved,
        previousJson = canonicalInitial,
        previousWasDraft = stored.draftJson != null,
        createdComponents = createdIds,
        createdImages = generatedImages.map { it.second },
        createdScreens = createdScreens,
    )
}

/**
 * The guarded undo of ADR 0036: puts the screen back only while its draft is still exactly what
 * the AI saved, and removes components and images the AI created that nothing uses any more.
 */
internal fun ApplicationCall.undoScreenAiChange(
    screens: ScreenStore,
    publishing: ScreenPublishing,
    req: ScreenAiUndoRequest,
): ScreenAiUndoOutcome {
    fun failure(message: String, status: HttpStatusCode) =
        ScreenAiUndoOutcome.Failure(ScreenAiOutcome.Failure(message, status))

    val stored = screens.get(screenId) ?: return failure("No screen '$screenId'", HttpStatusCode.NotFound)
    if (stored.draftJson != req.expectedJson) {
        return failure(
            "The screen has changed since this suggestion. Undo newer changes first.",
            HttpStatusCode.Conflict,
        )
    }
    val expected = ScreenJson.check(req.expectedJson).screen
    val previous = ScreenJson.check(req.previousJson).screen
    if (expected == null || previous == null || !sameScreenConfiguration(expected, previous, stored.id)) {
        return failure("The previous screen cannot be restored safely.", HttpStatusCode.UnprocessableEntity)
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
    val mediaStore = appContextOrNull?.media ?: application.attributes.getOrNull(MediaStoreKey)
    if (req.createdImages.isNotEmpty() && mediaStore != null) {
        val allScreenJson = screens.list().flatMap { listOfNotNull(it.liveJson, it.draftJson) }
        req.createdImages.distinct().forEach { mediaId ->
            if (allScreenJson.none { it.contains("/media/$mediaId") }) {
                runCatching { mediaStore.delete(mediaId) }
            }
        }
    }
    // T-082: empty screens this change created go too, unless someone published or edited them meanwhile.
    req.createdScreens.forEach { (id, json) ->
        val created = screens.get(id)
        if (created != null && created.liveJson == null && created.draftJson == json) screens.delete(id)
    }
    val restored = screens.get(stored.id)?.let { it.draftJson ?: it.liveJson.orEmpty() }.orEmpty()
    publishing.updatePreview(restored, adminUser.previewOwner)
    return ScreenAiUndoOutcome.Restored(restored)
}
