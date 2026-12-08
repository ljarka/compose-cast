package io.composecast.server.admin

import java.net.URLEncoder

/** A path segment or query value for admin links (spaces as `%20`, not `+`). */
internal fun String.urlEncoded(): String = URLEncoder.encode(this, Charsets.UTF_8).replace("+", "%20")
