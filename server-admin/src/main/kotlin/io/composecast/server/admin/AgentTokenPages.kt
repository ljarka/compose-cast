package io.composecast.server.admin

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
 * `/admin/tokens` (T-084): every editor or admin manages their own agent tokens — create one (shown
 * once, with the `claude mcp add` command), see when each was last used, revoke it.
 */
internal fun Route.agentTokenPages(tokens: AgentTokens) {
    route("/tokens") {
        get {
            if (!call.adminUser.role.canEdit) return@get call.respond(HttpStatusCode.Forbidden)
            val notice = if ("revoked" in call.request.queryParameters) "Token revoked." else ""
            call.tokensPage(tokens, notice = notice)
        }
        post {
            val form = call.receiveParameters()
            val name = form["name"].orEmpty()
            val role = Role.of(form["role"].orEmpty())
            val validity = form["validity"].orEmpty()
            val created = try {
                requireNotNull(role) { "Choose a role." }
                require(validity in AgentTokens.VALIDITY) { "Choose how long the token is valid." }
                tokens.create(call.adminUser, name, role, AgentTokens.VALIDITY.getValue(validity))
            } catch (e: IllegalArgumentException) {
                call.response.status(HttpStatusCode.UnprocessableEntity)
                return@post call.tokensPage(tokens, error = e.message.orEmpty(), newName = name)
            }
            // Shown on this response only: the token is not stored and cannot be shown again.
            call.tokensPage(tokens, created = created)
        }
        post("/{id}/revoke") {
            val id = call.parameters["id"].orEmpty()
            if (!tokens.revoke(call.adminUser, id)) return@post call.respond(HttpStatusCode.NotFound)
            call.seeOther("/admin/tokens?revoked")
        }
    }
}

private suspend fun ApplicationCall.tokensPage(
    tokens: AgentTokens,
    notice: String = "",
    error: String = "",
    newName: String = "",
    created: AgentTokens.Created? = null,
) {
    val user = adminUser
    val endpoint = (publicServerUrl() ?: "https://<your server>") + MCP_PATH
    respondTemplate(
        "admin/tokens.ftl",
        page("Agent tokens") + mapOf(
            "tokens" to tokens.list(user).map { t ->
                mapOf(
                    "id" to t.id,
                    "name" to t.name,
                    "role" to t.role,
                    "prefix" to t.prefix,
                    *timeFields("createdAt", t.createdAt).toTypedArray(),
                    *timeFields("expiresAt", t.expiresAt).toTypedArray(),
                    *timeFields("lastUsedAt", t.lastUsedAt).toTypedArray(),
                )
            },
            "roles" to Role.entries.filter { it <= user.role }.map { it.id },
            "defaultRole" to Role.EDITOR.coerceAtMost(user.role).id,
            "validities" to AgentTokens.VALIDITY.keys.toList(),
            "endpoint" to endpoint,
            "notice" to notice,
            "error" to error,
            "newName" to newName,
            "createdToken" to (created?.token ?: ""),
            "createdName" to (created?.info?.name ?: ""),
            "command" to (
                created?.let {
                    "claude mcp add --transport http composecast $endpoint " +
                        "--header \"Authorization: Bearer ${it.token}\""
                } ?: ""
                ),
        ),
    )
}

/** Where the MCP endpoint is mounted (inside `/admin`). */
internal const val MCP_PATH = "/admin/api/mcp"
