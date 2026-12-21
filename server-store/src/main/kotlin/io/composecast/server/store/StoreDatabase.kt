package io.composecast.server.store

import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.statements.StatementType
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.nio.file.Path
import java.time.Instant
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.io.path.createDirectories

/**
 * The admin database: one SQLite file (ADR 0016), usually `$COMPOSECAST_DATA_DIR/compose-cast.db`.
 * Feature modules own their tables and create them with [createTables]; access goes through [tx].
 * Schema evolution is tracked via SQLite's `PRAGMA user_version` (T-053).
 */
class StoreDatabase private constructor(private val database: Database, private val file: Path) {
    /** Runs [block] in one transaction (SQLite: serializable, Exposed's default for the dialect). */
    fun <T> tx(block: JdbcTransaction.() -> T): T = transaction(database, statement = block)

    /** Creates missing [tables] (`CREATE TABLE IF NOT EXISTS`); existing data is never touched. */
    fun createTables(vararg tables: Table) = tx { SchemaUtils.create(*tables) }

    /**
     * True when [open] created this database (no `screens` table before): the only time seeding the
     * first app from files (`importIfEmpty`) is right. An existing database is never re-seeded, even
     * with 0 apps or an empty default app (review fix after T-093).
     */
    var createdFresh: Boolean = false
        private set

    /**
     * [AppStore]'s cache of the apps table, shared by every [AppStore] of this database (public
     * routes and live feeds look an app up on every request and tick). [appsVersion] grows on each
     * change; a list is only served while it was read at the current version.
     */
    internal val appsVersion = AtomicLong()
    internal val appsCache = AtomicReference<Pair<Long, List<AppStore.App>>?>(null)

    /** The same cache for live links, invalidated by the same [appsVersion]. */
    internal val aliasesCache = AtomicReference<Pair<Long, List<AppStore.Alias>>?>(null)

    /** Lightweight readiness probe for `/health` (T-054). */
    fun ping(): Boolean = tx {
        exec("SELECT 1", explicitStatementType = StatementType.SELECT) { rs -> rs.next() } ?: false
    }

    /** Current SQLite `PRAGMA user_version`. */
    fun schemaVersion(): Int = tx {
        exec("PRAGMA user_version", explicitStatementType = StatementType.SELECT) { rs ->
            if (rs.next()) rs.getInt(1) else 0
        } ?: 0
    }

    private fun migrate() {
        val state = tx {
            val current = exec("PRAGMA user_version", explicitStatementType = StatementType.SELECT) { rs ->
                if (rs.next()) rs.getInt(1) else 0
            } ?: 0
            check(current <= SCHEMA_VERSION) {
                "Database schema version $current is newer than supported version $SCHEMA_VERSION; upgrade the server"
            }
            if (current == SCHEMA_VERSION) return@tx MigrationState.UP_TO_DATE

            val hasScreens = hasTable("screens")
            if (!hasScreens) {
                createFresh()
                return@tx MigrationState.CREATED
            }
            val alreadyV9 = hasColumn("screens", "app_id") && hasColumn("screen_chat_turns", "app_id")
            if (alreadyV9) {
                // Covers v9/v10 → v11 upgrades and pre-versioned (user_version = 0) test databases.
                ensureV9Tables()
                MigrationV10.run(this)
                MigrationV11.run(this)
                return@tx MigrationState.UP_TO_DATE
            }
            migratePreV9(current)
            MigrationState.NEEDS_V9_REBUILD
        }
        createdFresh = state == MigrationState.CREATED
        if (state == MigrationState.NEEDS_V9_REBUILD) {
            MigrationV9.run(file)
            tx {
                MigrationV10.run(this)
                MigrationV11.run(this)
            }
        }
    }

    private fun JdbcTransaction.createFresh() {
        ensureV9Tables()
        SchemaUtils.create(AiTurnTraces, AppAliases)
        if (Apps.selectAll().empty()) {
            Apps.insert {
                it[id] = AppSlug.DEFAULT
                it[name] = "App"
                it[isDefault] = true
                it[createdAt] = Instant.now().toString()
                it[createdBy] = null
            }
        }
        exec("PRAGMA user_version = $SCHEMA_VERSION", explicitStatementType = StatementType.UPDATE)
    }

    private fun JdbcTransaction.ensureV9Tables() {
        SchemaUtils.create(
            Users,
            Sessions,
            Apps,
            AppMembers,
            ServerSettings,
            Screens,
            ScreenHistory,
            Components,
            ComponentHistory,
            AppSettings,
            MediaAssets,
            ScreenChatTurns,
            AiLessons,
            AgentTokens,
        )
    }

    /** Brings any existing v0–v7 database up to v8 so [MigrationV9] has a uniform starting schema. */
    private fun JdbcTransaction.migratePreV9(current: Int) {
        if (current < 2 && !hasColumn("users", "last_login_at")) {
            exec("ALTER TABLE users ADD COLUMN last_login_at VARCHAR(40)", explicitStatementType = StatementType.UPDATE)
        }
        if (current < 3 && !hasTable("media_assets")) {
            exec(
                """
                CREATE TABLE media_assets (
                    id VARCHAR(64) PRIMARY KEY,
                    content_type VARCHAR(64) NOT NULL,
                    data BLOB NOT NULL,
                    prompt TEXT NOT NULL,
                    created_at VARCHAR(40) NOT NULL
                )
                """.trimIndent(),
                explicitStatementType = StatementType.CREATE,
            )
        }
        if (current < 4 && !hasTable("screen_chat_turns")) {
            exec(
                """
                CREATE TABLE screen_chat_turns (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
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
                explicitStatementType = StatementType.CREATE,
            )
        }
        if (current < 5 && !hasColumn("screen_chat_turns", "screen_json")) {
            exec(
                "ALTER TABLE screen_chat_turns ADD COLUMN screen_json TEXT",
                explicitStatementType = StatementType.UPDATE,
            )
        }
        if (current < 6) {
            SchemaUtils.create(AiLessons)
        }
        if (current < 7 && !hasColumn("screen_chat_turns", "image")) {
            exec("ALTER TABLE screen_chat_turns ADD COLUMN image BLOB", explicitStatementType = StatementType.UPDATE)
            exec(
                "ALTER TABLE screen_chat_turns ADD COLUMN image_mime VARCHAR(32)",
                explicitStatementType = StatementType.UPDATE,
            )
        }
        if (current < 8 && !hasTable("agent_tokens")) {
            exec(
                """
                CREATE TABLE agent_tokens (
                    id VARCHAR(64) PRIMARY KEY,
                    user_id INTEGER NOT NULL REFERENCES users(id),
                    name VARCHAR(64) NOT NULL,
                    role VARCHAR(16) NOT NULL,
                    prefix VARCHAR(16) NOT NULL,
                    created_at VARCHAR(40) NOT NULL,
                    expires_at VARCHAR(40),
                    last_used_at VARCHAR(40)
                )
                """.trimIndent(),
                explicitStatementType = StatementType.CREATE,
            )
        }
        exec("PRAGMA user_version = 8", explicitStatementType = StatementType.UPDATE)
    }

    private fun JdbcTransaction.hasTable(table: String): Boolean = exec(
        "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = '$table'",
        explicitStatementType = StatementType.SELECT,
    ) { rs -> rs.next() } ?: false

    private fun JdbcTransaction.hasColumn(table: String, column: String): Boolean =
        exec("PRAGMA table_info($table)", explicitStatementType = StatementType.SELECT) { rs ->
            var found = false
            while (rs.next()) {
                if (rs.getString("name") == column) found = true
            }
            found
        } ?: false

    private enum class MigrationState { UP_TO_DATE, CREATED, NEEDS_V9_REBUILD }

    companion object {
        const val SCHEMA_VERSION: Int = 11

        fun open(file: Path): StoreDatabase {
            file.toAbsolutePath().parent?.createDirectories()
            val database = Database.connect(
                url = "jdbc:sqlite:${file.toAbsolutePath()}",
                driver = "org.sqlite.JDBC",
                setupConnection = { connection ->
                    connection.createStatement().use {
                        // A reader never blocks the writer; wait instead of failing on a busy file.
                        it.execute("PRAGMA journal_mode = WAL")
                        it.execute("PRAGMA busy_timeout = 5000")
                        it.execute("PRAGMA foreign_keys = ON")
                    }
                },
            )
            return StoreDatabase(database, file).also { it.migrate() }
        }
    }
}
