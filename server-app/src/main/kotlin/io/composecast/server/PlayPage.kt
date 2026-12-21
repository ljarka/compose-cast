package io.composecast.server

import io.composecast.server.admin.RcPlayerAssets
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.header
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get

/*
 * `GET [/{slug}]/play` (T-098, ADR 0066): the app in a browser. A small client in plain JavaScript
 * (`play/play.js`) that uses the same public endpoints as sdk-android and plays the documents with
 * the community Wasm player. A preview, not a supported client (ADR 0022). It is as public as the
 * app's screens and uses no cookies, so any site may frame it.
 */

private val html: String by lazy { resource("/play/play.html").replace("%PLAYER%", RcPlayerAssets.VERSION) }

internal suspend fun ApplicationCall.respondPlayPage() {
    playHeaders("no-cache")
    respondText(html, ContentType.Text.Html)
}

/** The page's own files and the Wasm player, shared by all apps. */
internal fun Route.playAssets() {
    get("/play/play.js") {
        call.playHeaders("no-cache")
        call.respondText(resource("/play/play.js"), ContentType.Text.JavaScript)
    }
    // The SDK's icon vectors as SVG paths, also used by the admin's phone preview.
    get("/play/icons.json") {
        call.playHeaders("public, max-age=86400")
        call.respondText(resource("/chrome-icons.json"), ContentType.Application.Json)
    }
    get("/play/player/{path...}") {
        // The page asks for `/play/player/<version>/…`: a new player has new addresses.
        call.playHeaders("public, max-age=86400")
        RcPlayerAssets.respond(call)
    }
}

private fun ApplicationCall.playHeaders(cacheControl: String) {
    response.header(HttpHeaders.CacheControl, cacheControl)
    response.header("X-Content-Type-Options", "nosniff")
    response.header("Referrer-Policy", "no-referrer")
    response.header(
        "Content-Security-Policy",
        "default-src 'self' 'unsafe-inline' 'wasm-unsafe-eval' blob: data:; " +
            "connect-src 'self' ws: wss: blob: data: https://fonts.gstatic.com; " +
            "font-src 'self' blob: data: https://fonts.gstatic.com",
    )
}

private fun resource(path: String): String =
    requireNotNull(LiveScreens::class.java.getResource(path)) { path }.readText()
