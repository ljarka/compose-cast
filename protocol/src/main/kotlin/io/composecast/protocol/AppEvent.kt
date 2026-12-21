package io.composecast.protocol

import kotlinx.serialization.Serializable

/**
 * An [Action.Event] nobody handled in the app, sent to `POST [/{slug}]/events` (T-099, ADR 0067).
 * The server forwards it to the app's webhook.
 */
@Serializable
public data class AppEvent(
    public val name: String,
    public val args: Map<String, String> = emptyMap(),
    /** The runtime value of [Action.Event.value], as text. */
    public val value: String? = null,
    /** The screen the event was fired on. */
    public val screen: String? = null,
    /** A random id of this installation (no device or account data): "one vote per phone". */
    public val clientId: String? = null,
) {
    /** What is wrong with this event, or null. */
    public fun problem(): String? = when {
        !NAME.matches(name) -> "name must match ${NAME.pattern}"
        clientId != null && !CLIENT_ID.matches(clientId) -> "clientId must match ${CLIENT_ID.pattern}"
        else -> null
    }

    public companion object {
        /** Largest request body the server accepts. */
        public const val MAX_BYTES: Int = 8 * 1024
        private val NAME = Regex("[A-Za-z0-9_.-]{1,64}")
        private val CLIENT_ID = Regex("[A-Za-z0-9-]{8,64}")
    }
}

/**
 * The answer to an [AppEvent]: what the app does next, chosen by the webhook. Only
 * [Action.Navigate], [Action.Reload] and [Action.OpenUrl]; null = nothing.
 */
@Serializable
public data class AppEventReply(public val action: Action? = null)
