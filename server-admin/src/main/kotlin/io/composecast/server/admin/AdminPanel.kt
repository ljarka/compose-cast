package io.composecast.server.admin

import freemarker.cache.ClassTemplateLoader
import freemarker.core.HTMLOutputFormat
import freemarker.template.Configuration
import freemarker.template.TemplateExceptionHandler
import io.composecast.server.mcp.mcpEndpoint
import io.composecast.server.store.AgentTokenStore
import io.composecast.server.store.AiLessonStore
import io.composecast.server.store.AiTraceStore
import io.composecast.server.store.AppStore
import io.composecast.server.store.ComponentStore
import io.composecast.server.store.MediaStore
import io.composecast.server.store.ScreenChatStore
import io.composecast.server.store.ScreenStore
import io.composecast.server.store.ServerSettingsStore
import io.composecast.server.store.SettingsStore
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.createRouteScopedPlugin
import io.ktor.server.application.install
import io.ktor.server.freemarker.FreeMarker
import io.ktor.server.freemarker.respondTemplate
import io.ktor.server.http.content.staticResources
import io.ktor.server.plugins.origin
import io.ktor.server.request.host
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.RouteSelector
import io.ktor.server.routing.RouteSelectorEvaluation
import io.ktor.server.routing.RoutingResolveContext
import io.ktor.server.routing.application
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import io.ktor.server.sessions.Sessions
import io.ktor.server.sessions.clear
import io.ktor.server.sessions.cookie
import io.ktor.server.sessions.get
import io.ktor.server.sessions.sessions
import io.ktor.server.sessions.set
import io.ktor.util.AttributeKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/**
 * Mounts the admin panel at `/admin` (T-007): Freemarker pages, a session cookie scoped to `/admin`.
 * Every route inside [loggedIn] needs a session; a `viewer` gets 403 on every mutating method.
 *
 * [allowHttp]: the cookie is `Secure` unless true, so browsers keep it only over HTTPS (and on
 * `localhost`). Set it only for local development without TLS.
 */
fun Application.adminPanel(
    auth: AdminAuth,
    stores: AdminStores,
    publishing: AppPublishing,
    allowHttp: Boolean = false,
    allowPrivateApiHosts: Boolean = false,
    phoneRenderer: PhoneRenderer? = null,
    trustedProxyCidrs: Set<String> = emptySet(),
    authoring: AuthoringStores = AuthoringStores(),
) {
    install(FreeMarker) { adminFreeMarker() }
    routing {
        adminRoutes(
            auth,
            stores,
            publishing,
            allowHttp,
            ApiProbe(allowPrivateHosts = allowPrivateApiHosts),
            phoneRenderer = phoneRenderer,
            rateLimiter = LoginRateLimiter(trustedProxyCidrs = trustedProxyCidrs),
            ai = AdminAiSupport(
                media = stores.media,
                chatHistory = authoring.chat,
                lessons = authoring.lessons,
                traces = authoring.traces,
                agentTokens = authoring.agentTokens?.let { AgentTokens(it, auth) },
            ),
        )
    }
}

internal fun Configuration.adminFreeMarker() {
    templateLoader = ClassTemplateLoader(AdminAuth::class.java.classLoader, "templates")
    outputFormat = HTMLOutputFormat.INSTANCE // ${…} is HTML-escaped in every template
    defaultEncoding = "UTF-8"
    urlEscapingCharset = "UTF-8" // ${id?url} fails without it
    templateExceptionHandler = TemplateExceptionHandler.RETHROW_HANDLER
}

/** The cookie value: an opaque token (the database stores its hash). */
@Serializable
internal data class AdminSession(val token: String)

internal const val SESSION_COOKIE = "composecast_admin"

/**
 * Core database stores used by the admin panel (ADR 0062, T-089): server-wide [apps] and
 * [serverSettings] plus per-app [screens], [settings], optional [components] and [media].
 */
class AdminStores(
    val apps: AppStore,
    val serverSettings: ServerSettingsStore,
    val screens: ScreenStore,
    val settings: SettingsStore,
    val components: ComponentStore? = null,
    val media: MediaStore? = null,
)

/**
 * The stores of AI authoring: [chat] = the phone chat's history (T-079; null = no
 * `/admin/api/mobile`), [lessons] = the screen AI's lessons (T-080; null = it learns nothing).
 */
class AuthoringStores(
    val chat: ScreenChatStore? = null,
    val lessons: AiLessonStore? = null,
    /** T-084: personal agent tokens; null = no agent tokens section and no `/admin/api/mcp`. */
    val agentTokens: AgentTokenStore? = null,
    /** T-095: per-turn AI chat traces and provider probe results; null = no traces section. */
    val traces: AiTraceStore? = null,
)

/** AI clients and media store injected into admin routes (defaults use real HTTP; tests inject fakes). */
internal data class AdminAiSupport(
    val chat: ComponentAiClient = ComponentAiClient(),
    val image: ImageAiClient = ImageAiClient(),
    val media: MediaStore? = null,
    /** T-079: history of the phone authoring chat; null = no `/admin/api/mobile`. */
    val chatHistory: ScreenChatStore? = null,
    /** T-080: lessons of the screen AI; null = it learns nothing. */
    val lessons: AiLessonStore? = null,
    /** T-084: agent tokens for MCP clients; null = no agent tokens section and no `/admin/api/mcp`. */
    val agentTokens: AgentTokens? = null,
    /** T-095: diagnostic traces for AI turns and provider probes. */
    val traces: AiTraceStore? = null,
)

/** [extra] adds routes behind the login (tests use it to check the role policy on mutating routes). */
internal fun Route.adminRoutes(
    auth: AdminAuth,
    stores: AdminStores,
    publishing: AppPublishing,
    allowHttp: Boolean,
    probe: ApiProbe = ApiProbe(),
    phoneRenderer: PhoneRenderer? = null,
    rateLimiter: LoginRateLimiter = LoginRateLimiter(),
    ai: AdminAiSupport = AdminAiSupport(),
    extra: Route.() -> Unit = {},
) {
    val serverSettings = stores.serverSettings
    val apps = stores.apps
    val components = stores.components
    phoneRenderer?.let { application.attributes.put(PhoneRendererKey, it) } // T-048: editors show the phone frame
    components?.let { application.attributes.put(ComponentStoreKey, it) } // T-049: palette "My components"
    ai.media?.let { application.attributes.put(MediaStoreKey, it) }
    ai.lessons?.let { application.attributes.put(AiLessonStoreKey, it) }
    ai.traces?.let { application.attributes.put(AiTraceStoreKey, it) }
    application.attributes.put(ImageAiClientKey, ai.image)
    application.attributes.put(ServerSettingsStoreKey, serverSettings)
    application.attributes.put(AppStoreKey, apps)
    application.attributes.put(DraftUndoHistoryKey, DraftUndoHistory())
    route("/admin") {
        install(SecurityHeaders)
        install(Sessions) {
            cookie<AdminSession>(SESSION_COOKIE) {
                cookie.path = "/admin"
                cookie.httpOnly = true
                cookie.secure = !allowHttp
                cookie.maxAgeInSeconds = auth.sessionTtl.seconds
                // Never sent with cross-site requests: no CSRF through the browser's cookie.
                cookie.extensions["SameSite"] = "Strict"
            }
        }

        // Vendored third-party scripts and styles (HTMX, CodeMirror), served by the panel itself so
        // it works without internet access (ADR 0046). Public: open-source files, no user data.
        staticResources("/assets/vendor", "admin-assets/vendor")
        loginRoutes(auth, publishing, rateLimiter, allowHttp)
        // T-079 / T-092: the phone authoring chat (JSON + bearer token), only with a chat store.
        ai.chatHistory?.let {
            mobileApi(
                MobileApi(
                    auth,
                    stores,
                    publishing,
                    it,
                    ai.chat,
                    rateLimiter,
                    allowHttp,
                ),
            )
        }
        // T-084 / T-092: MCP tools for agents (shared server-wide bearer agent token, no cookie).
        ai.agentTokens?.let { tokens ->
            mcpEndpoint("/api/mcp") { call ->
                call.agentSession(tokens, apps, rateLimiter, allowHttp) { identity ->
                    AgentAuthoring(call, identity, stores, publishing, aiClient = ai.chat)
                }
            }
        }
        loggedIn(auth, apps) {
            // T-091 (owner 2026-12-20): /admin always opens the apps list, even with 1 or 0 apps.
            get { call.seeOther("/admin/apps") }
            appsPages(stores, publishing)
            agentsPages(ai.agentTokens, apps, serverSettings, ai.lessons, ai.chat)
            serverPages(serverSettings)
            usersPages(auth, apps)
            phoneRenderer?.let {
                get("/rc-player/{path...}") { RcPlayerAssets.respond(call) }
            }
            legacyRedirects(apps)
            inApp(stores, publishing) {
                get { call.seeOther("${call.appBase}/screens") }
                get("/agents") { call.seeOther("/admin/agents") }
                screenPages()
                visualPages(probe, ai.chat)
                settingsPages(auth, apps)
                navigationPages()
                templatesPages()
                phoneRenderer?.let { phonePreview(it) }
                components?.let { componentPages(phoneRenderer, ai.chat) }
                ai.media?.let { mediaRoutes(serverSettings, ai.image) }
                extra()
            }
        }
    }
}

private fun Route.loginRoutes(
    auth: AdminAuth,
    publishing: AppPublishing,
    rateLimiter: LoginRateLimiter,
    allowHttp: Boolean,
) {
    get("/login") {
        if (call.currentUser(auth) != null) return@get call.seeOther("/admin")
        call.loginPage(error = call.insecureTransportError(allowHttp))
    }
    post("/login") {
        val form = call.receiveParameters()
        val email = form["email"].orEmpty()
        call.insecureTransportError(allowHttp)?.let {
            return@post call.loginPage(it, email, HttpStatusCode.BadRequest)
        }
        val clientIp = rateLimiter.clientKey(
            call.request.origin.remoteAddress,
            call.request.headers["X-Forwarded-For"],
        )
        if (rateLimiter.isLimited(clientIp)) {
            return@post call.loginPage(
                "Too many failed login attempts. Try again later.",
                email,
                HttpStatusCode.TooManyRequests,
            )
        }
        val password = form["password"].orEmpty()
        val login = withContext(Dispatchers.Default) { auth.login(email, password) }
        if (login == null) {
            rateLimiter.recordFailure(clientIp)
            return@post call.loginPage("Wrong email or password.", email, HttpStatusCode.Unauthorized)
        }
        rateLimiter.recordSuccess(clientIp)
        call.sessions.set(AdminSession(login.token))
        call.seeOther("/admin")
    }
    post("/logout") {
        call.sessions.get<AdminSession>()?.let { session ->
            auth.user(session.token)?.let { publishing.stopAllPreviews(it.previewOwner) } // T-032
            auth.logout(session.token)
        }
        call.sessions.clear<AdminSession>()
        call.seeOther("/admin/login")
    }
}

/**
 * Legacy pre-T-091 URLs (`/admin/screens…`, `/admin/components…`, `/admin/navigation`,
 * `/admin/templates`, `/admin/settings`, `/admin/agents`, `/admin/tokens`) redirect to the default
 * app (or `/admin/apps` when 0 apps exist), so bookmarks and README links keep working.
 */
private fun Route.legacyRedirects(apps: AppStore) {
    suspend fun ApplicationCall.redirectToDefault(subpath: String) {
        val defaultSlug = apps.default()?.slug ?: return seeOther("/admin/apps")
        val query = request.queryParameters.entries()
            .flatMap { (k, vs) -> vs.map { "${k.urlEncoded()}=${it.urlEncoded()}" } }
            .joinToString("&")
        val suffix = if (query.isEmpty()) "" else "?$query"
        seeOther("/admin/apps/$defaultSlug/$subpath$suffix")
    }
    listOf("screens", "components", "navigation", "templates", "settings").forEach { root ->
        get("/$root") { call.redirectToDefault(root) }
        get("/$root/{tail...}") {
            val tail = call.parameters.getAll("tail").orEmpty().joinToString("/")
            call.redirectToDefault(if (tail.isEmpty()) root else "$root/$tail")
        }
    }
}

/** The template model every logged-in page starts from (`_layout.ftl`: title, user, role, canEdit). */
internal fun ApplicationCall.page(title: String): Map<String, Any> {
    val user = adminUser
    val ctx = appContextOrNull
    val effectiveRole = ctx?.effectiveRole ?: user.role
    return buildMap {
        put("title", title)
        put("user", user)
        put("role", effectiveRole.id)
        put("canEdit", effectiveRole.canEdit)
        put("isAdmin", user.role == Role.ADMIN)
        put("isAppAdmin", effectiveRole == Role.ADMIN)
        put("phone", hasPhonePreview)
        put("rcPlayerVersion", RcPlayerAssets.VERSION)
        put("hasComponents", application.attributes.contains(ComponentStoreKey))
        put("debugMode", isDebugMode)
        put("section", section(request.path()))
        put("appBase", ctx?.basePath ?: "")
        if (ctx != null) {
            put("app", mapOf("slug" to ctx.slug, "name" to ctx.app.name, "isDefault" to ctx.app.isDefault))
        }
    }
}

/** Whether admin debug mode (AI section reference IDs on headings) is enabled in server settings. */
internal val ApplicationCall.isDebugMode: Boolean
    get() = application.attributes.getOrNull(ServerSettingsStoreKey)?.get(AppKeys.DEBUG_MODE) == "true"

internal val ApplicationCall.hasAi: Boolean
    get() = application.attributes.getOrNull(ServerSettingsStoreKey)?.let { AiConfig.from(it) != null } == true

internal val ApplicationCall.hasImageAi: Boolean
    get() = application.attributes.contains(MediaStoreKey) &&
        application.attributes.getOrNull(ServerSettingsStoreKey)?.let { ImageAiConfig.from(it) != null } == true

internal val ServerSettingsStoreKey = AttributeKey<ServerSettingsStore>("composecast.serverSettingsStore")
internal val AppStoreKey = AttributeKey<AppStore>("composecast.appStore")

internal val ApplicationCall.serverSettings: ServerSettingsStore?
    get() = application.attributes.getOrNull(ServerSettingsStoreKey)

/** The side menu item a page belongs to (`_layout.ftl` marks it as the current page). */
internal fun section(path: String): String {
    if (path == "/admin/apps" || path.startsWith("/admin/apps?") ||
        path.matches(Regex("/admin/apps/[^/]+/(default|delete)"))
    ) {
        return "apps"
    }
    val sub = path.replaceFirst(Regex("^/admin/apps/[^/]+"), "/admin")
    return when {
        sub.startsWith("/admin/server") -> "server"
        sub.startsWith("/admin/users") -> "users"
        sub.startsWith("/admin/components") -> "components"
        sub.startsWith("/admin/templates") -> "templates"
        sub.startsWith("/admin/navigation") -> "navigation"
        sub.startsWith("/admin/agents") || sub.startsWith("/admin/tokens") -> "agents"
        sub.startsWith("/admin/settings") || sub.startsWith("/admin/members") -> "settings"
        else -> "screens" // screens, the visual editor, revisions
    }
}

/** Whose draft previews these are (T-032, ADR 0030): one preview per user and screen. */
internal val AdminUser.previewOwner: String get() = "user:$id"

/** The user of the current request inside [loggedIn]. */
internal val ApplicationCall.adminUser: AdminUser get() = attributes[AdminUserKey]

internal val AdminUserKey = AttributeKey<AdminUser>("composecast.adminUser")
internal val SAFE_METHODS = setOf(HttpMethod.Get, HttpMethod.Head, HttpMethod.Options)

/**
 * Routes that need a session: without one GET redirects to the login page and anything else is 401.
 * Per-app routes (`/admin/apps/{slug}/…`) defer mutating role checks to [RequireApp]; server-level
 * routes require the server `admin` role (or [canEditAnyApp] for AI lessons and agent tokens).
 */
private fun Route.loggedIn(auth: AdminAuth, apps: AppStore, build: Route.() -> Unit) {
    val child = createChild(LoggedInSelector)
    child.install(RequireUser) {
        this.auth = auth
        this.apps = apps
    }
    child.build()
}

private object LoggedInSelector : RouteSelector() {
    override suspend fun evaluate(context: RoutingResolveContext, segmentIndex: Int) =
        RouteSelectorEvaluation.Transparent

    override fun toString() = "(admin: logged in)"
}

private class RequireUserConfig {
    lateinit var auth: AdminAuth
    lateinit var apps: AppStore
}

private val APP_SCOPED_PATH = Regex("^/admin/apps/[^/]+/(?!default$|delete$).+")

private val RequireUser = createRouteScopedPlugin("AdminRequireUser", ::RequireUserConfig) {
    val auth = pluginConfig.auth
    val apps = pluginConfig.apps
    onCall { call ->
        val user = call.currentUser(auth)
        val path = call.request.path()
        when {
            user == null && call.request.httpMethod == HttpMethod.Get -> call.seeOther("/admin/login")
            user == null -> call.respond(HttpStatusCode.Unauthorized)
            call.request.httpMethod !in SAFE_METHODS &&
                !APP_SCOPED_PATH.matches(path) &&
                !(
                    (
                        path.startsWith("/admin/agents/lessons/") ||
                            path.startsWith("/admin/agents/tokens") ||
                            path == "/admin/agents/probe"
                        ) &&
                        canEditAnyApp(user, apps)
                    ) &&
                user.role != Role.ADMIN -> call.respond(HttpStatusCode.Forbidden)
            else -> call.attributes.put(AdminUserKey, user)
        }
    }
}

/**
 * Admin pages are private and never framed (clickjacking) or cached. Preview thumbnails
 * (`…/thumb.png`) set their own ETag + `private, no-cache` ([respondPreviewPng]); anything else
 * they answer (an error placeholder) still gets `no-store`.
 */
private val SecurityHeaders = createRouteScopedPlugin("AdminSecurityHeaders") {
    onCall { call ->
        val path = call.request.path()
        val isRcPlayer = path.startsWith("/admin/rc-player/")
        val isRcPlayerImmutable = isRcPlayer && !path.endsWith("/index.html")
        // Vendored assets carry their version in the path (`vendor/htmx-2.0.11/…`), so they never change.
        val isVendorAsset = path.startsWith("/admin/assets/vendor/")
        if (!path.endsWith("/thumb.png")) {
            call.response.header(
                HttpHeaders.CacheControl,
                when {
                    isVendorAsset -> "public, max-age=31536000, immutable"
                    isRcPlayerImmutable -> "public, max-age=86400"
                    else -> "no-store"
                },
            )
        }
        call.response.header("X-Frame-Options", if (isRcPlayer) "SAMEORIGIN" else "DENY")
        call.response.header("X-Content-Type-Options", "nosniff")
        call.response.header("Referrer-Policy", "same-origin")
    }
    onCallRespond { call, _ ->
        if (call.response.headers[HttpHeaders.CacheControl] == null) {
            call.response.header(HttpHeaders.CacheControl, "no-store")
        }
        // Keep stricter route-specific CSP (e.g. SVG placeholder's default-src 'none').
        if (call.response.headers["Content-Security-Policy"] == null) {
            val isRcPlayer = call.request.path().startsWith("/admin/rc-player/")
            call.response.header(
                "Content-Security-Policy",
                if (isRcPlayer) {
                    "default-src 'self' 'unsafe-inline' 'wasm-unsafe-eval' blob: data:; " +
                        "connect-src 'self' blob: data: https://fonts.gstatic.com; " +
                        "font-src 'self' blob: data: https://fonts.gstatic.com; " +
                        "frame-ancestors 'self'"
                } else {
                    "default-src 'self'; script-src 'self' 'unsafe-inline'; " +
                        "style-src 'self' 'unsafe-inline'; img-src 'self' data:; " +
                        "frame-src 'self'; frame-ancestors 'none'; base-uri 'self'; form-action 'self'"
                },
            )
        }
    }
}

private fun ApplicationCall.currentUser(auth: AdminAuth): AdminUser? =
    sessions.get<AdminSession>()?.let { auth.user(it.token) }

/**
 * Browsers drop a `Secure` cookie on plain HTTP (except on localhost), so logging in would silently
 * fail: say why instead. `X-Forwarded-Proto` comes from the HTTPS proxy (Caddy, profile `https`);
 * a forged one only makes the browser drop the cookie.
 */
internal fun ApplicationCall.insecureTransportError(allowHttp: Boolean): String? {
    val https = request.origin.scheme == "https" ||
        request.headers["X-Forwarded-Proto"]?.substringBefore(',')?.trim() == "https"
    val loopback = request.host() in setOf("localhost", "127.0.0.1", "::1", "[::1]")
    if (allowHttp || https || loopback) return null
    return "The admin panel needs HTTPS (the login cookie is Secure). Enable the https profile, " +
        "or set COMPOSECAST_ADMIN_ALLOW_HTTP=true for local testing."
}

private suspend fun ApplicationCall.loginPage(
    error: String?,
    email: String = "",
    status: HttpStatusCode = HttpStatusCode.OK,
) {
    response.status(status)
    respondTemplate("admin/login.ftl", mapOf("error" to error.orEmpty(), "email" to email))
}

/** 303: the browser follows a POST's redirect with a GET. */
internal suspend fun ApplicationCall.seeOther(path: String) {
    response.header(HttpHeaders.Location, path)
    respond(HttpStatusCode.SeeOther)
}
