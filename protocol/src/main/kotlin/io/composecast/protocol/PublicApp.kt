package io.composecast.protocol

import kotlinx.serialization.Serializable

/** Public summary of one app hosted by a compose-cast server (`GET /apps`, ADR 0062 §6, T-090). */
@Serializable
public data class PublicApp(
    public val slug: String,
    public val name: String,
    public val default: Boolean,
    public val url: String,
    /** Set for a live link (ADR 0065): the slug of the app it shows right now. */
    public val aliasOf: String? = null,
)
