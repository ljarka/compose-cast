package io.composecast.server.store

import org.jetbrains.exposed.v1.core.statements.StatementType
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.jetbrains.exposed.v1.jdbc.SchemaUtils

/**
 * Schema v9 → v10 migration (T-095): adds the `ai_turn_traces` table for per-turn AI diagnostics
 * and provider probes. Existing v9 tables (apps, screens, chat turns, lessons, tokens) are untouched.
 */
internal object MigrationV10 {
    fun run(tx: JdbcTransaction) {
        SchemaUtils.create(AiTurnTraces)
        tx.exec(
            "PRAGMA user_version = ${StoreDatabase.SCHEMA_VERSION}",
            explicitStatementType = StatementType.UPDATE,
        )
    }
}
