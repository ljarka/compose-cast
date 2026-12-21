package io.composecast.server.store

import org.jetbrains.exposed.v1.core.statements.StatementType
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.jetbrains.exposed.v1.jdbc.SchemaUtils

/** Schema v10 → v11 migration (T-097, ADR 0065): adds the `app_aliases` table (live links). */
internal object MigrationV11 {
    fun run(tx: JdbcTransaction) {
        SchemaUtils.create(AppAliases)
        tx.exec(
            "PRAGMA user_version = ${StoreDatabase.SCHEMA_VERSION}",
            explicitStatementType = StatementType.UPDATE,
        )
    }
}
