package io.composecast.server.store

import java.nio.file.Files
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** T-079: the phone authoring chat's history. */
class ScreenChatStoreTest {
    private val file = Files.createTempDirectory("composecast-chat").resolve("compose-cast.db")
    private val database = StoreDatabase.open(file)
    private val now = Instant.parse("2026-12-12T10:00:00Z")
    private val chat = ScreenChatStore(database, Clock.fixed(now, ZoneOffset.UTC))

    @Test
    fun `one conversation per screen and user, oldest first, kept across reopen`() {
        chat.append("events", 1, "user", "make it darker")
        val agent = chat.append("events", 1, "agent", "Done", suggestions = """["Add a filter"]""", undo = "{}")
        chat.append("events", 2, "user", "someone else")
        chat.append("news", 1, "user", "another screen")

        val turns = ScreenChatStore(StoreDatabase.open(file)).turns("events", 1)
        assertEquals(listOf("make it darker", "Done"), turns.map { it.content })
        assertEquals(listOf("user", "agent"), turns.map { it.role })
        assertEquals("""["Add a filter"]""", turns[1].suggestions)
        assertEquals(now, turns[1].createdAt)
        assertFalse(turns[1].undone)

        assertTrue(chat.markUndone(agent.id))
        assertTrue(chat.turns("events", 1)[1].undone)
        assertFalse(chat.markUndone(9999))
    }

    @Test
    fun `deleting a screen or a user deletes their turns`() {
        val screens = ScreenStore(database)
        val users = UserStore(database)
        val user = users.create("editor@example.com", "hash", "editor")
        screens.saveDraft("events", "{}")
        chat.append("events", user.id, "user", "hi")
        chat.append("news", user.id, "user", "hi")

        assertTrue(screens.delete("events"))
        assertEquals(emptyList(), chat.turns("events", user.id))
        assertEquals(1, chat.turns("news", user.id).size)

        assertTrue(users.delete(user.id))
        assertEquals(emptyList(), chat.turns("news", user.id))
    }
}
