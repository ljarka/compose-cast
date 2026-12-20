package io.composecast.server.admin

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
import kotlinx.serialization.json.Json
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
    if (serverSettings?.let { AiConfig.from(it) } == null) return respondOutcome(ScreenAiOutcome.notConfigured)
    val req = try {
        LenientJson.decodeFromString(ScreenAiChatRequest.serializer(), receiveText())
    } catch (e: Exception) {
        return respondAiError("Invalid chat request: ${e.message}", HttpStatusCode.BadRequest)
    }
    respondOutcome(screenAiTurn(screens, settings, publishing, aiClient, req.messages, req.expectedJson))
}

private suspend fun ApplicationCall.respondOutcome(outcome: ScreenAiOutcome) = when (outcome) {
    is ScreenAiOutcome.Failure -> respondFailure(outcome)
    is ScreenAiOutcome.Invalid -> respondAiValidation(outcome.reply, outcome.problems)
    is ScreenAiOutcome.Question -> respondAiValidation(outcome.reply, emptyList())
    is ScreenAiOutcome.Applied -> respondText(
        buildJsonObject {
            put("reply", outcome.reply)
            put("json", outcome.savedJson)
            put("previousJson", outcome.previousJson)
            put("previousWasDraft", outcome.previousWasDraft)
            putJsonArray("createdComponents") { outcome.createdComponents.forEach { add(JsonPrimitive(it)) } }
            putJsonArray("createdImages") {
                outcome.createdImages.forEach { img ->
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
    when (val outcome = undoScreenAiChange(screens, publishing, req)) {
        is ScreenAiUndoOutcome.Failure -> respondFailure(outcome.failure)
        is ScreenAiUndoOutcome.Restored -> respondText(
            buildJsonObject {
                put("saved", true)
                put("json", outcome.json)
            }.toString(),
            ContentType.Application.Json,
        )
    }
}

/** A missing screen answers in plain text like the other screen pages; the rest as `{"error"}`. */
private suspend fun ApplicationCall.respondFailure(failure: ScreenAiOutcome.Failure) =
    if (failure.status == HttpStatusCode.NotFound) {
        respondText(failure.message, status = HttpStatusCode.NotFound)
    } else {
        respondAiError(failure.message, failure.status)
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
