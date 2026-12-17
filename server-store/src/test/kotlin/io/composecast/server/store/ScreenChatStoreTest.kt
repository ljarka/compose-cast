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

    @Test
    fun `a v4 database gets the screen_json column`() {
        val v4 = Files.createTempDirectory("composecast-chat-v4").resolve("compose-cast.db")
        StoreDatabase.open(v4) // v5 everywhere, then turned back into a v4 chat table
        java.sql.DriverManager.getConnection("jdbc:sqlite:$v4").use { conn ->
            conn.createStatement().use {
                it.execute("DROP TABLE screen_chat_turns")
                it.execute(
                    "CREATE TABLE screen_chat_turns (id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                        "screen_id VARCHAR(128) NOT NULL, user_id INT NOT NULL, role VARCHAR(16) NOT NULL, " +
                        "content TEXT NOT NULL, suggestions TEXT NULL, problems TEXT NULL, undo TEXT NULL, " +
                        "undone BOOLEAN DEFAULT 0 NOT NULL, created_at VARCHAR(40) NOT NULL)",
                )
                it.execute(
                    "INSERT INTO screen_chat_turns (screen_id, user_id, role, content, created_at) " +
                        "VALUES ('s', 1, 'user', 'old', '$now')",
                )
                it.execute("PRAGMA user_version = 4")
            }
        }
        val migrated = StoreDatabase.open(v4)
        assertEquals(StoreDatabase.SCHEMA_VERSION, migrated.schemaVersion())
        val store = ScreenChatStore(migrated)
        assertEquals(listOf("old"), store.turns("s", 1).map { it.content })
        val turn = store.append("s", 1, "agent", "new", screenJson = "{}")
        assertEquals("{}", store.turn("s", 1, turn.id)?.screenJson)
        assertEquals(null, store.turn("s", 2, turn.id), "another user's turn")
        // v7 (T-083): the old table got the image columns too.
        val withImage = store.append(
            "s",
            1,
            "user",
            "like this",
            image = ScreenChatStore.Image("image/png", byteArrayOf(1)),
        )
        assertEquals("image/png", store.turn("s", 1, withImage.id)?.imageMime)
    }

    @Test
    fun `an inspiration image is kept with its message and read only on request`() {
        val store = ScreenChatStore(database)
        val bytes = byteArrayOf(9, 8, 7)
        val sent = store.append("s", 1, "user", "make it like this", image = ScreenChatStore.Image("image/jpeg", bytes))
        val plain = store.append("s", 1, "agent", "done")
        assertEquals(listOf("image/jpeg", null), store.turns("s", 1).map { it.imageMime })
        val image = store.image("s", 1, sent.id)
        assertEquals("image/jpeg", image?.mime)
        assertEquals(bytes.toList(), image?.bytes?.toList())
        assertEquals(null, store.image("s", 1, plain.id), "no image")
        assertEquals(null, store.image("s", 2, sent.id), "another user's turn")
    }
}
