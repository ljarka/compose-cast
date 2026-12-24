package io.composecast.server

import io.composecast.protocol.BrandConfig
import io.composecast.protocol.ChromeJson
import io.composecast.protocol.ErrorResponse
import io.composecast.protocol.Headers
import io.composecast.protocol.PublicApp
import io.composecast.protocol.ScreenChrome
import io.composecast.protocol.VersionInfo
import io.composecast.server.admin.ServerPassword
import io.composecast.server.sdk.ImageMode
import io.composecast.server.sdk.RemoteScreen
import io.composecast.server.sdk.RenderContext
import io.composecast.server.store.AppSlug
import io.ktor.http.CacheControl
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.plugins.origin
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingCall
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URLEncoder

fun Application.configureRouting(
    screens: LiveScreens,
    healthCheck: () -> Boolean = { true },
    events: EventForwarder = EventForwarder(),
    serverPassword: ServerPassword? = null,
    serverVersion: String = serverVersion(),
) {
    val hub = LiveScreenHub.of(this, screens)
    routing {
        get("/health") {
            val healthy = runCatching { withContext(Dispatchers.IO) { healthCheck() } }.getOrDefault(false)
            if (healthy) {
                call.respondText("ok")
            } else {
                call.respond(HttpStatusCode.ServiceUnavailable, ErrorResponse("unhealthy", "Service is not ready"))
            }
        }
        get("/version") {
            call.respond(VersionInfo(serverVersion = serverVersion, protocolVersion = "1.0"))
        }
        passwordProtected(serverPassword) {
            // Public list of apps hosted by this server (ADR 0062 §6, T-090).
            get("/apps") {
                val base = ConnectPage.serverUrl(call) ?: return@get call.respond(HttpStatusCode.BadRequest)
                call.response.header(HttpHeaders.CacheControl, "no-cache")
                call.respond(
                    screens.apps().map { app ->
                        PublicApp(app.slug, app.name, app.isDefault, "$base/${app.slug}", app.aliasOf)
                    },
                )
            }
        }
        playAssets()
        // Root serves the default app (backwards compatibility for installed apps on root URLs).
        appRoutes(screens, hub, events, serverPassword) { screens.defaultSlug() }
        // Every app is served under /{slug} (static routes above always take precedence in Ktor).
        route("/{slug}") {
            appRoutes(screens, hub, events, serverPassword) { call ->
                (call as? RoutingCall)?.pathParameters?.get("slug")?.takeIf(AppSlug::isValid)
            }
        }
    }
}

/**
 * Routes of a single app, mounted at both `/` (default app) and `/{slug}` so they cannot drift. Everything
 * needs the server password, if one is set (ADR 0069), except the ways to it (`/connect`, `/play`) and
 * `/media`, whose random ids only a screen reveals and which image loaders fetch without headers.
 */
private fun Route.appRoutes(
    screens: LiveScreens,
    hub: LiveScreenHub,
    events: EventForwarder,
    serverPassword: ServerPassword?,
    resolveSlug: (ApplicationCall) -> String?,
) {
    // Where the admin's QR code points: hands this app's /{slug} URL to the Preview app (T-045, ADR 0062 §4).
    get("/connect") {
        val serverUrl = ConnectPage.serverUrl(call) ?: return@get call.respond(HttpStatusCode.BadRequest)
        val screen = call.request.queryParameters["screen"]
        if (screen != null && !ConnectPage.SCREEN.matches(screen)) {
            return@get call.respond(HttpStatusCode.BadRequest)
        }
        val (target, _) = call.resolveApp(screens, resolveSlug) ?: return@get
        call.response.header(HttpHeaders.CacheControl, "no-store")
        // The address as linked: a live link stays a live link in the app.
        call.respondText(ConnectPage.html("$serverUrl/${target.name}", screen), ContentType.Text.Html)
    }
    playRoutes(screens, serverPassword, resolveSlug)
    get("/media/{id}") {
        val (_, slot) = call.resolveApp(screens, resolveSlug) ?: return@get
        val id = call.pathParameters["id"].orEmpty()
        val stored = slot.media?.get(id) ?: return@get call.respond(HttpStatusCode.NotFound)
        call.response.header(
            HttpHeaders.CacheControl,
            CacheControl.MaxAge(maxAgeSeconds = 31_536_000).toString(),
        )
        call.respondBytes(stored.bytes, ContentType.parse(stored.contentType))
    }
    passwordProtected(serverPassword) {
        compressed { contentRoutes(screens, hub, events, resolveSlug) }
    }
}

/** What an app shows and does: screens, live updates, events, brand and navigation. */
private fun Route.contentRoutes(
    screens: LiveScreens,
    hub: LiveScreenHub,
    events: EventForwarder,
    resolveSlug: (ApplicationCall) -> String?,
) {
    // Remote Compose binary document, rendered by the RC player in sdk-android.
    // Query parameters are the screen's RenderContext.params (dynamic screens use them).
    get("/screens/{id}") {
        val (target, _) = call.resolveApp(screens, resolveSlug) ?: return@get
        val screen = call.renderScreen(screens, target.slug) ?: return@get
        val etag = "\"${screen.etag}\""
        call.response.header(HttpHeaders.ETag, etag)
        // Clients may keep the document but must revalidate (cheap 304) before using it.
        call.response.header(HttpHeaders.CacheControl, "no-cache")
        // Live screens (T-047): the app opens /screens/{id}/live for updates (also on a 304).
        screen.definition.live?.let { call.response.header(Headers.LIVE, it.everyMs.toString()) }
        if (etagMatches(call.request.headers[HttpHeaders.IfNoneMatch], etag)) {
            return@get call.respond(HttpStatusCode.NotModified)
        }
        call.response.header(Headers.SCREEN_TITLE, URLEncoder.encode(screen.title, Charsets.UTF_8))
        if (screen.chrome != ScreenChrome.DEFAULT) {
            call.response.header(
                Headers.SCREEN_CHROME,
                URLEncoder.encode(ChromeJson.encode(screen.chrome), Charsets.UTF_8),
            )
        }
        call.respondBytes(screen.document, ContentType.Application.OctetStream)
    }
    liveScreens(screens, hub, resolveSlug)
    appUpdates(screens, resolveSlug)
    // Events the app does not handle itself, forwarded to the app's webhook (T-099, ADR 0067).
    post("/events") {
        val (target, slot) = call.resolveApp(screens, resolveSlug) ?: return@post
        events.handle(call, target.slug, withContext(Dispatchers.IO) { slot.eventTarget() })
    }
    // Human-readable dump of the decoded document, for debugging in a browser or curl.
    get("/screens/{id}/debug") {
        val (target, _) = call.resolveApp(screens, resolveSlug) ?: return@get
        val screen = call.renderScreen(screens, target.slug) ?: return@get
        val warnings = screen.definition.warnings()
        val warningBlock = if (warnings.isEmpty()) {
            ""
        } else {
            "warnings:\n${warnings.joinToString("\n") { "  - $it" }}\n"
        }
        call.respondText(
            "screen: ${screen.id}\ntitle: ${screen.title}\nsize: ${screen.size} bytes\n" +
                "etag: ${screen.etag}\n$warningBlock\n${screen.describe()}",
        )
    }
    get("/brand") {
        val (target, slot) = call.resolveApp(screens, resolveSlug) ?: return@get
        val brand = slot.current.brand
        val home = target.screen ?: slot.homeScreen
        val appName = screens.appInfo(target.slug)?.name?.takeIf { it.isNotBlank() }
        val response = when {
            brand != null -> brand.copy(
                name = appName ?: brand.name,
                homeScreen = home ?: brand.homeScreen,
            )
            home != null -> BrandConfig(
                name = appName ?: "compose-cast",
                primaryColor = "#3B5BDB",
                secondaryColor = "#3B5BDB",
                homeScreen = home,
            )
            else -> return@get call.respond(
                HttpStatusCode.NotFound,
                ErrorResponse("brand_not_configured", "No brand configured"),
            )
        }
        call.respond(response)
    }
    // The app's bottom navigation bar (T-086, ADR 0061); no items = no bar.
    get("/navigation") {
        val (_, slot) = call.resolveApp(screens, resolveSlug) ?: return@get
        call.response.header(HttpHeaders.CacheControl, "no-cache")
        call.respond(slot.current.navigation)
    }
    get("/screens") {
        val (_, slot) = call.resolveApp(screens, resolveSlug) ?: return@get
        call.respond(slot.current.ids())
    }
}

/** This app in a browser, on the community Wasm player (T-098, ADR 0066), maybe locked (T-100, ADR 0069). */
private fun Route.playRoutes(
    screens: LiveScreens,
    password: ServerPassword?,
    resolveSlug: (ApplicationCall) -> String?,
) {
    get("/play") {
        call.resolveApp(screens, resolveSlug) ?: return@get
        call.respondPlay(password)
    }
    // The password form of a locked page.
    post("/play") {
        call.resolveApp(screens, resolveSlug) ?: return@post
        call.unlockPlay(password)
    }
}

private suspend fun ApplicationCall.resolveApp(
    screens: LiveScreens,
    resolveSlug: (ApplicationCall) -> String?,
): Pair<LiveScreens.Target, LiveScreens.AppSlot>? {
    val target = resolveSlug(this)?.let(screens::target)
    val slot = target?.let { screens.app(it.slug) }
    if (target == null || slot == null) {
        respond(HttpStatusCode.NotFound, ErrorResponse("unknown_app", "Unknown app"))
        return null
    }
    return target to slot
}

/** Renders `{id}` of [slug] with the query parameters; responds 404 itself and returns null when unknown. */
private suspend fun ApplicationCall.renderScreen(screens: LiveScreens, slug: String): RemoteScreen? {
    // Path only: `parameters` also holds the query, where a screen param named `id` (a detail
    // screen's `?id=82`) would win over the screen id (T-031).
    val id = (this as RoutingCall).pathParameters["id"]!!
    val context = renderContext(id, slug)
    // Bound screens block on data sources (T-006): keep them off the request threads.
    val registry = screens.registryFor(slug, id)
    val screen = registry?.let { withContext(Dispatchers.IO) { it.render(id, context) } }
    if (screen == null) respond(HttpStatusCode.NotFound, ErrorResponse("screen_not_found", "Screen '$id' not found"))
    return screen
}

/** Query parameters and the client's RC version headers (T-004) of a request for screen [id]. */
internal fun ApplicationCall.renderContext(id: String, slug: String = AppSlug.DEFAULT): RenderContext {
    val params = request.queryParameters.entries()
        .filter { it.key != PASS_QUERY }
        .associate { (name, values) -> name to values.first() }
    val rawApiLevel = request.headers[Headers.RC_API_LEVEL]
    val rcApiLevel = rawApiLevel?.toIntOrNull()
    if (rawApiLevel == null) {
        application.environment.log.debug(
            "Missing {} header for screen '{}', using server default",
            Headers.RC_API_LEVEL,
            id,
        )
    } else if (rcApiLevel == null) {
        application.environment.log.warn(
            "Invalid {} header '{}', using server default",
            Headers.RC_API_LEVEL,
            rawApiLevel,
        )
    }
    val rcProfiles = request.headers[Headers.RC_PROFILES]?.toIntOrNull()
    val imageMode = when (request.headers[Headers.CLIENT_IMAGES]) {
        "1" -> ImageMode.ClientNamed
        "url" -> ImageMode.ClientUrl
        else -> ImageMode.Embedded
    }
    val imageBaseUrl = if (imageMode == ImageMode.ClientUrl) "${requestOrigin()}/$slug" else null
    val playerVersion = request.headers[Headers.PLAYER_VERSION]
    return RenderContext(
        params = params,
        rcApiLevel = rcApiLevel,
        rcProfiles = rcProfiles,
        imageMode = imageMode,
        imageBaseUrl = imageBaseUrl,
        playerVersion = playerVersion,
    )
}

private fun ApplicationCall.requestOrigin(): String {
    val scheme = request.headers["X-Forwarded-Proto"]?.substringBefore(',')?.trim()?.ifEmpty { null }
        ?: request.origin.scheme
    val host = request.headers["X-Forwarded-Host"]?.substringBefore(',')?.trim()?.ifEmpty { null }
        ?: request.headers[HttpHeaders.Host]?.ifEmpty { null }
        ?: "${request.origin.serverHost}:${request.origin.serverPort}"
    return "$scheme://$host"
}

/** `If-None-Match` may list several tags, weak (`W/`) ones or `*` (RFC 9110 §13.1.2). */
internal fun etagMatches(ifNoneMatch: String?, etag: String): Boolean = ifNoneMatch != null &&
    ifNoneMatch.split(',').map { it.trim().removePrefix("W/") }.any { it == "*" || it == etag }
