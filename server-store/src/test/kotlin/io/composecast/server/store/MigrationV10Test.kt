package io.composecast.server.store

import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class MigrationV10Test {
    private val now = Instant.parse("2026-12-20T12:00:00Z")

    /** Builds a realistic v9 database directly via SQLite JDBC (exact pre-T-095 schema). */
    private fun createV9Database(file: Path) {
        DriverManager.getConnection("jdbc:sqlite:${file.toAbsolutePath()}").use { conn ->
            conn.createStatement().use { st ->
                V9_DDL.forEach(st::execute)
                st.execute("INSERT INTO users (id, email, hash, role) VALUES (1, 'admin@ex.com', 'h1', 'admin')")
                st.execute(
                    """
                    INSERT INTO apps (id, name, is_default, created_at, created_by)
                    VALUES ('default', 'My App', 1, '$now', 'admin@ex.com')
                    """.trimIndent(),
                )
                st.execute(
                    """
                    INSERT INTO apps (id, name, is_default, created_at, created_by)
                    VALUES ('shop', 'Shop', 0, '$now', 'admin@ex.com')
                    """.trimIndent(),
                )
                st.execute(
                    """
                    INSERT INTO screens (app_id, id, draft_json, live_json, updated_at, published_at, published_by)
                    VALUES ('default', 'main', NULL, '{"id":"main","title":"Home"}', '$now', '$now', 'admin@ex.com')
                    """.trimIndent(),
                )
                st.execute(
                    """
                    INSERT INTO screen_chat_turns
                        (app_id, screen_id, user_id, role, content, created_at)
                    VALUES ('default', 'main', 1, 'user', 'add a greeting', '$now')
                    """.trimIndent(),
                )
                st.execute(
                    """
                    INSERT INTO ai_lessons (signature, text, problem, status, screen_id, user_id, created_at)
                    VALUES ('text.style', 'use h1 for titles', 'invalid style', 'approved', 'main', 1, '$now')
                    """.trimIndent(),
                )
                st.execute(
                    """
                    INSERT INTO agent_tokens (id, user_id, name, role, prefix, created_at)
                    VALUES ('tok-hash-1', 1, 'Claude', 'admin', 'cca_test', '$now')
                    """.trimIndent(),
                )
                st.execute("PRAGMA user_version = 9")
            }
        }
    }

    @Test
    fun `migrates v9 database to the current one keeping apps, chat turns, lessons, and tokens intact`() {
        val file = Files.createTempDirectory("composecast-v9").resolve("compose-cast.db")
        createV9Database(file)

        val db = StoreDatabase.open(file)
        assertEquals(StoreDatabase.SCHEMA_VERSION, db.schemaVersion())
        assertEquals(11, db.schemaVersion())

        val apps = AppStore(db)
        assertEquals(listOf("default", "shop"), apps.list().map { it.slug })
        assertEquals("My App", apps.default()?.name)

        val turns = ScreenChatStore(db).forApp(AppSlug.DEFAULT).turns("main", 1)
        assertEquals(1, turns.size)
        assertEquals("add a greeting", turns[0].content)

        val lessons = AiLessonStore(db).list()
        assertEquals(1, lessons.size)
        assertEquals("text.style", lessons[0].signature)

        val token = assertNotNull(AgentTokenStore(db).use("tok-hash-1"))
        assertEquals("Claude", token.name)

        // New ai_turn_traces table is ready and usable after migration.
        val traces = AiTraceStore(db)
        assertTrue(traces.list().isEmpty())
        val recorded = traces.append(
            AiTraceStore.NewTrace(
                appId = "default",
                screenId = "main",
                userId = 1,
                turnId = turns[0].id,
                provider = "openai",
                model = "claude-sonnet",
                requestBytes = 1234,
                messagesCount = 1,
                status = AiTraceStore.STATUS_OK,
                latencyMs = 400,
            ),
        )
        assertEquals(listOf(recorded.id), traces.list().map { it.id })

        // So is app_aliases (v11).
        apps.setAlias("live", "shop")
        assertEquals("shop", apps.alias("live")?.app)

        // Reopening is idempotent.
        val reopened = StoreDatabase.open(file)
        assertEquals(11, reopened.schemaVersion())
        assertEquals(1, AiTraceStore(reopened).list().size)
    }

    private companion object {
        val V9_DDL = listOf(
            "CREATE TABLE users (id INTEGER PRIMARY KEY AUTOINCREMENT, email VARCHAR(255) NOT NULL UNIQUE, " +
                "hash VARCHAR(100) NOT NULL, role VARCHAR(16) NOT NULL, last_login_at VARCHAR(40))",
            "CREATE TABLE sessions (id VARCHAR(64) PRIMARY KEY, user_id INTEGER NOT NULL REFERENCES users(id), " +
                "expires_at VARCHAR(40) NOT NULL)",
            "CREATE TABLE apps (id VARCHAR(32) PRIMARY KEY, name VARCHAR(128) NOT NULL, " +
                "is_default BOOLEAN NOT NULL DEFAULT 0, created_at VARCHAR(40) NOT NULL, created_by VARCHAR(255))",
            "CREATE TABLE app_members (app_id VARCHAR(32) NOT NULL REFERENCES apps(id), " +
                "user_id INTEGER NOT NULL REFERENCES users(id), role VARCHAR(16) NOT NULL, " +
                "PRIMARY KEY (app_id, user_id))",
            """CREATE TABLE server_settings ("key" VARCHAR(128) PRIMARY KEY, value TEXT NOT NULL)""",
            "CREATE TABLE screens (app_id VARCHAR(32) NOT NULL REFERENCES apps(id), id VARCHAR(128) NOT NULL, " +
                "draft_json TEXT, live_json TEXT, updated_at VARCHAR(40) NOT NULL, published_at VARCHAR(40), " +
                "published_by VARCHAR(255), PRIMARY KEY (app_id, id))",
            "CREATE TABLE screen_history (id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "app_id VARCHAR(32) NOT NULL REFERENCES apps(id), screen_id VARCHAR(128) NOT NULL, " +
                "json_text TEXT NOT NULL, published_at VARCHAR(40) NOT NULL, published_by VARCHAR(255) NOT NULL)",
            "CREATE TABLE components (app_id VARCHAR(32) NOT NULL REFERENCES apps(id), id VARCHAR(128) NOT NULL, " +
                "draft_json TEXT, live_json TEXT, updated_at VARCHAR(40) NOT NULL, published_at VARCHAR(40), " +
                "published_by VARCHAR(255), PRIMARY KEY (app_id, id))",
            "CREATE TABLE component_history (id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "app_id VARCHAR(32) NOT NULL REFERENCES apps(id), component_id VARCHAR(128) NOT NULL, " +
                "json_text TEXT NOT NULL, published_at VARCHAR(40) NOT NULL, published_by VARCHAR(255) NOT NULL)",
            """CREATE TABLE app_settings (app_id VARCHAR(32) NOT NULL REFERENCES apps(id), """ +
                """"key" VARCHAR(128) NOT NULL, value TEXT NOT NULL, PRIMARY KEY (app_id, "key"))""",
            "CREATE TABLE media_assets (app_id VARCHAR(32) NOT NULL REFERENCES apps(id), id VARCHAR(64) NOT NULL, " +
                "content_type VARCHAR(64) NOT NULL, data BLOB NOT NULL, prompt TEXT NOT NULL, " +
                "created_at VARCHAR(40) NOT NULL, PRIMARY KEY (app_id, id))",
            "CREATE TABLE screen_chat_turns (id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "app_id VARCHAR(32) NOT NULL REFERENCES apps(id), screen_id VARCHAR(128) NOT NULL, " +
                "user_id INTEGER NOT NULL, role VARCHAR(16) NOT NULL, content TEXT NOT NULL, suggestions TEXT, " +
                "problems TEXT, undo TEXT, undone BOOLEAN NOT NULL DEFAULT 0, screen_json TEXT, image BLOB, " +
                "image_mime VARCHAR(32), created_at VARCHAR(40) NOT NULL)",
            "CREATE TABLE ai_lessons (id INTEGER PRIMARY KEY AUTOINCREMENT, signature VARCHAR(128) NOT NULL, " +
                "text TEXT NOT NULL, protocol_suggestion TEXT, problem TEXT NOT NULL, status VARCHAR(16) NOT NULL, " +
                "screen_id VARCHAR(128) NOT NULL, turn_id INTEGER, user_id INTEGER NOT NULL, " +
                "occurrences INTEGER NOT NULL DEFAULT 1, uses INTEGER NOT NULL DEFAULT 0, " +
                "repeats INTEGER NOT NULL DEFAULT 0, created_at VARCHAR(40) NOT NULL, " +
                "approved_at VARCHAR(40), last_used_at VARCHAR(40))",
            "CREATE TABLE agent_tokens (id VARCHAR(64) PRIMARY KEY, user_id INTEGER NOT NULL REFERENCES users(id), " +
                "name VARCHAR(64) NOT NULL, role VARCHAR(16) NOT NULL, prefix VARCHAR(16) NOT NULL, " +
                "created_at VARCHAR(40) NOT NULL, expires_at VARCHAR(40), last_used_at VARCHAR(40))",
        )
    }
}
