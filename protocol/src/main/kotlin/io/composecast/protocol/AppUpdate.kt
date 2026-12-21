package io.composecast.protocol

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * What an app's address shows right now, sent on `WS [/{slug}]/updates` after connecting and after
 * every change (T-097, ADR 0065).
 *
 * - Another [app] or [screen] than before (a live link was changed): start over from the home screen.
 * - Only another [revision]: something was published (screens, brand, navigation, components, home
 *   screen); refresh what is shown and keep the back stack. Compare for equality, not order.
 */
@Serializable
public data class AppUpdate(
    public val app: String,
    public val revision: Long,
    /** The screen a live link opens instead of the app's home screen. */
    public val screen: String? = null,
) {
    public fun encode(): String = json.encodeToString(serializer(), this)

    /** Whether [other] shows the same app from the same first screen. */
    public fun sameTarget(other: AppUpdate): Boolean = app == other.app && screen == other.screen

    public companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** Null for anything unreadable (a newer server). */
        public fun decode(text: String): AppUpdate? =
            runCatching { json.decodeFromString(serializer(), text) }.getOrNull()
    }
}
