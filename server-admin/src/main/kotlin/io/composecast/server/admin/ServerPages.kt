package io.composecast.server.admin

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
 * Server-wide settings (`/admin/server`, T-091, ADR 0062 §3): `admin.debugMode` (server admins).
 * The AI providers and AI lessons live on `/admin/agents` (owner 2026-12-20).
 */
internal fun Route.serverPages(serverSettings: ServerSettingsStore) {
    route("/server") {
        get {
            val notice = SERVER_NOTICES.entries.firstOrNull { it.key in call.request.queryParameters }?.value.orEmpty()
            call.serverPage(serverSettings, notice = notice)
        }
        post("/debug") {
            if (call.adminUser.role != Role.ADMIN) return@post call.respond(HttpStatusCode.Forbidden)
            val enabled = call.receiveParameters()["debugMode"] == "on"
            serverSettings[AppKeys.DEBUG_MODE] = if (enabled) "true" else ""
            call.seeOther("/admin/server?debugSaved#developer")
        }
    }
}

private suspend fun ApplicationCall.serverPage(serverSettings: ServerSettingsStore, notice: String = "") {
    respondTemplate(
        "admin/server.ftl",
        page("Server settings") + mapOf(
            "isAdmin" to (adminUser.role == Role.ADMIN),
            "notice" to notice,
            "debugEnabled" to (serverSettings[AppKeys.DEBUG_MODE] == "true"),
        ),
    )
}

private val SERVER_NOTICES = mapOf(
    "debugSaved" to "Developer settings saved.",
)
