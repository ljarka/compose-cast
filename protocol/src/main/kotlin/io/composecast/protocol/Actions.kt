package io.composecast.protocol

/** Wire type names of [Action]s, used by [ActionCodec]. Elsewhere use the [Action] types directly. */
public object Actions {
    /** Navigate to a server-driven screen. */
    public const val NAVIGATE: String = "navigate"

    /** Open a URL in the system browser or the app registered for it. */
    public const val OPEN_URL: String = "open_url"

    /** Reload the current screen from the server. */
    public const val RELOAD: String = "reload"

    /** Fire an analytics event; the app decides where to send it. */
    public const val TRACK: String = "track"

    /** Host-defined behavior; payload is passed through unchanged. */
    public const val CUSTOM: String = "custom"

    /** Typed app event for mixed apps (T-068, ADR 0042); the app decides what it means. */
    public const val EVENT: String = "event"

    /** On-device: toggle animated visibility of a target group. */
    public const val TOGGLE: String = "toggle"

    /** On-device: show a target visibility group. */
    public const val SHOW: String = "show"

    /** On-device: hide a target visibility group. */
    public const val HIDE: String = "hide"
}

/**
 * Draft previews (ADR 0027, 0030): screen ids `__preview-<128-bit hex>`, served only while an
 * admin keeps the preview open. Apps mark them as previews; real screen ids never use the prefix.
 */
public object PreviewIds {
    public const val PREFIX: String = "__preview-"

    public fun isPreview(id: String): Boolean = id.startsWith(PREFIX)
}

/** HTTP request/response header names used by the Compose Cast protocol. */
public object Headers {
    /**
     * RC player version the SDK was built with (T-072), sent on every `/screens/{id}` request;
     * compatibility checks.
     */
    public const val PLAYER_VERSION: String = "X-Composecast-Player-Version"

    /** Player's `CoreDocument.DOCUMENT_API_LEVEL` (T-004). */
    public const val RC_API_LEVEL: String = "X-Composecast-Rc-Api-Level"

    /** Bitmask of Remote Compose profiles supported by the player (T-004). */
    public const val RC_PROFILES: String = "X-Composecast-Rc-Profiles"

    /** Screen title sent with `GET /screens/{id}`; UTF-8, percent-encoded (URL encoding). */
    public const val SCREEN_TITLE: String = "X-Composecast-Screen-Title"

    /**
     * The screen's native chrome (T-086, ADR 0061): [ScreenChrome] JSON, UTF-8, percent-encoded (URL
     * encoding), sent with `GET /screens/{id}` only when it differs from [ScreenChrome.DEFAULT].
     */
    public const val SCREEN_CHROME: String = "X-Composecast-Screen-Chrome"

    /**
     * Sent with `GET /screens/{id}` of a live screen (T-047, ADR 0029): its `everyMs`. The app then
     * opens `/screens/{id}/live` (WebSocket, same query and headers) to receive updates.
     */
    public const val LIVE: String = "X-Composecast-Live"

    /**
     * Sent by clients that load images themselves instead of embedding them in the document (ADR 0049):
     * - `"1"`: server emits `USER:image:<url>` 1×1 placeholders (Coil + `setUserLocalBitmap` on AndroidX)
     * - `"url"`: server emits 1×1 `ENCODING_URL` bitmaps with absolute URLs (`rc-players` on iOS)
     * Absent: server embeds image bytes in the document (default for `preview-renderer` and older clients).
     */
    public const val CLIENT_IMAGES: String = "X-Composecast-Client-Images"

    /**
     * The server's password (T-101, ADR 0069), UTF-8, percent-encoded (URL encoding), on every request.
     * A locked server answers 401 without it.
     */
    public const val PASSWORD: String = "X-Composecast-Password"
}
