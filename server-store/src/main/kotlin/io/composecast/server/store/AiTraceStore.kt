package io.composecast.server.store

import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.time.Clock
import java.time.Instant

/**
 * Diagnostic traces of AI chat turns and provider probes (T-095): stores metadata only (provider,
 * model, request size, message count, status, latency, short error/redaction detail — never user
 * message bodies or provider payloads).
 */
class AiTraceStore(private val database: StoreDatabase, private val clock: Clock = Clock.systemUTC()) {
    data class Trace(
        val id: Int,
        val appId: String?,
        val screenId: String,
        val userId: Int,
        val turnId: Int?,
        val provider: String,
        val model: String,
        val requestBytes: Int,
        val messagesCount: Int,
        val status: String,
        val latencyMs: Long,
        val detail: String?,
        val createdAt: Instant,
    )

    data class NewTrace(
        val appId: String?,
        val screenId: String,
        val userId: Int,
        val turnId: Int? = null,
        val provider: String,
        val model: String,
        val requestBytes: Int,
        val messagesCount: Int,
        val status: String,
        val latencyMs: Long,
        val detail: String? = null,
    )

    /** Appends one trace row and returns it with its generated id and timestamp. */
    fun append(trace: NewTrace): Trace = database.tx {
        val now = Instant.now(clock)
        val id = AiTurnTraces.insert {
            it[appId] = trace.appId
            it[screenId] = trace.screenId
            it[userId] = trace.userId
            it[turnId] = trace.turnId
            it[provider] = trace.provider
            it[model] = trace.model
            it[requestBytes] = trace.requestBytes
            it[messagesCount] = trace.messagesCount
            it[status] = trace.status
            it[latencyMs] = trace.latencyMs
            it[detail] = trace.detail
            it[createdAt] = now.toString()
        } get AiTurnTraces.id
        AiTurnTraces.selectAll().where { AiTurnTraces.id eq id }.single().let(::trace)
    }

    /** Links a recorded trace to its saved phone chat turn once that turn row exists. */
    fun attachTurn(id: Int, turnId: Int): Boolean = database.tx {
        AiTurnTraces.update({ AiTurnTraces.id eq id }) { it[AiTurnTraces.turnId] = turnId } > 0
    }

    /** Recent traces, newest first; [appId] = null returns traces across all apps and probes. */
    fun list(appId: String? = null, limit: Int = DEFAULT_LIMIT): List<Trace> = database.tx {
        val capped = limit.coerceIn(1, MAX_LIMIT)
        val query = if (appId != null) {
            AiTurnTraces.selectAll().where { AiTurnTraces.appId eq appId }
        } else {
            AiTurnTraces.selectAll()
        }
        query.orderBy(AiTurnTraces.id, SortOrder.DESC).limit(capped).map(::trace)
    }

    private fun trace(row: ResultRow) = Trace(
        id = row[AiTurnTraces.id],
        appId = row[AiTurnTraces.appId],
        screenId = row[AiTurnTraces.screenId],
        userId = row[AiTurnTraces.userId],
        turnId = row[AiTurnTraces.turnId],
        provider = row[AiTurnTraces.provider],
        model = row[AiTurnTraces.model],
        requestBytes = row[AiTurnTraces.requestBytes],
        messagesCount = row[AiTurnTraces.messagesCount],
        status = row[AiTurnTraces.status],
        latencyMs = row[AiTurnTraces.latencyMs],
        detail = row[AiTurnTraces.detail],
        createdAt = Instant.parse(row[AiTurnTraces.createdAt]),
    )

    companion object {
        const val DEFAULT_LIMIT = 50
        const val MAX_LIMIT = 200
        const val STATUS_OK = "ok"
        const val STATUS_QUESTION = "question"
        const val STATUS_INVALID = "invalid"
        const val STATUS_FAILURE = "failure"
        const val STATUS_REDACTED = "redacted"
        const val PROBE_SCREEN_ID = "__probe__"
    }
}
