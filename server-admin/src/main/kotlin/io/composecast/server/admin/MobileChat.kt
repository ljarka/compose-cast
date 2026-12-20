package io.composecast.server.admin

import io.composecast.protocol.Headers
import io.composecast.protocol.ScreenJson
import io.composecast.server.store.ScreenChatStore
import io.composecast.server.store.ScreenStore
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

// T-079: the phone chat's turns, undo and publish (routes in `MobileApi.kt`).

internal suspend fun ApplicationCall.chatTurn(deps: MobileAppApi) {
    val stored = deps.screens.get(screenId) ?: return noScreen()
    val request = decode(ChatRequest.serializer()) ?: return
    val image = chatImage(request.imageBase64, request.imageMime)?.getOrElse {
        return error(HttpStatusCode.BadRequest, "invalid_image", INVALID_IMAGE)
    }
    val message = request.message.trim().ifEmpty { if (image != null) IMAGE_ONLY_MESSAGE else "" }
    if (message.isEmpty()) return error(HttpStatusCode.BadRequest, "empty", "Message cannot be empty.")
    if (message.length > MAX_CHAT_MESSAGE) {
        return error(HttpStatusCode.BadRequest, "too_long", "A message may have at most $MAX_CHAT_MESSAGE characters.")
    }
    if (AiConfig.from(deps.serverSettings) == null) {
        return error(HttpStatusCode.BadRequest, "ai_not_configured", ScreenAiOutcome.notConfigured.message)
    }
    val user = adminUser
    val before = deps.chat.turns(stored.id, user.id)
    // T-083: only the newest image goes to the model (a vision request per image is costly).
    val history = modelHistory(before, image = {
        if (image ==
            null
        ) {
            deps.chat.image(stored.id, user.id, it.id)
        } else {
            null
        }
    })
    val outcome = screenAiTurn(
        deps.screens,
        deps.settings,
        deps.publishing,
        deps.aiClient,
        history + AiChatMessage("user", message, image?.base64(), image?.mime),
        expectedJson = null,
        canAskQuestions = true,
    )
    when (outcome) {
        // Nothing asked or saved: the phone keeps the text in the input field.
        is ScreenAiOutcome.Failure -> return error(outcome.status, failureCode(outcome.status), outcome.message)
        is ScreenAiOutcome.Question -> {
            deps.chat.append(stored.id, user.id, ROLE_USER, message, image = image)
            deps.chat.append(stored.id, user.id, ROLE_AGENT, outcome.reply)
            providerRedactionWarning(message, outcome.reply)?.let {
                deps.chat.append(stored.id, user.id, ROLE_EVENT, it)
            }
        }
        is ScreenAiOutcome.Invalid -> {
            deps.chat.append(stored.id, user.id, ROLE_USER, message, image = image)
            deps.chat.append(stored.id, user.id, ROLE_AGENT, outcome.reply, problems = jsonList(outcome.problems))
            providerRedactionWarning(message, outcome.reply)?.let {
                deps.chat.append(stored.id, user.id, ROLE_EVENT, it)
            }
        }
        is ScreenAiOutcome.Applied -> {
            deps.chat.append(stored.id, user.id, ROLE_USER, message, image = image)
            val agent = deps.chat.append(
                stored.id,
                user.id,
                ROLE_AGENT,
                outcome.reply,
                suggestions = jsonList(screenSuggestions(outcome.reply)),
                undo = Json.encodeToString(ScreenAiUndoRequest.serializer(), outcome.undo),
                screenJson = outcome.savedJson,
            )
            learnFromPreviousFailure(deps, before, outcome, agent.id)
            outcome.createdScreens.keys.forEach { id ->
                deps.chat.append(stored.id, user.id, ROLE_EVENT, "$EVENT_CREATED_SCREEN$id")
            }
        }
    }
    respondJson(chatState(deps, deps.screens.get(stored.id) ?: stored))
}

/**
 * T-080: this turn fixed the refused answer right before it, so the AI may have learnt a lesson; it
 * waits on this turn's card for the person's approval.
 */
private suspend fun ApplicationCall.learnFromPreviousFailure(
    deps: MobileAppApi,
    before: List<ScreenChatStore.Turn>,
    outcome: ScreenAiOutcome.Applied,
    turnId: Int,
) {
    val store = application.attributes.getOrNull(AiLessonStoreKey) ?: return
    val failed = before.lastOrNull()
        ?.takeIf { it.role == ROLE_AGENT && !it.undone && !it.problems.isNullOrBlank() } ?: return
    val config = AiConfig.from(deps.serverSettings) ?: return
    learnFromFix(
        store = store,
        aiClient = deps.aiClient,
        config = config,
        designerPrompt = outcome.systemPrompt,
        failedReply = failed.content,
        problems = list(failed.problems),
        fixedJson = outcome.savedJson,
        screenId = screenId,
        turnId = turnId,
        userId = adminUser.id,
    )
}

/** T-080 / T-092: Remember ([approve]) or Dismiss a server-wide AI lesson without an app slug. */
internal suspend fun ApplicationCall.decideServerLesson(approve: Boolean) {
    val store = application.attributes.getOrNull(AiLessonStoreKey)
    val lessonId = (this as io.ktor.server.routing.RoutingCall).pathParameters["lesson"]?.toIntOrNull()
    val lesson = lessonId?.let { store?.get(it) }
        ?.takeIf { it.userId == adminUser.id }
        ?: return error(HttpStatusCode.NotFound, "not_found", "No such lesson.")
    if (approve) store!!.approve(lesson.id, MAX_AI_LESSONS) else store!!.delete(lesson.id)
    respond(HttpStatusCode.NoContent)
}

/** T-080: Remember ([approve]) or Dismiss a lesson of this chat; only the person who chatted decides here. */
internal suspend fun ApplicationCall.decideLesson(deps: MobileAppApi, approve: Boolean) {
    val stored = deps.screens.get(screenId) ?: return noScreen()
    val store = application.attributes.getOrNull(AiLessonStoreKey)
    val lessonId = (this as io.ktor.server.routing.RoutingCall).pathParameters["lesson"]?.toIntOrNull()
    val lesson = lessonId?.let { store?.get(it) }
        ?.takeIf { it.screenId == stored.id && it.userId == adminUser.id }
        ?: return error(HttpStatusCode.NotFound, "not_found", "No such lesson.")
    if (approve) store!!.approve(lesson.id, MAX_AI_LESSONS) else store!!.delete(lesson.id)
    respondJson(chatState(deps, stored))
}

internal suspend fun ApplicationCall.undoTurn(deps: MobileAppApi) {
    val stored = deps.screens.get(screenId) ?: return noScreen()
    val turns = deps.chat.turns(stored.id, adminUser.id)
    val turn = undoableTurn(turns)
        ?: return error(HttpStatusCode.Conflict, "nothing_to_undo", "There is no AI change to undo.")
    val undoJson = turn.undo
    if (undoJson != null) {
        val req = Json.decodeFromString(ScreenAiUndoRequest.serializer(), undoJson)
        when (val outcome = undoScreenAiChange(deps.screens, deps.publishing, req)) {
            is ScreenAiUndoOutcome.Failure ->
                return error(outcome.failure.status, failureCode(outcome.failure.status), outcome.failure.message)
            is ScreenAiUndoOutcome.Restored -> {
                deps.chat.markUndone(turn.id)
                // T-082: its "created the empty screen" notes say the screen is gone again.
                turns.filter { it.id > turn.id && it.role == ROLE_EVENT && it.content.startsWith(EVENT_CREATED_SCREEN) }
                    .forEach { deps.chat.markUndone(it.id) }
            }
        }
    } else {
        deps.chat.markUndone(turn.id)
    }
    respondJson(chatState(deps, deps.screens.get(stored.id) ?: stored))
}

internal suspend fun ApplicationCall.publishDraft(deps: MobileAppApi) {
    val stored = deps.screens.get(screenId) ?: return noScreen()
    val draft = stored.draftJson
        ?: return error(HttpStatusCode.Conflict, "nothing_to_publish", "There is no draft to publish.")
    val screen = ScreenJson.check(draft).screen?.takeIf { it.id == stored.id }
        ?: return error(HttpStatusCode.UnprocessableEntity, "invalid", "The draft is not a valid screen.")
    val failure = publishOrProblem { deps.publishing.publish(stored.id, ScreenJson.encode(screen), adminUser.email) }
    if (failure != null) return error(HttpStatusCode.UnprocessableEntity, "publish_failed", failure)
    draftUndoHistory.clear(stored.id, deps.slug)
    deps.chat.append(stored.id, adminUser.id, ROLE_EVENT, EVENT_PUBLISHED)
    respondJson(chatState(deps, deps.screens.get(stored.id) ?: stored))
}

private const val ROLE_USER = "user"
private const val ROLE_AGENT = "agent"
private const val ROLE_EVENT = "event"
private const val EVENT_PUBLISHED = "published"

/** T-082: `created_screen:<id>`, an empty screen the AI created as a navigate target. */
private const val EVENT_CREATED_SCREEN = "created_screen:"

/**
 * The stored turns as the model's history: events, undone exchanges, and failed turns (with their
 * broken JSON and the user message before them) left out, newest [MAX_CHAT_HISTORY] kept, starting
 * with a user message. Exception: the **newest** turn, if it failed and was not undone, stays, with
 * the server's problems appended, so the next message (e.g. "Fix errors") can repair it. Without
 * this the model never learnt why its answer was refused and repeated the same error (owner,
 * 2026-12-17, screen `hive-mind`).
 */
internal fun modelHistory(
    turns: List<ScreenChatStore.Turn>,
    image: (ScreenChatStore.Turn) -> ScreenChatStore.Image? = { null },
): List<AiChatMessage> {
    val kept = mutableListOf<ScreenChatStore.Turn>()
    val newest = turns.lastOrNull()
    turns.forEach { turn ->
        val failed = !turn.problems.isNullOrBlank()
        when {
            turn.role == ROLE_AGENT && failed && !turn.undone && turn.id == newest?.id -> kept += turn
            turn.role == ROLE_AGENT && (turn.undone || failed) -> {
                if (kept.lastOrNull()?.role == ROLE_USER) kept.removeAt(kept.lastIndex)
            }
            turn.role == ROLE_USER || turn.role == ROLE_AGENT -> kept += turn
        }
    }
    // T-083: the newest image of the history travels with its message; older ones are only mentioned.
    val imageTurn = kept.lastOrNull { it.role == ROLE_USER && it.imageMime != null }
    val newestImage = imageTurn?.let(image)
    return kept.map { turn ->
        if (turn.role == ROLE_USER) {
            when {
                turn.imageMime == null -> AiChatMessage("user", turn.content)
                turn.id == imageTurn?.id && newestImage != null ->
                    AiChatMessage("user", turn.content, newestImage.base64(), newestImage.mime)
                else -> AiChatMessage("user", turn.content + "\n\n" + EARLIER_IMAGE_NOTE)
            }
        } else {
            val problems = list(turn.problems)
            val content = if (problems.isEmpty()) {
                turn.content
            } else {
                turn.content + "\n\n[compose-cast server: this answer was rejected, nothing was saved. Problems:\n- " +
                    problems.joinToString("\n- ") + "]"
            }
            AiChatMessage("assistant", content)
        }
    }
        .takeLast(MAX_CHAT_HISTORY)
        .dropWhile { it.role != "user" }
}

/**
 * The newest AI turn that can be undone: either an un-dismissed failed turn (dismissing it without
 * touching the draft) or the latest saved draft change (not undone, nothing published since).
 */
private fun undoableTurn(turns: List<ScreenChatStore.Turn>): ScreenChatStore.Turn? {
    val last = turns.lastOrNull {
        it.undo != null ||
            (it.role == ROLE_AGENT && !it.problems.isNullOrBlank() && !it.undone) ||
            (it.role == ROLE_EVENT && it.content == EVENT_PUBLISHED)
    }
    return last?.takeIf { !it.undone && (it.undo != null || !it.problems.isNullOrBlank()) }
}

/**
 * The whole conversation of the signed-in user about [stored], with A2UI controls per agent turn and
 * a draft preview id (`__preview-…`, ADR 0027/0030) for the app's `ComposeCastScreen`.
 */
internal fun ApplicationCall.chatState(deps: MobileAppApi, stored: ScreenStore.StoredScreen): JsonObject {
    val user = adminUser
    val turns = deps.chat.turns(stored.id, user.id)
    val turnIds = turns.map { it.id }.toSet()
    val lessons = application.attributes.getOrNull(AiLessonStoreKey)?.list().orEmpty()
        .filter { it.userId == user.id && it.screenId == stored.id && it.turnId in turnIds }
        .associateBy { it.turnId }
    val undoable = undoableTurn(turns)
    val lastTurn = turns.lastOrNull()
    val lastAgent = turns.lastOrNull { it.role == ROLE_AGENT }
    val json = stored.draftJson ?: stored.liveJson.orEmpty()
    val (previewId, previewError) = ScreenJson.check(json).screen?.let { screen ->
        try {
            deps.publishing.preview(ScreenJson.encode(screen), user.previewOwner) to null
        } catch (e: PublishException) {
            null to "No preview: ${e.message}"
        }
    } ?: (null to "The screen is not valid.")
    return buildJsonObject {
        put("screenId", stored.id)
        put("title", screenTitle(stored))
        put("status", screenStatus(stored))
        put("previewId", previewId)
        put("previewError", previewError)
        putJsonArray("turns") {
            turns.forEach { turn ->
                val current = turn.id == undoable?.id
                add(
                    turnJson(
                        turn,
                        if (turn.role != ROLE_AGENT) {
                            emptyList() // user messages and events: drawn by the app itself
                        } else {
                            ChatA2ui.surface(
                                ChatA2ui.AgentTurn(
                                    turnId = turn.id,
                                    screenId = stored.id,
                                    text = displayText(turn),
                                    problems = list(turn.problems),
                                    undone = turn.undone,
                                    hasPreview = turn.screenJson != null,
                                    suggestions = if (turn.id == lastAgent?.id) list(turn.suggestions) else emptyList(),
                                    questions = if (
                                        turn.id == lastTurn?.id && turn.screenJson == null && turn.problems == null
                                    ) {
                                        clarifyingQuestions(turn.content)
                                    } else {
                                        emptyList()
                                    },
                                    canUndo = current,
                                    // Only the newest turn: older failures were answered already.
                                    canFix = turn.id == lastTurn?.id && !turn.undone && turn.problems != null,
                                    canPublish = current && turn.undo != null && stored.draftJson != null,
                                    lesson = lessons[turn.id]?.let {
                                        ChatA2ui.Lesson(it.id, it.text, it.protocolSuggestion, it.approved)
                                    },
                                ),
                            )
                        },
                    ),
                )
            }
        }
    }
}

private fun turnJson(turn: ScreenChatStore.Turn, controls: List<JsonObject>) = buildJsonObject {
    put("id", turn.id)
    put("role", turn.role)
    put("text", displayText(turn))
    putJsonArray("problems") { list(turn.problems).forEach { add(JsonPrimitive(it)) } }
    put("undone", turn.undone)
    // The app fetches it from `…/turns/{id}/document`: each AI turn shows its own version (owner 2026-12-12).
    put("hasPreview", turn.screenJson != null)
    // T-083: the app fetches it from `…/turns/{id}/image` for the user's bubble.
    put("hasImage", turn.imageMime != null)
    put("createdAt", turn.createdAt.toString())
    put("a2ui", ChatA2ui.array(controls))
}

private val FENCED_JSON = Regex("```(?:json)?\\s*\\n[\\s\\S]*?```", RegexOption.IGNORE_CASE)

private val PROVIDER_REDACTION_TOKENS = listOf(
    "[PERSON_NAME]",
    "[EMAIL_ADDRESS]",
    "[EMAIL]",
    "[PHONE_NUMBER]",
    "[PHONE]",
    "[ADDRESS]",
    "[REDACTED]",
)

/**
 * Detects when an AI gateway (such as OpenRouter's Sensitive Info / Presidio PII guardrail) likely
 * replaced the user's message with a redaction placeholder before the model saw it: the model's
 * prose quotes a known redaction token that never appeared in what the user sent.
 */
internal fun providerRedactionWarning(userMessage: String, reply: String): String? {
    val prose = FENCED_JSON.replace(reply, "")
    val token = PROVIDER_REDACTION_TOKENS.firstOrNull { it in prose && it !in userMessage } ?: return null
    return "Your AI provider may have redacted your message as $token before the model saw it " +
        "(for example OpenRouter Sensitive Info / PII guardrails). " +
        "Disable PII redaction for this API key or rephrase your message."
}

/** What the chat shows: the model's prose without its fenced JSON (like `screen-ai.js`). */
private fun displayText(turn: ScreenChatStore.Turn): String = when (turn.role) {
    ROLE_AGENT -> FENCED_JSON.replace(turn.content, "").trim().ifEmpty {
        when {
            turn.problems != null -> "Nothing was saved."
            turn.screenJson == null && clarifyingQuestions(turn.content).isNotEmpty() ->
                "A few quick questions before I design the screen:"
            else -> "Screen draft updated."
        }
    }
    ROLE_EVENT -> when {
        turn.content == EVENT_PUBLISHED -> "Published: apps get this version from their next request."
        turn.content.startsWith(EVENT_CREATED_SCREEN) && turn.undone ->
            "Undone: the empty screen “" +
                turn.content.removePrefix(EVENT_CREATED_SCREEN) + "” was removed."
        turn.content.startsWith(EVENT_CREATED_SCREEN) ->
            "Created the empty screen “" +
                turn.content.removePrefix(EVENT_CREATED_SCREEN) +
                "”. Design it in its own chat (screen list), then publish both."
        else -> turn.content
    }
    else -> turn.content
}

private fun jsonList(items: List<String>): String? =
    items.takeIf { it.isNotEmpty() }?.let { buildJsonArray { it.forEach { s -> add(JsonPrimitive(s)) } }.toString() }

private fun list(json: String?): List<String> = json?.let {
    runCatching { Json.parseToJsonElement(it).jsonArray.mapNotNull { e -> (e as? JsonPrimitive)?.content } }.getOrNull()
}.orEmpty()

private fun failureCode(status: HttpStatusCode) = when (status) {
    HttpStatusCode.NotFound -> "not_found"
    HttpStatusCode.Conflict -> "conflict"
    HttpStatusCode.BadGateway -> "ai_failed"
    HttpStatusCode.UnprocessableEntity -> "invalid"
    else -> "bad_request"
}

/**
 * The Remote Compose document of the screen as turn `{turn}` saved it (T-079): its preview in the
 * chat, rendered like for an app (live brand, real data) by [ScreenPublishing.document]; nothing saved.
 */
internal suspend fun ApplicationCall.turnDocument(deps: MobileAppApi) {
    val turnId = (this as io.ktor.server.routing.RoutingCall).pathParameters["turn"]?.toIntOrNull()
        ?: return error(HttpStatusCode.NotFound, "not_found", "No such turn.")
    val json = deps.chat.turn(screenId, adminUser.id, turnId)?.screenJson
        ?: return error(HttpStatusCode.NotFound, "not_found", "This turn has no screen.")
    val clientImages = request.headers[Headers.CLIENT_IMAGES] == "1"
    val bytes = try {
        withContext(Dispatchers.IO) { deps.publishing.document(json, clientImages = clientImages) }
    } catch (e: PublishException) {
        return error(HttpStatusCode.UnprocessableEntity, "invalid", "No preview: ${e.message}")
    }
    respondBytes(bytes, io.ktor.http.ContentType.Application.OctetStream)
}
