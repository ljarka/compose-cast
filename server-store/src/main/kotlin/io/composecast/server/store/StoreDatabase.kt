package io.composecast.server.store

import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.statements.StatementType
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.nio.file.Path
import kotlin.io.path.createDirectories

/**
 * The admin database: one SQLite file (ADR 0016), usually `$COMPOSECAST_DATA_DIR/compose-cast.db`.
 * Feature modules own their tables and create them with [createTables]; access goes through [tx].
 * Schema evolution is tracked via SQLite's `PRAGMA user_version` (T-053).
 */
class StoreDatabase private constructor(private val database: Database) {
    /** Runs [block] in one transaction (SQLite: serializable, Exposed's default for the dialect). */
    fun <T> tx(block: JdbcTransaction.() -> T): T = transaction(database, statement = block)

    /** Creates missing [tables] (`CREATE TABLE IF NOT EXISTS`); existing data is never touched. */
    fun createTables(vararg tables: Table) = tx { SchemaUtils.create(*tables) }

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

    private fun migrate() = tx {
        val current = exec("PRAGMA user_version", explicitStatementType = StatementType.SELECT) { rs ->
            if (rs.next()) rs.getInt(1) else 0
        } ?: 0
        check(current <= SCHEMA_VERSION) {
            "Database schema version $current is newer than supported version $SCHEMA_VERSION; upgrade the server"
        }
        if (current < 1) {
            SchemaUtils.create(Screens, ScreenHistory, Components, ComponentHistory, AppSettings, Users, Sessions)
            exec("PRAGMA user_version = 1", explicitStatementType = StatementType.UPDATE)
        }
        if (current < 2) {
            val hasLastLogin = exec("PRAGMA table_info(users)", explicitStatementType = StatementType.SELECT) { rs ->
                var found = false
                while (rs.next()) {
                    if (rs.getString("name") == "last_login_at") found = true
                }
                found
            } ?: false
            if (!hasLastLogin) {
                exec(
                    "ALTER TABLE users ADD COLUMN last_login_at VARCHAR(40)",
                    explicitStatementType = StatementType.UPDATE,
                )
            }
            exec("PRAGMA user_version = 2", explicitStatementType = StatementType.UPDATE)
        }
        if (current < 3) {
            SchemaUtils.create(MediaAssets)
            exec("PRAGMA user_version = 3", explicitStatementType = StatementType.UPDATE)
        }
        if (current < 4) {
            SchemaUtils.create(ScreenChatTurns) // T-079: phone authoring chat
            exec("PRAGMA user_version = 4", explicitStatementType = StatementType.UPDATE)
        }
        if (current < 5) {
            // T-079: each chat turn keeps its screen (a preview per turn). A table created by v4 in
            // this same run already has the column.
            if (!hasColumn("screen_chat_turns", "screen_json")) {
                exec(
                    "ALTER TABLE screen_chat_turns ADD COLUMN screen_json TEXT",
                    explicitStatementType = StatementType.UPDATE,
                )
            }
            exec("PRAGMA user_version = 5", explicitStatementType = StatementType.UPDATE)
        }
        if (current < 6) {
            SchemaUtils.create(AiLessons) // T-080: lessons of the screen AI
            exec("PRAGMA user_version = 6", explicitStatementType = StatementType.UPDATE)
        }
        if (current < 7) {
            // T-083: inspiration images in the phone chat. A table created by v4 in this run has them.
            if (!hasColumn("screen_chat_turns", "image")) {
                exec(
                    "ALTER TABLE screen_chat_turns ADD COLUMN image BLOB",
                    explicitStatementType = StatementType.UPDATE,
                )
                exec(
                    "ALTER TABLE screen_chat_turns ADD COLUMN image_mime VARCHAR(32)",
                    explicitStatementType = StatementType.UPDATE,
                )
            }
            exec("PRAGMA user_version = 7", explicitStatementType = StatementType.UPDATE)
        }
        if (current < 8) {
            SchemaUtils.create(AgentTokens) // T-084: personal agent tokens for MCP clients
            exec("PRAGMA user_version = 8", explicitStatementType = StatementType.UPDATE)
        }
    }

    private fun JdbcTransaction.hasColumn(table: String, column: String): Boolean =
        exec("PRAGMA table_info($table)", explicitStatementType = StatementType.SELECT) { rs ->
            var found = false
            while (rs.next()) {
                if (rs.getString("name") == column) found = true
            }
            found
        } ?: false

    companion object {
        const val SCHEMA_VERSION: Int = 8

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
            return StoreDatabase(database).also { it.migrate() }
        }
    }
}
