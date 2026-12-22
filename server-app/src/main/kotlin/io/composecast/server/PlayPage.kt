package io.composecast.server

import io.composecast.server.admin.RcPlayerAssets
import io.composecast.server.admin.ServerPassword
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.plugins.origin
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.header
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * `GET [/{slug}]/play` (T-098, ADR 0066): the app in a browser. A small client in plain JavaScript
 * (`play/play.js`) that uses the same public endpoints as sdk-android and plays the documents with
 * the community Wasm player. A preview, not a supported client (ADR 0022). Any site may frame it. A server
 * admin may lock it with a password (T-100, ADR 0069): the page then carries a pass
 * for the app's endpoints, because a frame on another site has no cookies.
 */

private val html: String by lazy { resource("/play/play.html").replace("%PLAYER%", RcPlayerAssets.VERSION) }

private const val PASS_COOKIE = "composecast_play"
private val PASS = Regex("[0-9]{1,19}\\.[0-9a-f]{64}")

/** `GET …/play`: the page, or the password form (401) when it is locked. */
internal suspend fun ApplicationCall.respondPlay(password: ServerPassword?) {
    val pass = request.cookies[PASS_COOKIE]
    val open = password == null || withContext(Dispatchers.IO) { password.accepts(pass) }
    if (open) respondPlayPage(pass) else respondUnlockPage(HttpStatusCode.Unauthorized)
}

/**
 * `POST …/play` with the password answers with the page itself, not a redirect: in a frame on another
 * site the browser drops the cookie, which only saves typing the password again elsewhere.
 */
internal suspend fun ApplicationCall.unlockPlay(password: ServerPassword?) {
    val typed = receiveParameters()["password"].orEmpty()
    val forwardedFor = request.headers[HttpHeaders.XForwardedFor]
    val result = withContext(Dispatchers.IO) {
        password?.unlock(typed, request.origin.remoteAddress, forwardedFor) ?: ServerPassword.Result.Open
    }
    when (result) {
        ServerPassword.Result.Open -> respondPlayPage()
        ServerPassword.Result.Wrong -> respondUnlockPage(HttpStatusCode.Unauthorized, "Wrong password.")
        ServerPassword.Result.Limited ->
            respondUnlockPage(HttpStatusCode.TooManyRequests, "Too many attempts. Try again later.")
        is ServerPassword.Result.Pass -> {
            response.cookies.append(
                name = PASS_COOKIE,
                value = result.value,
                maxAge = ServerPassword.PASS_TTL.seconds,
                path = "/",
                secure = request.headers[HttpHeaders.XForwardedProto] == "https",
                httpOnly = true,
                extensions = mapOf("SameSite" to "Lax"),
            )
            respondPlayPage(result.value)
        }
    }
}

private suspend fun ApplicationCall.respondUnlockPage(status: HttpStatusCode, error: String? = null) {
    playHeaders("no-store")
    val alert = error?.let { """<p role="alert">$it</p>""" }.orEmpty()
    respondText(resource("/play/unlock.html").replace("%ERROR%", alert), ContentType.Text.Html, status)
}

private suspend fun ApplicationCall.respondPlayPage(pass: String? = null) {
    // Not kept by the browser: after a password change it must ask again.
    playHeaders("no-store")
    // Only digits, a dot and hex are a pass; an open server ignores whatever the cookie holds.
    val safe = pass?.takeIf(PASS::matches).orEmpty()
    respondText(html.replace("%PASS%", safe), ContentType.Text.Html)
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
