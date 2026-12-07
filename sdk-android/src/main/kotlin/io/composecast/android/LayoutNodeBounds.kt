package io.composecast.android

/**
 * Measured bounds of a visible semantic node in a played [ScreenDocument], in root pixel
 * coordinates. Used by tooling (such as `preview-renderer`) to map preview coordinates back to
 * source components without exposing Remote Compose internals.
 */
public data class LayoutNodeBounds(
    public val contentDescription: String,
    public val left: Int,
    public val top: Int,
    public val right: Int,
    public val bottom: Int,
)
