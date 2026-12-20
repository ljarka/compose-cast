package io.composecast.server.admin

import io.composecast.server.mcp.AgentCaller
import io.composecast.server.mcp.McpSession
import io.composecast.server.mcp.ScreenAuthoring
import io.composecast.server.store.AgentTokenStore
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.plugins.origin
import io.ktor.server.response.respondText
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.HexFormat

/**
 * Personal agent tokens (T-084, ADR 0060): an account creates bearer tokens for its own AI agents
 * (MCP clients). The token is shown once; the database keeps its SHA-256 only. A token acts as its
 * account with at most the role it was given, never more than the account's role today.
 */
class AgentTokens(private val store: AgentTokenStore, private val auth: AdminAuth) {
    /** A new token: [token] is shown to the person once and never stored. */
    data class Created(val token: String, val info: AgentTokenStore.Token)

    /** Who a token acts as: its account, the effective role and the token's name. */
    data class Identity(val user: AdminUser, val role: Role, val name: String) {
        /** For history ("published by"), e.g. `agent:claude (dev@example.com)`. */
        val label: String get() = "agent:$name (${user.email})"
    }

    private val random = SecureRandom()

    /** Creates a token of [user] named [name] with [role] (at most [user.role]). */
    fun create(user: AdminUser, name: String, role: Role, validFor: Duration?): Created {
        val trimmed = name.trim()
        require(NAME.matches(trimmed)) { "Name: 1–64 letters, digits, spaces, dots, dashes or underscores." }
        require(role <= user.role) { "A token cannot have a higher role than your own (${user.role.id})." }
        require(store.list(user.id).none { it.name == trimmed }) { "You already have a token named '$trimmed'." }
        val token =
            PREFIX + ByteArray(32).also(random::nextBytes).let(Base64.getUrlEncoder().withoutPadding()::encodeToString)
        val info = store.create(
            id = hash(token),
            userId = user.id,
            name = trimmed,
            role = role.id,
            prefix = token.take(DISPLAY_PREFIX),
            expiresAt = validFor?.let { Instant.now().plus(it) },
        )
        return Created(token, info)
    }

    fun list(user: AdminUser): List<AgentTokenStore.Token> = store.list(user.id)

    fun revoke(user: AdminUser, id: String): Boolean = store.revoke(user.id, id)

    /**
     * The identity of a valid [token], or null (unknown, expired, revoked, account gone).
     * [Identity.role] is the token's own cap; per-app access is further bounded by the account's
     * effective role on each app (`min(token.role, effectiveAppRole(user, app))`).
     */
    fun identity(token: String): Identity? {
        if (!token.startsWith(PREFIX) || token.length > MAX_TOKEN_LENGTH) return null
        val stored = store.use(hash(token)) ?: return null
        val user = auth.findUser(stored.userId) ?: return null
        val role = Role.of(stored.role) ?: return null
        return Identity(user, role, stored.name)
    }

    private fun hash(token: String): String =
        HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.toByteArray()))

    companion object {
        /** Tells agent tokens from session tokens at a glance (and in secret scanners). */
        const val PREFIX = "cca_"
        private const val DISPLAY_PREFIX = 12
        private const val MAX_TOKEN_LENGTH = 128
        private val NAME = Regex("[\\p{L}\\p{N} ._-]{1,64}")

        /** Choices for a new token's lifetime; null = never expires. */
        val VALIDITY: Map<String, Duration?> = linkedMapOf(
            "30" to Duration.ofDays(30),
            "90" to Duration.ofDays(90),
            "365" to Duration.ofDays(365),
            "never" to null,
        )
    }
}

/**
 * Resolves the call's `Authorization: Bearer cca_…` agent token for the MCP endpoint, or answers
 * the call itself and returns null: 403 without HTTPS (as the panel login), 429 after too many bad
 * tokens from one address (the login limiter), 401 for a missing or invalid token.
 */
internal suspend fun ApplicationCall.agentSession(
    tokens: AgentTokens,
    apps: io.composecast.server.store.AppStore,
    rateLimiter: LoginRateLimiter,
    allowHttp: Boolean,
    authoring: (AgentTokens.Identity) -> ScreenAuthoring,
): McpSession? {
    insecureTransportError(allowHttp)?.let {
        respondText(it, status = HttpStatusCode.Forbidden)
        return null
    }
    val clientIp = rateLimiter.clientKey(request.origin.remoteAddress, request.headers["X-Forwarded-For"])
    if (rateLimiter.isLimited(clientIp)) {
        respondText("Too many invalid tokens. Try again later.", status = HttpStatusCode.TooManyRequests)
        return null
    }
    val token = request.headers[HttpHeaders.Authorization]
        ?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }
        ?.substring("Bearer ".length)?.trim()
    val identity = token?.let(tokens::identity)
    if (identity == null) {
        if (token != null) rateLimiter.recordFailure(clientIp)
        response.headers.append(HttpHeaders.WWWAuthenticate, "Bearer realm=\"compose-cast\"")
        respondText(
            "Needs an agent token: create one in the admin panel → Agents → Agent tokens.",
            status = HttpStatusCode.Unauthorized,
        )
        return null
    }
    return McpSession(
        authoring(identity),
        AgentCaller(
            identity.label,
            canEdit = identity.role.canEdit && canEditAnyApp(identity.user, apps),
            isServerAdmin = identity.role == Role.ADMIN && identity.user.role == Role.ADMIN,
        ),
    )
}
