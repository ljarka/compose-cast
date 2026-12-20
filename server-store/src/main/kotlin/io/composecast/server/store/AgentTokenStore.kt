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
 * Personal agent tokens (T-084; server-wide since T-092, ADR 0062 §9): what an account's AI agents
 * (MCP clients) sign in with, for every app on the server. Stores what it is given: the token's
 * hash as id (made by `server-admin`), a display prefix and the role as text. A token is bound to
 * no app: its role on an app is bounded by the account's role there (`server-admin`).
 */
class AgentTokenStore(private val database: StoreDatabase, private val clock: Clock = Clock.systemUTC()) {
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
    )

    fun create(id: String, userId: Int, name: String, role: String, prefix: String, expiresAt: Instant?): Token {
        val now = now()
        val exp = expiresAt?.truncatedTo(ChronoUnit.SECONDS)
        database.tx {
            AgentTokens.insert {
                it[AgentTokens.id] = id
                it[AgentTokens.userId] = userId
                it[AgentTokens.name] = name
                it[AgentTokens.role] = role
                it[AgentTokens.prefix] = prefix
                it[AgentTokens.createdAt] = now.toString()
                it[AgentTokens.expiresAt] = exp?.toString()
            }
        }
        return Token(id, userId, name, role, prefix, now, exp, null)
    }

    /** The tokens of [userId], newest first. */
    fun list(userId: Int): List<Token> = database.tx {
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

    /** Revokes token [id] of [userId]; false when no such token exists. */
    fun revoke(userId: Int, id: String): Boolean = database.tx {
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
    )
}
