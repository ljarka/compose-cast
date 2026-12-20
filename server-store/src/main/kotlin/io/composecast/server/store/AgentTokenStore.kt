package io.composecast.server.store

import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.time.Clock
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * Personal agent tokens (T-084, per app since T-089): what an account's AI agents (MCP clients)
 * sign in with. Stores what it is given: the token's hash as id (made by `server-admin`), a
 * display prefix, the role as text, and the app it is bound to.
 */
class AgentTokenStore(
    private val database: StoreDatabase,
    private val clock: Clock = Clock.systemUTC(),
    val appId: String = AppSlug.DEFAULT,
) {
    /** Returns a view of this store scoped to [slug]. */
    fun forApp(slug: String): AgentTokenStore = AgentTokenStore(database, clock, slug)

    data class Token(
        /** SHA-256 of the token (hex); never the token itself. */
        val id: String,
        val userId: Int,
        val name: String,
        val role: String,
        val prefix: String,
        val createdAt: Instant,
        val expiresAt: Instant?,
        val lastUsedAt: Instant?,
        val appId: String = AppSlug.DEFAULT,
    )

    fun create(id: String, userId: Int, name: String, role: String, prefix: String, expiresAt: Instant?): Token {
        val now = now()
        val exp = expiresAt?.truncatedTo(ChronoUnit.SECONDS)
        database.tx {
            AgentTokens.insert {
                it[AgentTokens.id] = id
                it[AgentTokens.appId] = this@AgentTokenStore.appId
                it[AgentTokens.userId] = userId
                it[AgentTokens.name] = name
                it[AgentTokens.role] = role
                it[AgentTokens.prefix] = prefix
                it[AgentTokens.createdAt] = now.toString()
                it[AgentTokens.expiresAt] = exp?.toString()
            }
        }
        return Token(id, userId, name, role, prefix, now, exp, null, appId)
    }

    /** The tokens of [userId] for [appId], newest first. */
    fun list(userId: Int): List<Token> = database.tx {
        AgentTokens.selectAll()
            .where { (AgentTokens.appId eq appId) and (AgentTokens.userId eq userId) }
            .orderBy(AgentTokens.createdAt to SortOrder.DESC)
            .map(::token)
    }

    /** All tokens of [userId] across the server (T-092: shared server-wide MCP tokens), newest first. */
    fun listAll(userId: Int): List<Token> = database.tx {
        AgentTokens.selectAll()
            .where { AgentTokens.userId eq userId }
            .orderBy(AgentTokens.createdAt to SortOrder.DESC)
            .map(::token)
    }

    /**
     * The unexpired token with hash [id], its use recorded (at most once a minute, so a busy agent
     * does not write on every call); an expired one is deleted.
     */
    fun use(id: String): Token? = database.tx {
        val row = AgentTokens.selectAll().where { AgentTokens.id eq id }.singleOrNull() ?: return@tx null
        val token = token(row)
        val now = now()
        if (token.expiresAt != null && token.expiresAt <= now) {
            AgentTokens.deleteWhere { AgentTokens.id eq id }
            return@tx null
        }
        if (token.lastUsedAt == null || token.lastUsedAt.plusSeconds(60) <= now) {
            AgentTokens.update({ AgentTokens.id eq id }) { it[AgentTokens.lastUsedAt] = now.toString() }
        }
        token
    }

    /** Revokes token [id] of [userId] in [appId]; false when no such token exists. */
    fun revoke(userId: Int, id: String): Boolean = database.tx {
        AgentTokens.deleteWhere {
            (AgentTokens.appId eq appId) and (AgentTokens.id eq id) and (AgentTokens.userId eq userId)
        } > 0
    }

    /** Revokes token [id] of [userId] regardless of app (T-092: server-wide MCP tokens). */
    fun revokeAny(userId: Int, id: String): Boolean = database.tx {
        AgentTokens.deleteWhere { (AgentTokens.id eq id) and (AgentTokens.userId eq userId) } > 0
    }

    private fun now() = clock.instant().truncatedTo(ChronoUnit.SECONDS)

    private fun token(row: ResultRow) = Token(
        id = row[AgentTokens.id],
        userId = row[AgentTokens.userId],
        name = row[AgentTokens.name],
        role = row[AgentTokens.role],
        prefix = row[AgentTokens.prefix],
        createdAt = Instant.parse(row[AgentTokens.createdAt]),
        expiresAt = row[AgentTokens.expiresAt]?.let(Instant::parse),
        lastUsedAt = row[AgentTokens.lastUsedAt]?.let(Instant::parse),
        appId = row[AgentTokens.appId],
    )
}
