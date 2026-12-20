package io.composecast.server.admin

import io.composecast.server.store.AiLessonStore
import io.composecast.server.store.AppStore
import io.composecast.server.store.ServerSettingsStore
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.freemarker.respondTemplate
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route

/**
 * Server-wide settings & AI (`/admin/server`, T-091, ADR 0062 §3):
 * AI assistant + image generation providers (server admins), AI lessons (`ai_lessons`, editors of
 * any app + admins), and `admin.debugMode` (server admins). Shared across all apps.
 */
internal fun Route.serverPages(serverSettings: ServerSettingsStore, apps: AppStore, lessons: AiLessonStore?) {
    route("/server") {
        get {
            val notice = SERVER_NOTICES.entries.firstOrNull { it.key in call.request.queryParameters }?.value.orEmpty()
            call.serverPage(serverSettings, apps, AiForm.current(serverSettings), notice = notice)
        }
        post("/ai") {
            if (call.adminUser.role != Role.ADMIN) return@post call.respond(HttpStatusCode.Forbidden)
            val (form, problems) = AiForm.receive(
                call.receiveParameters().entries().associate { (k, v) ->
                    k to v.firstOrNull().orEmpty().trim()
                },
            )
            if (problems.isNotEmpty()) {
                call.response.status(HttpStatusCode.UnprocessableEntity)
                return@post call.serverPage(serverSettings, apps, form, aiProblems = problems)
            }
            form.save(serverSettings)
            call.seeOther("/admin/server?saved#ai")
        }
        post("/debug") {
            if (call.adminUser.role != Role.ADMIN) return@post call.respond(HttpStatusCode.Forbidden)
            val enabled = call.receiveParameters()["debugMode"] == "on"
            serverSettings[AppKeys.DEBUG_MODE] = if (enabled) "true" else ""
            call.seeOther("/admin/server?debugSaved#developer")
        }
        lessons?.let { store ->
            post("/lessons/{lesson}/{decision}") {
                if (!canEditAnyApp(call.adminUser, apps)) return@post call.respond(HttpStatusCode.Forbidden)
                val id = call.parameters["lesson"]?.toIntOrNull()
                    ?: return@post call.respond(HttpStatusCode.NotFound)
                when (call.parameters["decision"]) {
                    "approve" -> store.approve(id, MAX_AI_LESSONS).first
                        ?: return@post call.respond(HttpStatusCode.NotFound)
                    "delete" -> if (!store.delete(id)) return@post call.respond(HttpStatusCode.NotFound)
                    else -> return@post call.respond(HttpStatusCode.NotFound)
                }
                call.seeOther("/admin/server#lessons")
            }
        }
    }
}

private suspend fun ApplicationCall.serverPage(
    serverSettings: ServerSettingsStore,
    apps: AppStore,
    ai: AiForm,
    notice: String = "",
    aiProblems: List<String> = emptyList(),
) {
    val user = adminUser
    val lessons = application.attributes.getOrNull(AiLessonStoreKey)
    respondTemplate(
        "admin/server.ftl",
        page("Server settings") + mapOf(
            "isAdmin" to (user.role == Role.ADMIN),
            "canManageLessons" to canEditAnyApp(user, apps),
            "notice" to notice,
            "aiProblems" to aiProblems,
            "aiProvider" to ai.provider,
            "aiBaseUrl" to ai.baseUrl,
            "aiModel" to ai.model,
            "hasAiApiKey" to !serverSettings[AppKeys.AI_API_KEY].isNullOrEmpty(),
            "aiImageProvider" to ai.imageProvider,
            "aiImageBaseUrl" to ai.imageBaseUrl,
            "aiImageModel" to ai.imageModel,
            "hasAiImageApiKey" to !serverSettings[AppKeys.AI_IMAGE_API_KEY].isNullOrEmpty(),
            "hasLessons" to (lessons != null),
            "lessons" to lessons?.list().orEmpty().map(::lessonRow),
            "maxLessons" to MAX_AI_LESSONS,
            "debugEnabled" to (serverSettings[AppKeys.DEBUG_MODE] == "true"),
        ),
    )
}

private val SERVER_NOTICES = mapOf(
    "saved" to "AI settings saved.",
    "debugSaved" to "Developer settings saved.",
)
