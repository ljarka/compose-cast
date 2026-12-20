package io.composecast.server.store

import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager
import java.time.Instant

/**
 * Schema v8 → v9 migration (ADR 0062, T-089): introduces `apps`, `app_members`, `server_settings`,
 * and scopes every per-app table by `app_id`.
 *
 * SQLite cannot `ALTER TABLE` to change a primary key, so tables whose PK changes are rebuilt
 * (`CREATE new → INSERT SELECT → DROP → RENAME`) with `PRAGMA foreign_keys = OFF` set *outside*
 * the transaction (SQLite ignores the pragma inside a transaction), followed by
 * `PRAGMA foreign_key_check` after re-enabling foreign keys.
 */
internal object MigrationV9 {
    private val BRAND_NAME_REGEX = Regex(""""name"\s*:\s*"((?:[^"\\]|\\.)*)"""")

    fun run(file: Path) {
        DriverManager.getConnection("jdbc:sqlite:${file.toAbsolutePath()}").use { conn ->
            conn.exec("PRAGMA busy_timeout = 5000")
            conn.exec("PRAGMA foreign_keys = OFF")
            conn.autoCommit = false
            try {
                migrateInTransaction(conn)
                conn.commit()
            } catch (e: Exception) {
                runCatching { conn.rollback() }
                throw e
            } finally {
                conn.autoCommit = true
                conn.exec("PRAGMA foreign_keys = ON")
            }
            verifyForeignKeys(conn)
        }
    }

    private fun migrateInTransaction(conn: Connection) {
        val defaultName = resolveDefaultAppName(conn)
        val now = Instant.now().toString()

        createNewTables(conn)
        seedDefaultApp(conn, defaultName, now)
        if (!conn.hasColumn("app_settings", "app_id")) {
            migrateServerSettings(conn)
            migrateEditorMemberships(conn)
        }

        if (!conn.hasColumn("screens", "app_id")) rebuildDocuments(conn, "screens")
        if (!conn.hasColumn("screen_history", "app_id")) rebuildHistory(conn, "screen_history", "screen_id")
        if (!conn.hasColumn("components", "app_id")) rebuildDocuments(conn, "components")
        if (!conn.hasColumn("component_history", "app_id")) rebuildHistory(conn, "component_history", "component_id")
        if (!conn.hasColumn("app_settings", "app_id")) rebuildAppSettings(conn)
        if (!conn.hasColumn("agent_tokens", "app_id")) rebuildAgentTokens(conn)
        if (!conn.hasColumn("media_assets", "app_id")) rebuildMediaAssets(conn)
        if (!conn.hasColumn("screen_chat_turns", "app_id")) rebuildScreenChatTurns(conn)

        conn.exec("PRAGMA user_version = ${StoreDatabase.SCHEMA_VERSION}")
    }

    private fun createNewTables(conn: Connection) {
        conn.exec(
            """
            CREATE TABLE IF NOT EXISTS apps (
                id VARCHAR(32) PRIMARY KEY,
                name VARCHAR(128) NOT NULL,
                is_default BOOLEAN NOT NULL DEFAULT 0,
                created_at VARCHAR(40) NOT NULL,
                created_by VARCHAR(255)
            )
            """.trimIndent(),
        )
        conn.exec(
            """
            CREATE TABLE IF NOT EXISTS app_members (
                app_id VARCHAR(32) NOT NULL REFERENCES apps(id),
                user_id INTEGER NOT NULL REFERENCES users(id),
                role VARCHAR(16) NOT NULL,
                PRIMARY KEY (app_id, user_id)
            )
            """.trimIndent(),
        )
        conn.exec(
            """
            CREATE TABLE IF NOT EXISTS server_settings (
                "key" VARCHAR(128) PRIMARY KEY,
                value TEXT NOT NULL
            )
            """.trimIndent(),
        )
    }

    private fun seedDefaultApp(conn: Connection, name: String, now: String) {
        conn.prepareStatement(
            "INSERT OR IGNORE INTO apps (id, name, is_default, created_at, created_by) VALUES (?, ?, 1, ?, NULL)",
        ).use { ps ->
            ps.setString(1, AppSlug.DEFAULT)
            ps.setString(2, name)
            ps.setString(3, now)
            ps.executeUpdate()
        }
    }

    private fun migrateServerSettings(conn: Connection) {
        val placeholders = ServerSettingsStore.MIGRATED_KEYS.joinToString(",") { "'$it'" }
        conn.exec(
            """
            INSERT OR REPLACE INTO server_settings ("key", value)
            SELECT "key", value FROM app_settings WHERE "key" IN ($placeholders)
            """.trimIndent(),
        )
        // Drop migrated server-wide keys and redundant `app.name` (now `apps.name`).
        conn.exec("""DELETE FROM app_settings WHERE "key" IN ($placeholders, 'app.name')""")
    }

    private fun migrateEditorMemberships(conn: Connection) {
        conn.prepareStatement(
            """
            INSERT OR IGNORE INTO app_members (app_id, user_id, role)
            SELECT ?, id, 'editor' FROM users WHERE role = 'editor'
            """.trimIndent(),
        ).use { ps ->
            ps.setString(1, AppSlug.DEFAULT)
            ps.executeUpdate()
        }
    }

    private fun rebuildDocuments(conn: Connection, table: String) {
        val tmp = "${table}_v9"
        conn.exec(
            """
            CREATE TABLE $tmp (
                app_id VARCHAR(32) NOT NULL REFERENCES apps(id),
                id VARCHAR(128) NOT NULL,
                draft_json TEXT,
                live_json TEXT,
                updated_at VARCHAR(40) NOT NULL,
                published_at VARCHAR(40),
                published_by VARCHAR(255),
                PRIMARY KEY (app_id, id)
            )
            """.trimIndent(),
        )
        conn.exec(
            """
            INSERT INTO $tmp (app_id, id, draft_json, live_json, updated_at, published_at, published_by)
            SELECT '${AppSlug.DEFAULT}', id, draft_json, live_json, updated_at, published_at, published_by
            FROM $table
            """.trimIndent(),
        )
        conn.exec("DROP TABLE $table")
        conn.exec("ALTER TABLE $tmp RENAME TO $table")
    }

    private fun rebuildHistory(conn: Connection, table: String, idCol: String) {
        val tmp = "${table}_v9"
        conn.exec(
            """
            CREATE TABLE $tmp (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                app_id VARCHAR(32) NOT NULL REFERENCES apps(id),
                $idCol VARCHAR(128) NOT NULL,
                json_text TEXT NOT NULL,
                published_at VARCHAR(40) NOT NULL,
                published_by VARCHAR(255) NOT NULL
            )
            """.trimIndent(),
        )
        conn.exec(
            """
            INSERT INTO $tmp (id, app_id, $idCol, json_text, published_at, published_by)
            SELECT id, '${AppSlug.DEFAULT}', $idCol, json_text, published_at, published_by
            FROM $table
            """.trimIndent(),
        )
        conn.exec("DROP TABLE $table")
        conn.exec("ALTER TABLE $tmp RENAME TO $table")
        conn.exec("CREATE INDEX IF NOT EXISTS ${table}_app_id_$idCol ON $table (app_id, $idCol)")
    }

    private fun rebuildAppSettings(conn: Connection) {
        conn.exec(
            """
            CREATE TABLE app_settings_v9 (
                app_id VARCHAR(32) NOT NULL REFERENCES apps(id),
                "key" VARCHAR(128) NOT NULL,
                value TEXT NOT NULL,
                PRIMARY KEY (app_id, "key")
            )
            """.trimIndent(),
        )
        conn.exec(
            """
            INSERT INTO app_settings_v9 (app_id, "key", value)
            SELECT '${AppSlug.DEFAULT}', "key", value FROM app_settings
            """.trimIndent(),
        )
        conn.exec("DROP TABLE app_settings")
        conn.exec("ALTER TABLE app_settings_v9 RENAME TO app_settings")
    }

    private fun rebuildAgentTokens(conn: Connection) {
        conn.exec(
            """
            CREATE TABLE agent_tokens_v9 (
                id VARCHAR(64) PRIMARY KEY,
                app_id VARCHAR(32) NOT NULL DEFAULT '${AppSlug.DEFAULT}',
                user_id INTEGER NOT NULL REFERENCES users(id),
                name VARCHAR(64) NOT NULL,
                role VARCHAR(16) NOT NULL,
                prefix VARCHAR(16) NOT NULL,
                created_at VARCHAR(40) NOT NULL,
                expires_at VARCHAR(40),
                last_used_at VARCHAR(40)
            )
            """.trimIndent(),
        )
        conn.exec(
            """
            INSERT INTO agent_tokens_v9 (id, app_id, user_id, name, role, prefix, created_at, expires_at, last_used_at)
            SELECT id, '${AppSlug.DEFAULT}', user_id, name, role, prefix, created_at, expires_at, last_used_at
            FROM agent_tokens
            """.trimIndent(),
        )
        conn.exec("DROP TABLE agent_tokens")
        conn.exec("ALTER TABLE agent_tokens_v9 RENAME TO agent_tokens")
        conn.exec("CREATE INDEX IF NOT EXISTS agent_tokens_app_id ON agent_tokens (app_id)")
        conn.exec("CREATE INDEX IF NOT EXISTS agent_tokens_user_id ON agent_tokens (user_id)")
    }

    private fun rebuildMediaAssets(conn: Connection) {
        conn.exec(
            """
            CREATE TABLE media_assets_v9 (
                app_id VARCHAR(32) NOT NULL REFERENCES apps(id),
                id VARCHAR(64) NOT NULL,
                content_type VARCHAR(64) NOT NULL,
                data BLOB NOT NULL,
                prompt TEXT NOT NULL,
                created_at VARCHAR(40) NOT NULL,
                PRIMARY KEY (app_id, id)
            )
            """.trimIndent(),
        )
        conn.exec(
            """
            INSERT INTO media_assets_v9 (app_id, id, content_type, data, prompt, created_at)
            SELECT '${AppSlug.DEFAULT}', id, content_type, data, prompt, created_at
            FROM media_assets
            """.trimIndent(),
        )
        conn.exec("DROP TABLE media_assets")
        conn.exec("ALTER TABLE media_assets_v9 RENAME TO media_assets")
    }

    private fun rebuildScreenChatTurns(conn: Connection) {
        conn.exec(
            """
            CREATE TABLE screen_chat_turns_v9 (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                app_id VARCHAR(32) NOT NULL REFERENCES apps(id),
                screen_id VARCHAR(128) NOT NULL,
                user_id INTEGER NOT NULL,
                role VARCHAR(16) NOT NULL,
                content TEXT NOT NULL,
                suggestions TEXT,
                problems TEXT,
                undo TEXT,
                undone BOOLEAN NOT NULL DEFAULT 0,
                screen_json TEXT,
                image BLOB,
                image_mime VARCHAR(32),
                created_at VARCHAR(40) NOT NULL
            )
            """.trimIndent(),
        )
        conn.exec(
            """
            INSERT INTO screen_chat_turns_v9 (
                id, app_id, screen_id, user_id, role, content, suggestions,
                problems, undo, undone, screen_json, image, image_mime, created_at
            )
            SELECT
                id, '${AppSlug.DEFAULT}', screen_id, user_id, role, content, suggestions,
                problems, undo, undone, screen_json, image, image_mime, created_at
            FROM screen_chat_turns
            """.trimIndent(),
        )
        conn.exec("DROP TABLE screen_chat_turns")
        conn.exec("ALTER TABLE screen_chat_turns_v9 RENAME TO screen_chat_turns")
        conn.exec(
            "CREATE INDEX IF NOT EXISTS screen_chat_turns_app_id_screen_id_user_id " +
                "ON screen_chat_turns (app_id, screen_id, user_id)",
        )
    }

    private fun resolveDefaultAppName(conn: Connection): String {
        val brandJson = querySetting(conn, SettingsStore.BRAND)
        val fromBrand = brandJson?.let(::extractBrandName)?.takeIf { it.isNotBlank() }
        if (fromBrand != null) return fromBrand
        val fromAppName = querySetting(conn, "app.name")?.trim()?.takeIf { it.isNotEmpty() }
        return fromAppName ?: "App"
    }

    private fun querySetting(conn: Connection, key: String): String? =
        conn.prepareStatement("""SELECT value FROM app_settings WHERE "key" = ?""").use { ps ->
            ps.setString(1, key)
            ps.executeQuery().use { rs -> if (rs.next()) rs.getString(1) else null }
        }

    internal fun extractBrandName(brandJson: String): String? {
        val raw = BRAND_NAME_REGEX.find(brandJson)?.groupValues?.get(1) ?: return null
        return buildString(raw.length) {
            var i = 0
            while (i < raw.length) {
                if (raw[i] == '\\' && i + 1 < raw.length) {
                    when (val next = raw[i + 1]) {
                        '"', '\\', '/' -> append(next)
                        'n' -> append('\n')
                        't' -> append('\t')
                        'r' -> append('\r')
                        else -> append(next)
                    }
                    i += 2
                } else {
                    append(raw[i])
                    i++
                }
            }
        }.trim()
    }

    private fun verifyForeignKeys(conn: Connection) {
        conn.createStatement().use { st ->
            st.executeQuery("PRAGMA foreign_key_check").use { rs ->
                if (rs.next()) {
                    val table = rs.getString(1)
                    val rowId = rs.getString(2)
                    val parent = rs.getString(3)
                    error("Foreign key violation after v9 migration: table=$table rowid=$rowId parent=$parent")
                }
            }
        }
    }

    private fun Connection.hasColumn(table: String, column: String): Boolean = createStatement().use { st ->
        st.executeQuery("PRAGMA table_info($table)").use { rs ->
            while (rs.next()) {
                if (rs.getString("name") == column) return true
            }
            false
        }
    }

    private fun Connection.exec(sql: String) {
        createStatement().use { it.execute(sql) }
    }
}
