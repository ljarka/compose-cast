package io.composecast.server.mcp

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.Hook
import io.ktor.server.application.call
import io.ktor.server.application.createRouteScopedPlugin
import io.ktor.server.response.ApplicationSendPipeline
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.modelcontextprotocol.kotlin.sdk.server.StreamableHttpServerTransport
import io.modelcontextprotocol.kotlin.sdk.types.JSONRPCMessage
import io.modelcontextprotocol.kotlin.sdk.types.McpJson
import kotlinx.serialization.builtins.ListSerializer

/**
 * Mounts the MCP endpoint at [path] (T-084): **stateless** Streamable HTTP with JSON responses, so
 * every POST carries its own bearer token and no server state outlives the request. [authenticate]
 * resolves the call's agent token, or answers the call itself (401/403) and returns null.
 *
 * The SDK's own `Application.mcpStatelessStreamableHttp` cannot be used: it mounts on the whole
 * application and installs its JSON there (ADR 0060). This is the same code on a route: the SDK's
 * transport, with its JSON-RPC answers serialized by [McpJsonResponses] (not the host's JSON).
 */
fun Route.mcpEndpoint(path: String, version: String = "dev", authenticate: suspend (ApplicationCall) -> McpSession?) =
    route(path) {
        install(McpJsonResponses)
        post {
            val session = authenticate(call) ?: return@post
            val server = ComposeCastMcp.server(session.authoring, session.caller, version)
            val transport = StreamableHttpServerTransport(
                StreamableHttpServerTransport.Configuration(
                    enableJsonResponse = true,
                    maxRequestBodySize = MAX_REQUEST_BYTES,
                ),
            ).also { it.setSessionIdGenerator(null) }
            val serverSession = server.createSession(transport)
            try {
                transport.handleRequest(null, call)
            } finally {
                serverSession.close() // one request per session: nothing accumulates
            }
        }
        // Stateless: no SSE stream to open and no session to end.
        get { call.methodNotAllowed() }
        delete { call.methodNotAllowed() }
    }

/** Room for the largest file of `add_media`: 5 MB, a third more in base64. The SDK's own limit is 4 MB. */
private const val MAX_REQUEST_BYTES = 8L * 1024 * 1024

private suspend fun ApplicationCall.methodNotAllowed() {
    response.header(HttpHeaders.Allow, "POST")
    respond(HttpStatusCode.MethodNotAllowed)
}

/**
 * The transport answers with `call.respond(JSONRPCMessage)` (or a list of them), which needs
 * `McpJson` (no explicit nulls, defaults such as `"jsonrpc":"2.0"` encoded). The host has its own
 * `ContentNegotiation`, and Ktor allows a route-scoped plugin on the application or a route, not
 * both. So this route turns those answers into JSON text in the send pipeline's `Before` phase:
 * `ContentNegotiation` runs later (`Transform`) and leaves finished content alone.
 */
private val McpJsonResponses = createRouteScopedPlugin("McpJsonResponses") {
    on(BeforeSend) { body ->
        when {
            body is JSONRPCMessage -> json(McpJson.encodeToString(JSONRPCMessage.serializer(), body))
            body is List<*> && body.isNotEmpty() && body.all { it is JSONRPCMessage } ->
                @Suppress("UNCHECKED_CAST")
                json(McpJson.encodeToString(ListSerializer(JSONRPCMessage.serializer()), body as List<JSONRPCMessage>))
            else -> null
        }
    }
}

private fun json(text: String) = TextContent(text, ContentType.Application.Json)

/** The send pipeline's first phase; the handler's non-null result replaces the response body. */
private object BeforeSend : Hook<(Any) -> Any?> {
    override fun install(pipeline: ApplicationCallPipeline, handler: (Any) -> Any?) {
        pipeline.sendPipeline.intercept(ApplicationSendPipeline.Before) { body ->
            handler(body)?.let { proceedWith(it) }
        }
    }
}
