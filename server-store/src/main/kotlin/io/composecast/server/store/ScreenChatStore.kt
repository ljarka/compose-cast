package io.composecast.server.store

import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.update
import java.time.Clock
import java.time.Instant

/**
 * The phone authoring chat's history (T-079, scoped per app since T-089): turns of one
 * conversation per app, screen and user, oldest first. Stores text (and a user's inspiration
 * image, T-083) and never parses it, like [ScreenStore].
 */
class ScreenChatStore(
    private val database: StoreDatabase,
    private val clock: Clock = Clock.systemUTC(),
    val appId: String = AppSlug.DEFAULT,
) {
    /** Returns a view of this store scoped to [slug]. */
    fun forApp(slug: String): ScreenChatStore = ScreenChatStore(database, clock, slug)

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
        /** T-083: the type of the image sent with this message (its bytes: [image]); null = no image. */
        val imageMime: String? = null,
    )

    /** T-083: an inspiration image of a user message. */
    class Image(val mime: String, val bytes: ByteArray)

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
        image: Image? = null,
    ): Turn {
        val now = Instant.now(clock)
        val id = database.tx {
            ScreenChatTurns.insert {
                it[ScreenChatTurns.appId] = this@ScreenChatStore.appId
                it[ScreenChatTurns.screenId] = screenId
                it[ScreenChatTurns.userId] = userId
                it[ScreenChatTurns.role] = role
                it[ScreenChatTurns.content] = content
                it[ScreenChatTurns.suggestions] = suggestions
                it[ScreenChatTurns.problems] = problems
                it[ScreenChatTurns.undo] = undo
                it[ScreenChatTurns.screenJson] = screenJson
                it[ScreenChatTurns.image] = image?.bytes
                it[ScreenChatTurns.imageMime] = image?.mime
                it[createdAt] = now.toString()
            } get ScreenChatTurns.id
        }
        return Turn(
            id = id,
            screenId = screenId,
            userId = userId,
            role = role,
            content = content,
            suggestions = suggestions,
            problems = problems,
            undo = undo,
            createdAt = now,
            screenJson = screenJson,
            imageMime = image?.mime,
        )
    }

    /** The conversation of [userId] about [screenId] in [appId], oldest first (without image bytes: [image]). */
    fun turns(screenId: String, userId: Int): List<Turn> = database.tx {
        ScreenChatTurns.select(turnColumns)
            .where {
                (ScreenChatTurns.appId eq appId) and
                    (ScreenChatTurns.screenId eq screenId) and
                    (ScreenChatTurns.userId eq userId)
            }
            .orderBy(ScreenChatTurns.id)
            .map(::turn)
    }

    /** Turn [id] of [userId]'s conversation about [screenId] in [appId], or null. */
    fun turn(screenId: String, userId: Int, id: Int): Turn? = database.tx {
        ScreenChatTurns.select(turnColumns)
            .where {
                (ScreenChatTurns.appId eq appId) and (ScreenChatTurns.id eq id) and
                    (ScreenChatTurns.screenId eq screenId) and (ScreenChatTurns.userId eq userId)
            }
            .singleOrNull()?.let(::turn)
    }

    /** T-083: the image sent with turn [id] of [userId]'s conversation about [screenId] in [appId], or null. */
    fun image(screenId: String, userId: Int, id: Int): Image? = database.tx {
        ScreenChatTurns.select(ScreenChatTurns.image, ScreenChatTurns.imageMime)
            .where {
                (ScreenChatTurns.appId eq appId) and (ScreenChatTurns.id eq id) and
                    (ScreenChatTurns.screenId eq screenId) and (ScreenChatTurns.userId eq userId)
            }
            .singleOrNull()
            ?.let { row ->
                val bytes = row[ScreenChatTurns.image]
                val mime = row[ScreenChatTurns.imageMime]
                if (bytes != null && mime != null) Image(mime, bytes) else null
            }
    }

    /** Marks turn [id] in [appId] as undone; returns false when there is no such turn. */
    fun markUndone(id: Int): Boolean = database.tx {
        ScreenChatTurns.update({ (ScreenChatTurns.appId eq appId) and (ScreenChatTurns.id eq id) }) {
            it[undone] = true
        } > 0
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
        imageMime = row[ScreenChatTurns.imageMime],
    )

    /** Every column but the image bytes: a conversation is read on every chat call. */
    private val turnColumns = ScreenChatTurns.columns - ScreenChatTurns.image
}
