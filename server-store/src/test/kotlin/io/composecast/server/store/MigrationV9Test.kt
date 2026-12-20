package io.composecast.server.store

import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MigrationV9Test {
    private val now = Instant.parse("2026-12-19T10:00:00Z")

    /** Builds a realistic v8 database directly via SQLite JDBC (exact pre-T-089 schema). */
    private fun createV8Database(file: Path, brandJson: String? = null, appNameSetting: String? = null) {
        DriverManager.getConnection("jdbc:sqlite:${file.toAbsolutePath()}").use { conn ->
            createV8Tables(conn)
            seedV8Data(conn, brandJson, appNameSetting)
        }
    }

    private fun createV8Tables(conn: java.sql.Connection) {
        conn.createStatement().use { st -> V8_DDL.forEach(st::execute) }
    }

    private fun seedV8Data(conn: java.sql.Connection, brandJson: String?, appNameSetting: String?) {
        conn.createStatement().use { st ->
            st.execute("INSERT INTO users (id, email, hash, role) VALUES (1, 'admin@ex.com', 'h1', 'admin')")
            st.execute("INSERT INTO users (id, email, hash, role) VALUES (2, 'editor@ex.com', 'h2', 'editor')")
            st.execute("INSERT INTO users (id, email, hash, role) VALUES (3, 'viewer@ex.com', 'h3', 'viewer')")
            st.execute("INSERT INTO sessions (id, user_id, expires_at) VALUES ('sess1', 1, '2030-01-01T00:00:00Z')")
            st.execute(
                """
                INSERT INTO screens (id, draft_json, live_json, updated_at, published_at, published_by)
                VALUES ('main', '{"id":"main","v":2}', '{"id":"main","v":1}', '$now', '$now', 'editor@ex.com')
                """.trimIndent(),
            )
            st.execute(
                """
                INSERT INTO screen_history (screen_id, json_text, published_at, published_by)
                VALUES ('main', '{"id":"main","v":1}', '$now', 'editor@ex.com')
                """.trimIndent(),
            )
            st.execute(
                """
                INSERT INTO components (id, draft_json, live_json, updated_at, published_at, published_by)
                VALUES ('card', NULL, '{"id":"card"}', '$now', '$now', 'admin@ex.com')
                """.trimIndent(),
            )
            st.execute(
                """
                INSERT INTO component_history (component_id, json_text, published_at, published_by)
                VALUES ('card', '{"id":"card"}', '$now', 'admin@ex.com')
                """.trimIndent(),
            )
            st.execute("""INSERT INTO app_settings ("key", value) VALUES ('home_screen', 'main')""")
            st.execute("""INSERT INTO app_settings ("key", value) VALUES ('app.applicationId', 'com.acme.app')""")
            st.execute("""INSERT INTO app_settings ("key", value) VALUES ('ai.provider', 'openai')""")
            st.execute("""INSERT INTO app_settings ("key", value) VALUES ('ai.apiKey', 'sk-secret')""")
            st.execute("""INSERT INTO app_settings ("key", value) VALUES ('admin.debugMode', 'true')""")
            brandJson?.let {
                conn.prepareStatement("""INSERT INTO app_settings ("key", value) VALUES ('brand', ?)""").use { ps ->
                    ps.setString(1, it)
                    ps.executeUpdate()
                }
            }
            appNameSetting?.let {
                conn.prepareStatement("""INSERT INTO app_settings ("key", value) VALUES ('app.name', ?)""").use { ps ->
                    ps.setString(1, it)
                    ps.executeUpdate()
                }
            }
            conn.prepareStatement(
                "INSERT INTO media_assets (id, content_type, data, prompt, created_at) VALUES (?, ?, ?, ?, ?)",
            ).use { ps ->
                ps.setString(1, "img-1.png")
                ps.setString(2, "image/png")
                ps.setBytes(3, byteArrayOf(9, 8, 7))
                ps.setString(4, "hero")
                ps.setString(5, now.toString())
                ps.executeUpdate()
            }
            conn.prepareStatement(
                """
                INSERT INTO screen_chat_turns
                    (screen_id, user_id, role, content, screen_json, image, image_mime, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, "main")
                ps.setInt(2, 2)
                ps.setString(3, "user")
                ps.setString(4, "make it blue")
                ps.setString(5, """{"id":"main","v":2}""")
                ps.setBytes(6, byteArrayOf(4, 5, 6))
                ps.setString(7, "image/png")
                ps.setString(8, now.toString())
                ps.executeUpdate()
            }
            st.execute(
                """
                INSERT INTO ai_lessons (signature, text, problem, status, screen_id, user_id, created_at)
                VALUES ('gauge.value', 'quote value', 'err', 'approved', 'main', 2, '$now')
                """.trimIndent(),
            )
            st.execute(
                """
                INSERT INTO agent_tokens (id, user_id, name, role, prefix, created_at)
                VALUES ('hash-1', 2, 'Claude', 'editor', 'cca_abc', '$now')
                """.trimIndent(),
            )
            st.execute("PRAGMA user_version = 8")
        }
    }

    @Test
    fun `migrates v8 database into default app keeping every row byte-identical`() {
        val file = Files.createTempDirectory("composecast-v8").resolve("compose-cast.db")
        val brandJson = """{"name":"Acme \"Shop\"","primaryColor":"#112233"}"""
        createV8Database(file, brandJson = brandJson, appNameSetting = "Old Name")

        val db = StoreDatabase.open(file)
        assertEquals(StoreDatabase.SCHEMA_VERSION, db.schemaVersion())

        val apps = AppStore(db)
        val defaultApp = assertNotNull(apps.default())
        assertEquals(AppSlug.DEFAULT, defaultApp.slug)
        assertEquals("""Acme "Shop"""", defaultApp.name)
        assertTrue(defaultApp.isDefault)

        // Screens & history byte-identical in `default`.
        val screens = ScreenStore(db).forApp(AppSlug.DEFAULT)
        val main = assertNotNull(screens.get("main"))
        assertEquals("""{"id":"main","v":2}""", main.draftJson)
        assertEquals("""{"id":"main","v":1}""", main.liveJson)
        assertEquals(listOf("""{"id":"main","v":1}"""), screens.history("main").map { it.json })

        // Components & history byte-identical in `default`.
        val components = ComponentStore(db).forApp(AppSlug.DEFAULT)
        assertEquals("""{"id":"card"}""", components.get("card")?.liveJson)
        assertEquals(1, components.history("card").size)

        // Per-app vs server-wide settings.
        val settings = SettingsStore(db).forApp(AppSlug.DEFAULT)
        assertEquals(brandJson, settings[SettingsStore.BRAND])
        assertEquals("main", settings[SettingsStore.HOME_SCREEN])
        assertEquals("com.acme.app", settings["app.applicationId"])
        assertNull(settings["app.name"], "redundant app.name dropped")
        assertNull(settings[ServerSettingsStore.AI_PROVIDER], "moved to server_settings")
        assertNull(settings[ServerSettingsStore.DEBUG_MODE], "moved to server_settings")

        val serverSettings = ServerSettingsStore(db)
        assertEquals("openai", serverSettings[ServerSettingsStore.AI_PROVIDER])
        assertEquals("sk-secret", serverSettings[ServerSettingsStore.AI_API_KEY])
        assertEquals("true", serverSettings[ServerSettingsStore.DEBUG_MODE])

        // Media, chat turns (with image), and agent tokens moved to `default`.
        val media = assertNotNull(MediaStore(db).forApp(AppSlug.DEFAULT).get("img-1.png"))
        assertContentEquals(byteArrayOf(9, 8, 7), media.bytes)

        val chat = ScreenChatStore(db).forApp(AppSlug.DEFAULT)
        val turns = chat.turns("main", 2)
        assertEquals(1, turns.size)
        assertEquals("make it blue", turns[0].content)
        assertEquals("""{"id":"main","v":2}""", turns[0].screenJson)
        assertContentEquals(byteArrayOf(4, 5, 6), chat.image("main", 2, turns[0].id)!!.bytes)

        val token = assertNotNull(AgentTokenStore(db).use("hash-1"))
        assertEquals("Claude", token.name)

        // AI lessons stay server-wide.
        assertEquals(1, AiLessonStore(db).list().size)

        // Users: editor gets explicit per-app `editor` on `default`; admin & viewer need no row.
        assertNull(apps.roleFor(1, AppSlug.DEFAULT))
        assertEquals("editor", apps.roleFor(2, AppSlug.DEFAULT))
        assertNull(apps.roleFor(3, AppSlug.DEFAULT))

        // Reopening is idempotent.
        val reopened = StoreDatabase.open(file)
        assertEquals(StoreDatabase.SCHEMA_VERSION, reopened.schemaVersion())
        assertEquals("""Acme "Shop"""", AppStore(reopened).default()?.name)
    }

    @Test
    fun `the default app name is the brand's top-level name with JSON escapes decoded`() {
        assertEquals(
            "Café \"Ł\"",
            MigrationV9.extractBrandName(
                """{"logo":{"name":"logo.png"},"name":"Caf\u00e9 \"\u0141\"","primaryColor":"#000"}""",
            ),
        )
        assertNull(MigrationV9.extractBrandName("""{"fonts":[{"name":"Inter"}]}"""))
        assertNull(MigrationV9.extractBrandName("""{"name":7}"""))
        assertNull(MigrationV9.extractBrandName("not json"))
    }

    @Test
    fun `v8 migration falls back to app_name then App when brand is absent`() {
        val withAppName = Files.createTempDirectory("composecast-v8-name").resolve("compose-cast.db")
        createV8Database(withAppName, brandJson = null, appNameSetting = "Fallback App")
        assertEquals("Fallback App", AppStore(StoreDatabase.open(withAppName)).default()?.name)

        val empty = Files.createTempDirectory("composecast-v8-empty").resolve("compose-cast.db")
        createV8Database(empty, brandJson = null, appNameSetting = null)
        assertEquals("App", AppStore(StoreDatabase.open(empty)).default()?.name)
    }

    private companion object {
        val V8_DDL = listOf(
            "CREATE TABLE users (id INTEGER PRIMARY KEY AUTOINCREMENT, email VARCHAR(255) NOT NULL UNIQUE, " +
                "hash VARCHAR(100) NOT NULL, role VARCHAR(16) NOT NULL, last_login_at VARCHAR(40))",
            "CREATE TABLE sessions (id VARCHAR(64) PRIMARY KEY, user_id INTEGER NOT NULL REFERENCES users(id), " +
                "expires_at VARCHAR(40) NOT NULL)",
            "CREATE TABLE screens (id VARCHAR(128) PRIMARY KEY, draft_json TEXT, live_json TEXT, " +
                "updated_at VARCHAR(40) NOT NULL, published_at VARCHAR(40), published_by VARCHAR(255))",
            "CREATE TABLE screen_history (id INTEGER PRIMARY KEY AUTOINCREMENT, screen_id VARCHAR(128) NOT NULL, " +
                "json_text TEXT NOT NULL, published_at VARCHAR(40) NOT NULL, published_by VARCHAR(255) NOT NULL)",
            "CREATE TABLE components (id VARCHAR(128) PRIMARY KEY, draft_json TEXT, live_json TEXT, " +
                "updated_at VARCHAR(40) NOT NULL, published_at VARCHAR(40), published_by VARCHAR(255))",
            "CREATE TABLE component_history (id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "component_id VARCHAR(128) NOT NULL, json_text TEXT NOT NULL, published_at VARCHAR(40) NOT NULL, " +
                "published_by VARCHAR(255) NOT NULL)",
            """CREATE TABLE app_settings ("key" VARCHAR(128) PRIMARY KEY, value TEXT NOT NULL)""",
            "CREATE TABLE media_assets (id VARCHAR(64) PRIMARY KEY, content_type VARCHAR(64) NOT NULL, " +
                "data BLOB NOT NULL, prompt TEXT NOT NULL, created_at VARCHAR(40) NOT NULL)",
            "CREATE TABLE screen_chat_turns (id INTEGER PRIMARY KEY AUTOINCREMENT, screen_id VARCHAR(128) NOT NULL, " +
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
