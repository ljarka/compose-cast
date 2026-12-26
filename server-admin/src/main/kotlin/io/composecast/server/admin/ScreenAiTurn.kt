package io.composecast.server.admin

import io.composecast.protocol.BrandConfig
import io.composecast.protocol.ScreenDefinition
import io.composecast.protocol.ScreenJson
import io.composecast.server.store.AiTraceStore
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
    data class Invalid(val reply: String, val problems: List<String>, val traceId: Int? = null) : ScreenAiOutcome

    /** The model asked clarifying questions (A2UI form in the phone chat): nothing was saved. */
    data class Question(val reply: String, val questions: List<ClarifyingQuestion>, val traceId: Int? = null) :
        ScreenAiOutcome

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
        /** T-095: id of the `ai_turn_traces` row recorded for this turn (for linking `turn_id`). */
        val traceId: Int? = null,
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
    preTurnProblem(messages)?.let { return it }

    val stored = screens.get(screenId)
        ?: return ScreenAiOutcome.Failure("No screen '$screenId'", HttpStatusCode.NotFound)
    val canonicalInitial = checkedInitialScreen(stored, expectedJson)
        ?: return invalidInitialOutcome(stored)
    val initialScreen = ScreenJson.check(canonicalInitial).screen!!
    val root = Json.parseToJsonElement(canonicalInitial) as JsonObject
    val componentStore = appContextOrNull?.components
    val mediaStore = appContextOrNull?.media
    val imageConfig = if (mediaStore != null) ImageAiConfig.from(server) else null
    val existingComponents = customComponents()
    val allScreens = screens.list().associate { it.id to screenTitle(it) }
    val basePrompt = screenAiBasePrompt(
        initialScreen,
        root,
        settings,
        existingComponents,
        allScreens,
        canCreateCustomComponents = componentStore != null,
        canGenerateImages = imageConfig != null,
        canAskQuestions = canAskQuestions,
    )
    val lessonStore = application.attributes.getOrNull(AiLessonStoreKey)
    val lessons = lessonStore?.approved().orEmpty()
    val callResult = withContext(Dispatchers.IO) {
        aiClient.chatMeasured(config, basePrompt + lessonsPromptSection(lessons), messages)
    }
    val traceCtx = TurnTraceContext(
        application.attributes.getOrNull(AiTraceStoreKey),
        screens.appId,
        stored.id,
        adminUser.id,
        config,
        callResult.stats,
    )
    if (callResult is AiCallResult.Failure) {
        traceCtx.record(AiTraceStore.STATUS_FAILURE, summarizeFailureDetail(callResult.error.message))
        return ScreenAiOutcome.Failure(
            callResult.error.message ?: "AI provider request failed.",
            HttpStatusCode.BadGateway,
        )
    }
    val reply = (callResult as AiCallResult.Success).reply
    val redactionToken = detectProviderRedactionToken(
        messages.lastOrNull { it.role == "user" }?.content.orEmpty(),
        reply,
    )
    if (canAskQuestions) {
        val questions = clarifyingQuestions(reply)
        if (questions.isNotEmpty()) {
            val status = if (redactionToken != null) AiTraceStore.STATUS_REDACTED else AiTraceStore.STATUS_QUESTION
            return ScreenAiOutcome.Question(reply, questions, traceCtx.record(status, redactionToken))
        }
    }

    val proposal = validateScreenProposal(
        reply,
        root,
        stored.id,
        existingComponents,
        componentStore,
        canGenerateImages = imageConfig != null,
        settings = settings,
        existingScreens = allScreens.keys,
    )
    lessonStore?.let { recordLessonUses(it, lessons, reply, proposal.problems) }
    if (proposal.problems.isNotEmpty() || proposal.screen == null || proposal.candidateJson == null) {
        val status = if (redactionToken != null) AiTraceStore.STATUS_REDACTED else AiTraceStore.STATUS_INVALID
        val detail = redactionToken ?: firstDetailLine(proposal.problems.firstOrNull())
        return ScreenAiOutcome.Invalid(reply, proposal.problems, traceCtx.record(status, detail))
    }

    val canonicalLatest = screens.get(stored.id)?.let { it.draftJson ?: it.liveJson.orEmpty() }
        ?.let { ScreenJson.check(it).screen?.let(ScreenJson::encode) }
    if (canonicalLatest != canonicalInitial) {
        traceCtx.record(AiTraceStore.STATUS_FAILURE, "Screen changed while AI was working.")
        return ScreenAiOutcome.Failure(
            "The screen changed while AI was working. Nothing was saved; try again.",
            HttpStatusCode.Conflict,
        )
    }

    val outcome = applyScreenProposal(
        stored,
        canonicalInitial,
        reply,
        proposal,
        imageConfig,
        mediaStore,
        screens,
        publishing,
    )
    return traceAppliedOutcome(outcome, traceCtx, basePrompt, redactionToken)
}

private fun preTurnProblem(messages: List<AiChatMessage>): ScreenAiOutcome.Failure? = when {
    messages.isEmpty() -> ScreenAiOutcome.Failure("Message cannot be empty.", HttpStatusCode.BadRequest)
    hasInvalidImage(messages) -> ScreenAiOutcome.Failure(
        "Image must be PNG, JPEG, or WebP and at most 5 MB.",
        HttpStatusCode.BadRequest,
    )
    else -> null
}

private fun invalidInitialOutcome(stored: ScreenStore.StoredScreen): ScreenAiOutcome.Failure =
    if (ScreenJson.check(stored.draftJson ?: stored.liveJson.orEmpty()).screen == null) {
        ScreenAiOutcome.Failure(
            "Save a valid screen before asking AI to change it.",
            HttpStatusCode.UnprocessableEntity,
        )
    } else {
        ScreenAiOutcome.Failure(
            "The screen changed or has unsaved edits. Save or reload it before asking AI.",
            HttpStatusCode.Conflict,
        )
    }

private fun checkedInitialScreen(stored: ScreenStore.StoredScreen, expectedJson: String?): String? {
    val initialScreen = ScreenJson.check(stored.draftJson ?: stored.liveJson.orEmpty()).screen ?: return null
    val canonicalInitial = ScreenJson.encode(initialScreen)
    if (expectedJson != null) {
        val expected = ScreenJson.check(expectedJson).screen?.let(ScreenJson::encode)
        if (expected != canonicalInitial) return null
    }
    return canonicalInitial
}

private fun screenAiBasePrompt(
    initialScreen: ScreenDefinition,
    root: JsonObject,
    settings: SettingsStore,
    existingComponents: Map<String, io.composecast.protocol.ComponentDefinition>,
    allScreens: Map<String, String>,
    canCreateCustomComponents: Boolean,
    canGenerateImages: Boolean,
    canAskQuestions: Boolean,
): String {
    val brand = settings[SettingsStore.BRAND]?.let { Json.decodeFromString(BrandConfig.serializer(), it) }
    return ScreenAi.systemPrompt(
        title = initialScreen.title,
        components = root["components"] as? JsonArray ?: JsonArray(emptyList()),
        dataSourceNames = initialScreen.data.keys.sorted(),
        parameterNames = initialScreen.params.keys.sorted(),
        valueNames = initialScreen.values.keys.sorted(),
        pluralNames = initialScreen.plurals.keys.sorted(),
        customComponents = existingComponents,
        canCreateCustomComponents = canCreateCustomComponents,
        canGenerateImages = canGenerateImages,
        canAskQuestions = canAskQuestions,
        brandColorsJson = brandColors(brand),
    ) + screensPromptSection(allScreens, initialScreen.id, canAskQuestions)
}

private class TurnTraceContext(
    private val store: AiTraceStore?,
    private val appId: String,
    private val screenId: String,
    private val userId: Int,
    private val config: AiConfig,
    private val stats: AiCallStats,
) {
    fun record(status: String, detail: String? = null): Int? = store?.append(
        AiTraceStore.NewTrace(
            appId = appId,
            screenId = screenId,
            userId = userId,
            provider = config.provider,
            model = config.model,
            requestBytes = stats.requestBytes,
            messagesCount = stats.messagesCount,
            status = status,
            latencyMs = stats.latencyMs,
            detail = detail,
        ),
    )?.id
}

private fun traceAppliedOutcome(
    outcome: ScreenAiOutcome,
    traceCtx: TurnTraceContext,
    basePrompt: String,
    redactionToken: String?,
): ScreenAiOutcome = when (outcome) {
    is ScreenAiOutcome.Applied -> {
        val status = if (redactionToken != null) AiTraceStore.STATUS_REDACTED else AiTraceStore.STATUS_OK
        outcome.copy(systemPrompt = basePrompt, traceId = traceCtx.record(status, redactionToken))
    }
    is ScreenAiOutcome.Invalid ->
        outcome.copy(
            traceId = traceCtx.record(AiTraceStore.STATUS_INVALID, firstDetailLine(outcome.problems.firstOrNull())),
        )
    is ScreenAiOutcome.Failure -> {
        traceCtx.record(AiTraceStore.STATUS_FAILURE, summarizeFailureDetail(outcome.message))
        outcome
    }
    is ScreenAiOutcome.Question -> outcome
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
    val mediaStore = appContextOrNull?.media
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
