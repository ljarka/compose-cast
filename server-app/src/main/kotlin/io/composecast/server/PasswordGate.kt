package io.composecast.server

import io.composecast.protocol.ErrorResponse
import io.composecast.protocol.Headers
import io.composecast.server.admin.ServerPassword
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.createRouteScopedPlugin
import io.ktor.server.application.install
import io.ktor.server.plugins.origin
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.RouteSelector
import io.ktor.server.routing.RouteSelectorEvaluation
import io.ktor.server.routing.RoutingResolveContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URLDecoder

/*
 * T-101 (ADR 0069): while the server has a password, every app route built inside [passwordProtected]
 * answers 401 without it. A client sends the password ([Headers.PASSWORD]) or, in a browser, the pass
 * that `/play` got for it: a header, or for WebSockets (no headers there) the query parameter.
 */

internal const val PASS_HEADER = "X-Composecast-Pass"
internal const val PASS_QUERY = "composecast_pass"

internal fun Route.passwordProtected(password: ServerPassword?, build: Route.() -> Unit) {
    if (password == null) return build()
    val child = createChild(PasswordSelector())
    child.install(RequirePassword) { this.password = password }
    child.build()
}

/** A class, not an object: equal selectors would share one child route and install the plugin twice. */
private class PasswordSelector : RouteSelector() {
    override suspend fun evaluate(context: RoutingResolveContext, segmentIndex: Int) =
        RouteSelectorEvaluation.Transparent

    override fun toString() = "(server password)"
}

private class RequirePasswordConfig {
    lateinit var password: ServerPassword
}

private val RequirePassword = createRouteScopedPlugin("RequireServerPassword", ::RequirePasswordConfig) {
    val password = pluginConfig.password
    onCall { call ->
        when (withContext(Dispatchers.IO) { password.check(call) }) {
            ServerPassword.Result.Open, is ServerPassword.Result.Pass -> Unit
            ServerPassword.Result.Wrong ->
                call.respond(
                    HttpStatusCode.Unauthorized,
                    ErrorResponse("password_required", "Server password required"),
                )
            ServerPassword.Result.Limited ->
                call.respond(HttpStatusCode.TooManyRequests, ErrorResponse("too_many_attempts", "Try again later"))
        }
    }
}

private fun ServerPassword.check(call: ApplicationCall): ServerPassword.Result {
    if (accepts(call.request.headers[PASS_HEADER] ?: call.request.queryParameters[PASS_QUERY])) {
        return ServerPassword.Result.Open
    }
    val typed = call.request.headers[Headers.PASSWORD]
        ?.let { runCatching { URLDecoder.decode(it, Charsets.UTF_8) }.getOrNull() }
        ?: return ServerPassword.Result.Wrong
    return unlock(typed, call.request.origin.remoteAddress, call.request.headers[HttpHeaders.XForwardedFor])
}
