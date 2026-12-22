package io.composecast.server.admin

import io.composecast.server.store.AppStore
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * Live links (T-097, ADR 0065): an address `/{alias}` whose app a server admin can change at any
 * time; apps connected to it switch at once. Listed on the Apps page, also set by MCP `set_app_alias`.
 */

/** Points [alias] at [app] ([screen] blank = its home screen) and tells open apps; a problem or null. */
internal fun setLiveLink(
    alias: String,
    app: String,
    screen: String?,
    by: String,
    stores: AdminStores,
    publishing: AppPublishing,
): String? {
    val screenId = screen?.trim()?.takeIf { it.isNotEmpty() }
    if (stores.apps.get(app) == null) return "Unknown app '$app'."
    if (screenId != null && stores.screens.forApp(app).get(screenId)?.liveJson == null) {
        return "App '$app' has no published screen '$screenId'."
    }
    try {
        stores.apps.setAlias(alias, app, screenId, by)
    } catch (e: IllegalArgumentException) {
        return e.message
    }
    publishing.onAliasesChanged()
    return null
}

/**
 * `POST /admin/live-links` (create or change), `POST /admin/live-links/{alias}/delete` and
 * `POST /admin/live-links/password` (the server password, blank = none); server admins only.
 */
internal fun Route.liveLinkRoutes(stores: AdminStores, publishing: AppPublishing, showProblem: LiveLinkProblem) {
    route("/live-links") {
        post {
            if (call.adminUser.role != Role.ADMIN) return@post call.respond(HttpStatusCode.Forbidden)
            val form = call.receiveParameters()
            val alias = form["alias"].orEmpty().trim().lowercase()
            val problem =
                setLiveLink(alias, form["app"].orEmpty(), form["screen"], call.adminUser.email, stores, publishing)
            if (problem != null) return@post showProblem(call, problem)
            call.seeOther("/admin/apps?linkSaved#live-links")
        }
        post("/password") {
            if (call.adminUser.role != Role.ADMIN) return@post call.respond(HttpStatusCode.Forbidden)
            val password = call.receiveParameters()["password"].orEmpty()
            val serverPassword = ServerPassword(stores.serverSettings)
            if (password.isEmpty()) {
                serverPassword.clear()
                return@post call.seeOther("/admin/apps?playOpen#live-links")
            }
            val problem = withContext(Dispatchers.Default) {
                runCatching { serverPassword.set(password) }.exceptionOrNull()
            }
            if (problem is IllegalArgumentException) return@post showProblem(call, problem.message.orEmpty())
            problem?.let { throw it }
            call.seeOther("/admin/apps?playLocked#live-links")
        }
        post("/{alias}/delete") {
            if (call.adminUser.role != Role.ADMIN) return@post call.respond(HttpStatusCode.Forbidden)
            if (!stores.apps.deleteAlias(call.parameters["alias"].orEmpty())) {
                return@post call.respond(HttpStatusCode.NotFound)
            }
            publishing.onAliasesChanged()
            call.seeOther("/admin/apps?linkDeleted#live-links")
        }
    }
}

/** Shows the Apps page again with a problem (422). */
internal typealias LiveLinkProblem = suspend (ApplicationCall, String) -> Unit

/** The live links for `apps.ftl`. */
internal fun liveLinkRows(apps: AppStore, serverUrl: String): List<Map<String, Any>> = apps.aliases().map {
    mapOf(
        "alias" to it.alias,
        "app" to it.app,
        "screen" to it.screen.orEmpty(),
        "publicUrl" to "$serverUrl/${it.alias}",
        "connectUrl" to "$serverUrl/${it.alias}/connect",
        "playUrl" to "$serverUrl/${it.alias}/play",
        "qrSvg" to QrCode.svg("$serverUrl/${it.alias}/connect"),
    )
}
