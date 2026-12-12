package io.composecast.server.store

import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.time.Clock
import java.time.Instant

/**
 * The phone authoring chat's history (T-079): turns of one conversation per screen and user, oldest
 * first. Stores text only and never parses it, like [ScreenStore].
 */
class ScreenChatStore(private val database: StoreDatabase, private val clock: Clock = Clock.systemUTC()) {
    data class Turn(
        val id: Int,
        val screenId: String,
        val userId: Int,
        val role: String,
        val content: String,
        val suggestions: String? = null,
        val problems: String? = null,
        val undo: String? = null,
        val undone: Boolean = false,
        val createdAt: Instant,
        val screenJson: String? = null,
    )

    /** Appends a turn and returns it with its id and time. */
    fun append(
        screenId: String,
        userId: Int,
        role: String,
        content: String,
        suggestions: String? = null,
        problems: String? = null,
        undo: String? = null,
        screenJson: String? = null,
    ): Turn {
        val now = Instant.now(clock)
        val id = database.tx {
            ScreenChatTurns.insert {
                it[ScreenChatTurns.screenId] = screenId
                it[ScreenChatTurns.userId] = userId
                it[ScreenChatTurns.role] = role
                it[ScreenChatTurns.content] = content
                it[ScreenChatTurns.suggestions] = suggestions
                it[ScreenChatTurns.problems] = problems
                it[ScreenChatTurns.undo] = undo
                it[ScreenChatTurns.screenJson] = screenJson
                it[createdAt] = now.toString()
            } get ScreenChatTurns.id
        }
        return Turn(id, screenId, userId, role, content, suggestions, problems, undo, false, now, screenJson)
    }

    /** The conversation of [userId] about [screenId], oldest first. */
    fun turns(screenId: String, userId: Int): List<Turn> = database.tx {
        ScreenChatTurns.selectAll()
            .where { (ScreenChatTurns.screenId eq screenId) and (ScreenChatTurns.userId eq userId) }
            .orderBy(ScreenChatTurns.id)
            .map(::turn)
    }

    /** Turn [id] of [userId]'s conversation about [screenId], or null. */
    fun turn(screenId: String, userId: Int, id: Int): Turn? = database.tx {
        ScreenChatTurns.selectAll()
            .where {
                (ScreenChatTurns.id eq id) and (ScreenChatTurns.screenId eq screenId) and
                    (ScreenChatTurns.userId eq userId)
            }
            .singleOrNull()?.let(::turn)
    }

    /** Marks turn [id] as undone; returns false when there is no such turn. */
    fun markUndone(id: Int): Boolean = database.tx {
        ScreenChatTurns.update({ ScreenChatTurns.id eq id }) { it[undone] = true } > 0
    }

    private fun turn(row: ResultRow) = Turn(
        id = row[ScreenChatTurns.id],
        screenId = row[ScreenChatTurns.screenId],
        userId = row[ScreenChatTurns.userId],
        role = row[ScreenChatTurns.role],
        content = row[ScreenChatTurns.content],
        suggestions = row[ScreenChatTurns.suggestions],
        problems = row[ScreenChatTurns.problems],
        undo = row[ScreenChatTurns.undo],
        undone = row[ScreenChatTurns.undone],
        createdAt = Instant.parse(row[ScreenChatTurns.createdAt]),
        screenJson = row[ScreenChatTurns.screenJson],
    )
}
