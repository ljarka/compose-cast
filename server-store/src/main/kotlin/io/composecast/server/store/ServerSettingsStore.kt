package io.composecast.server.store

import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update

/**
 * Server-wide key/value settings (ADR 0062 §3, T-089): AI providers and `admin.debugMode`,
 * shared across all apps hosted on this server.
 */
class ServerSettingsStore(private val database: StoreDatabase) {
    operator fun get(key: String): String? = database.tx {
        ServerSettings.selectAll().where { ServerSettings.key eq key }.singleOrNull()?.get(ServerSettings.value)
    }

    operator fun set(key: String, value: String) {
        database.tx {
            val updated = ServerSettings.update({ ServerSettings.key eq key }) { it[ServerSettings.value] = value }
            if (updated == 0) {
                ServerSettings.insert {
                    it[ServerSettings.key] = key
                    it[ServerSettings.value] = value
                }
            }
        }
    }

    fun delete(key: String): Boolean = database.tx {
        ServerSettings.deleteWhere { ServerSettings.key eq key } > 0
    }

    companion object {
        const val DEBUG_MODE = "admin.debugMode"

        /** bcrypt hash of the password every client of this server needs (T-100, T-101); absent = open. */
        const val SERVER_PASSWORD_HASH = "play.passwordHash"

        const val AI_PROVIDER = "ai.provider"
        const val AI_BASE_URL = "ai.baseUrl"
        const val AI_MODEL = "ai.model"
        const val AI_API_KEY = "ai.apiKey"

        const val AI_IMAGE_PROVIDER = "ai.image.provider"
        const val AI_IMAGE_BASE_URL = "ai.image.baseUrl"
        const val AI_IMAGE_MODEL = "ai.image.model"
        const val AI_IMAGE_API_KEY = "ai.image.apiKey"

        /** Keys moved from `app_settings` to `server_settings` in the v8 → v9 migration. */
        val MIGRATED_KEYS: Set<String> = setOf(
            DEBUG_MODE,
            AI_PROVIDER,
            AI_BASE_URL,
            AI_MODEL,
            AI_API_KEY,
            AI_IMAGE_PROVIDER,
            AI_IMAGE_BASE_URL,
            AI_IMAGE_MODEL,
            AI_IMAGE_API_KEY,
        )
    }
}
