package io.composecast.server.store

import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update

/**
 * Key/value per-app settings (T-007 A5, scoped per app since T-089); values are opaque text
 * (e.g. the brand as `brand.json` text). Server-wide settings live in [ServerSettingsStore].
 */
class SettingsStore(private val database: StoreDatabase, val appId: String = AppSlug.DEFAULT) {
    /** Returns a view of this store scoped to [slug]. */
    fun forApp(slug: String): SettingsStore = SettingsStore(database, slug)

    operator fun get(key: String): String? = database.tx {
        AppSettings.selectAll()
            .where { (AppSettings.appId eq appId) and (AppSettings.key eq key) }
            .singleOrNull()?.get(AppSettings.value)
    }

    operator fun set(key: String, value: String) {
        database.tx {
            val updated = AppSettings.update({ (AppSettings.appId eq appId) and (AppSettings.key eq key) }) {
                it[AppSettings.value] = value
            }
            if (updated == 0) {
                AppSettings.insert {
                    it[AppSettings.appId] = this@SettingsStore.appId
                    it[AppSettings.key] = key
                    it[AppSettings.value] = value
                }
            }
        }
    }

    companion object {
        /** The brand, as the text of a `brand.json` file (`BrandConfig`). */
        const val BRAND = "brand"

        /** Id of the screen served when an app requests `main` (set in admin; defaults to `main`). */
        const val HOME_SCREEN = "home_screen"

        /** The app's bottom navigation bar: `NavigationConfig` JSON (T-086, ADR 0061); absent = none. */
        const val NAVIGATION = "navigation"

        /** Where unhandled app events are posted (T-099, ADR 0067); absent or blank = nowhere. */
        const val EVENT_WEBHOOK_URL = "events.webhookUrl"

        /** One `Name: value` header sent with them; the value may contain `{{secret.NAME}}`. */
        const val EVENT_WEBHOOK_HEADER = "events.webhookHeader"

        /** The admin's order of the Screens list: screen ids, one per line (admin display only). */
        const val SCREEN_ORDER = "screen_order"
    }
}
