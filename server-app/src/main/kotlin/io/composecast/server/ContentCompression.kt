package io.composecast.server

import io.ktor.http.ContentType
import io.ktor.server.application.install
import io.ktor.server.plugins.compression.Compression
import io.ktor.server.plugins.compression.CompressionConfig
import io.ktor.server.plugins.compression.gzip
import io.ktor.server.plugins.compression.matchContentType
import io.ktor.server.plugins.compression.minimumSize
import io.ktor.server.routing.Route
import io.ktor.server.routing.RouteSelector
import io.ktor.server.routing.RouteSelectorEvaluation
import io.ktor.server.routing.RoutingResolveContext

private const val MIN_COMPRESSED_BYTES = 200L

/**
 * T-102: gzips the documents and JSON of the routes built inside, for clients that accept it. Only
 * these routes, never the whole server: `/admin` pages mix secrets (CSRF tokens) with request input,
 * which compression would leak (BREACH). Request bodies stay as sent, so `/events` keeps its size limit.
 */
internal fun Route.compressed(build: Route.() -> Unit) {
    val child = createChild(CompressionSelector())
    child.install(Compression) {
        mode = CompressionConfig.Mode.CompressResponse
        gzip()
        matchContentType(
            ContentType.Application.OctetStream,
            ContentType.Application.Json,
            ContentType.Text.Plain,
        )
        minimumSize(MIN_COMPRESSED_BYTES)
    }
    child.build()
}

/** A class, not an object: equal selectors would share one child route and install the plugin twice. */
private class CompressionSelector : RouteSelector() {
    override suspend fun evaluate(context: RoutingResolveContext, segmentIndex: Int) =
        RouteSelectorEvaluation.Transparent

    override fun toString() = "(compressed)"
}
