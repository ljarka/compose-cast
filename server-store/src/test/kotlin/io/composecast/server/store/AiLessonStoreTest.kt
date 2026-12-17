package io.composecast.server.store

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** T-080: lessons of the screen AI, their approval, counters and the cap. */
class AiLessonStoreTest {
    private val file = Files.createTempDirectory("composecast-lessons").resolve("compose-cast.db")
    private val lessons = AiLessonStore(StoreDatabase.open(file))

    private fun add(signature: String, maxPending: Int = 20) =
        lessons.add(signature, "rule $signature", null, "problem", "events", 3, 1, maxPending)

    @Test
    fun `a lesson waits for approval, then counts its uses and repeats, kept across reopen`() {
        val lesson = add("gauge.value")
        assertFalse(lesson.approved)
        assertEquals(lesson, lessons.find("gauge.value"))
        lessons.recordUse(lesson.id, repeated = false) // pending: never counted
        assertEquals(0, lessons.get(lesson.id)!!.uses)
        assertTrue(lessons.approved().isEmpty())

        assertTrue(lessons.approve(lesson.id, maxApproved = 20).first!!.approved)
        lessons.recordUse(lesson.id, repeated = false)
        lessons.recordUse(lesson.id, repeated = true)
        lessons.countOccurrence(lesson.id)
        val reopened = AiLessonStore(StoreDatabase.open(file)).get(lesson.id)!!
        assertEquals(2, reopened.uses)
        assertEquals(1, reopened.repeats)
        assertEquals(1, reopened.helped)
        assertEquals(2, reopened.occurrences)
        assertTrue(reopened.lastUsedAt != null && reopened.approvedAt != null)
    }

    @Test
    fun `approving past the cap replaces the least used lesson`() {
        val a = add("a.x").also { lessons.approve(it.id, 2) }
        val b = add("b.x").also { lessons.approve(it.id, 2) }
        lessons.recordUse(a.id, repeated = false)
        val (approved, evicted) = lessons.approve(add("c.x").id, 2)
        assertTrue(approved!!.approved)
        assertEquals(b.id, evicted!!.id)
        assertEquals(listOf("a.x", "c.x"), lessons.approved().map { it.signature })
        assertNull(lessons.get(b.id))
    }

    @Test
    fun `only the newest pending lessons are kept and delete removes one`() {
        val first = add("a.x", maxPending = 2)
        add("b.x", maxPending = 2)
        add("c.x", maxPending = 2)
        assertNull(lessons.get(first.id))
        assertEquals(listOf("c.x", "b.x"), lessons.list().map { it.signature })
        assertTrue(lessons.delete(lessons.find("b.x")!!.id))
        assertFalse(lessons.delete(9999))
        assertNull(lessons.approve(9999, 20).first)
    }
}
