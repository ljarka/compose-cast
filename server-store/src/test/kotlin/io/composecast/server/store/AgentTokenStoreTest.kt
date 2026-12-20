package io.composecast.server.store

import java.nio.file.Files
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AgentTokenStoreTest {
    private val file = Files.createTempDirectory("composecast-agent-tokens").resolve("compose-cast.db")
    private var now = Instant.parse("2026-12-19T10:00:00Z")
    private val clock = object : Clock() {
        override fun getZone(): ZoneId = ZoneId.of("UTC")
        override fun withZone(zone: ZoneId?) = this
        override fun instant() = now
    }
    private val database = StoreDatabase.open(file)
    private val users = UserStore(database, clock)
    private val tokens = AgentTokenStore(database, clock)

    @Test
    fun `a token resolves until it expires and records its use`() {
        val user = users.create("dev@example.com", "hash", "editor")
        tokens.create("h1", user.id, "claude", "editor", "cca_abcd", now.plus(Duration.ofDays(1)))
        tokens.create("h2", user.id, "cursor", "viewer", "cca_efgh", null)

        val used = tokens.use("h1")!!
        assertEquals("claude", used.name)
        assertEquals(now, tokens.list(user.id).first { it.id == "h1" }.lastUsedAt)
        assertNull(tokens.use("unknown"))

        now = now.plus(Duration.ofDays(2))
        assertNull(tokens.use("h1"), "expired")
        assertEquals(listOf("h2"), tokens.list(user.id).map { it.id }, "the expired token is gone")
        assertEquals("cursor", tokens.use("h2")?.name, "no expiry = valid")
    }

    @Test
    fun `only the owner revokes a token and deleting the user removes its tokens`() {
        users.create("admin@example.com", "hash", "admin")
        val owner = users.create("dev@example.com", "hash", "editor")
        val other = users.create("other@example.com", "hash", "editor")
        tokens.create("h1", owner.id, "claude", "editor", "cca_abcd", null)
        tokens.create("h2", owner.id, "cursor", "editor", "cca_efgh", null)

        assertFalse(tokens.revoke(other.id, "h1"))
        assertTrue(tokens.revoke(owner.id, "h1"))
        assertNull(tokens.use("h1"))

        assertTrue(users.delete(owner.id))
        assertNull(tokens.use("h2"))
    }

    @Test
    fun `a database migrated with the old app_id column still stores server-wide tokens`() {
        // The first v9 migration (T-089) rebuilt agent_tokens with `app_id NOT NULL DEFAULT 'default'`.
        java.sql.DriverManager.getConnection("jdbc:sqlite:$file").use { conn ->
            conn.createStatement().use {
                it.execute("ALTER TABLE agent_tokens ADD COLUMN app_id VARCHAR(32) NOT NULL DEFAULT 'default'")
            }
        }
        val user = users.create("dev@example.com", "hash", "editor")

        tokens.create("h1", user.id, "claude", "editor", "cca_abcd", null)

        assertEquals(listOf("h1"), tokens.list(user.id).map { it.id })
        assertTrue(tokens.revoke(user.id, "h1"))
    }
}
