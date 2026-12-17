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

/**
 * Lessons of the screen AI (T-080, ADR 0050): short rules it wrote after fixing its own mistake,
 * used in its prompt once a person approved them. Stores text only; `server-admin` decides what a
 * signature means and when a lesson was relevant.
 */
class AiLessonStore(private val database: StoreDatabase, private val clock: Clock = Clock.systemUTC()) {
    data class Lesson(
        val id: Int,
        val signature: String,
        val text: String,
        val protocolSuggestion: String?,
        val problem: String,
        val status: String,
        val screenId: String,
        val turnId: Int?,
        val userId: Int,
        val occurrences: Int,
        val uses: Int,
        val repeats: Int,
        val createdAt: Instant,
        val approvedAt: Instant?,
        val lastUsedAt: Instant?,
    ) {
        val approved: Boolean get() = status == APPROVED

        /** Relevant uses without the error coming back. */
        val helped: Int get() = uses - repeats
    }

    /** A new pending lesson; the oldest pending ones go when more than [maxPending] wait. */
    fun add(
        signature: String,
        text: String,
        protocolSuggestion: String?,
        problem: String,
        screenId: String,
        turnId: Int?,
        userId: Int,
        maxPending: Int,
    ): Lesson = database.tx {
        val id = AiLessons.insert {
            it[AiLessons.signature] = signature
            it[AiLessons.text] = text
            it[AiLessons.protocolSuggestion] = protocolSuggestion
            it[AiLessons.problem] = problem
            it[status] = PENDING
            it[AiLessons.screenId] = screenId
            it[AiLessons.turnId] = turnId
            it[AiLessons.userId] = userId
            it[createdAt] = Instant.now(clock).toString()
        } get AiLessons.id
        val pending = AiLessons.selectAll().where { AiLessons.status eq PENDING }
            .orderBy(AiLessons.id, SortOrder.DESC)
            .map { it[AiLessons.id] }
        pending.drop(maxPending).forEach { old -> AiLessons.deleteWhere { AiLessons.id eq old } }
        AiLessons.selectAll().where { AiLessons.id eq id }.single().let(::lesson)
    }

    /** Every lesson: approved first (most used first), then pending (newest first). */
    fun list(): List<Lesson> = database.tx { AiLessons.selectAll().map(::lesson) }
        .sortedWith(
            compareByDescending<Lesson> { it.approved }
                .thenByDescending { if (it.approved) it.uses else 0 }
                .thenByDescending { it.id },
        )

    fun approved(): List<Lesson> = list().filter { it.approved }

    fun get(id: Int): Lesson? = database.tx {
        AiLessons.selectAll().where { AiLessons.id eq id }.singleOrNull()?.let(::lesson)
    }

    /** The lesson about [signature], approved or pending, or null. */
    fun find(signature: String): Lesson? = database.tx {
        AiLessons.selectAll().where { AiLessons.signature eq signature }
            .orderBy(AiLessons.id).firstOrNull()?.let(::lesson)
    }

    /** Moves a lesson's card to another chat turn (the same error, fixed again there). */
    fun moveTo(id: Int, screenId: String, turnId: Int, userId: Int) = database.tx {
        AiLessons.update({ AiLessons.id eq id }) {
            it[AiLessons.screenId] = screenId
            it[AiLessons.turnId] = turnId
            it[AiLessons.userId] = userId
        }
    }

    /** The error of [id] happened again and was fixed again. */
    fun countOccurrence(id: Int) = database.tx {
        val row = AiLessons.selectAll().where { AiLessons.id eq id }.singleOrNull() ?: return@tx
        AiLessons.update({ AiLessons.id eq id }) { it[occurrences] = row[occurrences] + 1 }
    }

    /**
     * Approves [id]. With [maxApproved] approved already, the least used one (then the one used
     * longest ago, then the oldest) makes room; returned as `second`. Null `first`: no such lesson.
     */
    fun approve(id: Int, maxApproved: Int): Pair<Lesson?, Lesson?> = database.tx {
        val row = AiLessons.selectAll().where { AiLessons.id eq id }.singleOrNull()
            ?: return@tx null to null
        if (row[AiLessons.status] == APPROVED) return@tx lesson(row) to null
        val others = AiLessons.selectAll().where { AiLessons.status eq APPROVED }.map(::lesson)
        val evicted = if (others.size >= maxApproved) {
            others.minWithOrNull(
                compareBy<Lesson> { it.uses }
                    .thenBy { it.lastUsedAt ?: Instant.MIN }
                    .thenBy { it.id },
            )
        } else {
            null
        }
        evicted?.let { e -> AiLessons.deleteWhere { AiLessons.id eq e.id } }
        AiLessons.update({ AiLessons.id eq id }) {
            it[status] = APPROVED
            it[approvedAt] = Instant.now(clock).toString()
        }
        AiLessons.selectAll().where { AiLessons.id eq id }.single().let(::lesson) to evicted
    }

    /** Removes [id]; false when there is no such lesson. */
    fun delete(id: Int): Boolean = database.tx { AiLessons.deleteWhere { AiLessons.id eq id } > 0 }

    /** An approved lesson was in the prompt of a turn it concerned; [repeated]: its error came back. */
    fun recordUse(id: Int, repeated: Boolean) = database.tx {
        val row = AiLessons.selectAll()
            .where { (AiLessons.id eq id) and (AiLessons.status eq APPROVED) }
            .singleOrNull() ?: return@tx
        AiLessons.update({ AiLessons.id eq id }) {
            it[uses] = row[uses] + 1
            if (repeated) it[repeats] = row[repeats] + 1
            it[lastUsedAt] = Instant.now(clock).toString()
        }
    }

    private fun lesson(row: ResultRow) = Lesson(
        id = row[AiLessons.id],
        signature = row[AiLessons.signature],
        text = row[AiLessons.text],
        protocolSuggestion = row[AiLessons.protocolSuggestion],
        problem = row[AiLessons.problem],
        status = row[AiLessons.status],
        screenId = row[AiLessons.screenId],
        turnId = row[AiLessons.turnId],
        userId = row[AiLessons.userId],
        occurrences = row[AiLessons.occurrences],
        uses = row[AiLessons.uses],
        repeats = row[AiLessons.repeats],
        createdAt = Instant.parse(row[AiLessons.createdAt]),
        approvedAt = row[AiLessons.approvedAt]?.let(Instant::parse),
        lastUsedAt = row[AiLessons.lastUsedAt]?.let(Instant::parse),
    )

    companion object {
        const val PENDING = "pending"
        const val APPROVED = "approved"
    }
}
