package io.composecast.server.admin

import io.composecast.protocol.ScreenDefinition
import io.composecast.protocol.ScreenJson
import io.composecast.server.store.AppStore
import io.composecast.server.store.ScreenChatStore
import io.composecast.server.store.ScreenStore
import io.composecast.server.store.ServerSettingsStore
import io.composecast.server.store.SettingsStore
import io.composecast.templates.AppTemplates
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.createRouteScopedPlugin
import io.ktor.server.plugins.origin
import io.ktor.server.request.receiveText
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.RouteSelector
import io.ktor.server.routing.RouteSelectorEvaluation
import io.ktor.server.routing.RoutingResolveContext
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** What the phone API needs from the panel (T-079, multi-app T-092). */
internal class MobileApi(
    val auth: AdminAuth,
    val stores: AdminStores,
    val publishing: AppPublishing,
    val chat: ScreenChatStore,
    val aiClient: ComponentAiClient,
    val rateLimiter: LoginRateLimiter,
    val allowHttp: Boolean,
) {
    fun forApp(app: AppStore.App): MobileAppApi = MobileAppApi(
        app = app,
        screens = stores.screens.forApp(app.slug),
        settings = stores.settings.forApp(app.slug),
        serverSettings = stores.serverSettings,
        publishing = publishing.forApp(app.slug),
        chat = chat.forApp(app.slug),
        aiClient = aiClient,
        apps = stores.apps,
    )
}

/** One app's slice of [MobileApi] for a single request. */
internal class MobileAppApi(
    val app: AppStore.App,
    val screens: ScreenStore,
    val settings: SettingsStore,
    val serverSettings: ServerSettingsStore,
    val publishing: ScreenPublishing,
    val chat: ScreenChatStore,
    val aiClient: ComponentAiClient,
    val apps: AppStore,
) {
    val slug: String get() = app.slug
}

/**
 * The phone authoring chat's JSON API at `/admin/api/mobile` (T-079, ADR 0047, multi-app T-092):
 * the Preview app signs in at the server root (one session across all apps — switching apps never
 * logs out), then chats with the screen AI per screen under `/apps/{slug}/screens/{id}/…` (legacy
 * `/screens/…` and `/brand` routes target the default app). AI lessons are server-wide.
 *
 * Every chat answer is the whole conversation ([chatState]); errors are `{"error", "code"}`.
 */
internal fun Route.mobileApi(deps: MobileApi) = route("/api/mobile") {
    post("/login") { call.mobileLogin(deps) }
    post("/logout") {
        call.bearerToken()?.let { token ->
            deps.auth.user(token)?.let { deps.publishing.stopAllPreviews(it.previewOwner) }
            deps.auth.logout(token)
        }
        call.respond(HttpStatusCode.NoContent)
    }
    withBearer(deps) {
        get("/me") {
            call.respondJson(
                buildJsonObject {
                    put("email", call.adminUser.email)
                    put("role", call.adminUser.role.id)
                    putApps(call.adminUser, deps.stores.apps)
                    putJsonArray("templates") {
                        AppTemplates.all.forEach { t ->
                            add(
                                buildJsonObject {
                                    put("id", t.id)
                                    put("name", t.manifest.name)
                                },
                            )
                        }
                    }
                },
            )
        }
        post("/apps") { call.createMobileApp(deps) }
        // Server-wide AI lessons (ADR 0062).
        post("/lessons/{lesson}/approve") { call.decideServerLesson(approve = true) }
        post("/lessons/{lesson}/dismiss") { call.decideServerLesson(approve = false) }
        // Per-app routes (`/admin/api/mobile/apps/{slug}/…`).
        route("/apps/{slug}") { mobileAppRoutes(deps) }
        // Legacy default-app aliases (`/admin/api/mobile/screens…`, `/admin/api/mobile/brand`).
        mobileAppRoutes(deps)
    }
}

private fun Route.mobileAppRoutes(deps: MobileApi) {
    route("/brand") {
        get { call.withMobileApp(deps, requireEdit = false) { respondJson(brandColorsState(it)) } }
        put { call.withMobileApp(deps, requireEdit = false) { saveBrandColors(it) } }
    }
    route("/screens") {
        get { call.withMobileApp(deps, requireEdit = false) { respondJson(screenList(it)) } }
        post { call.withMobileApp(deps, requireEdit = true) { createScreen(it) } }
        route("/{id}") {
            delete { call.withMobileApp(deps, requireEdit = true) { deleteScreen(it) } }
            get("/chat") {
                call.withMobileApp(deps, requireEdit = false) { appApi ->
                    val stored = appApi.screens.get(screenId) ?: return@withMobileApp noScreen()
                    respondJson(chatState(appApi, stored))
                }
            }
            post("/chat") { call.withMobileApp(deps, requireEdit = true) { chatTurn(it) } }
            post("/undo") { call.withMobileApp(deps, requireEdit = true) { undoTurn(it) } }
            post("/publish") { call.withMobileApp(deps, requireEdit = true) { publishDraft(it) } }
            post("/home") { call.withMobileApp(deps, requireEdit = true) { setHome(it) } }
            get("/turns/{turn}/document") { call.withMobileApp(deps, requireEdit = false) { turnDocument(it) } }
            get("/turns/{turn}/image") { call.withMobileApp(deps, requireEdit = false) { turnImage(it) } }
            post("/lessons/{lesson}/approve") {
                call.withMobileApp(deps, requireEdit = true) { decideLesson(it, approve = true) }
            }
            post("/lessons/{lesson}/dismiss") {
                call.withMobileApp(deps, requireEdit = true) { decideLesson(it, approve = false) }
            }
        }
    }
}

private suspend fun ApplicationCall.withMobileApp(
    deps: MobileApi,
    requireEdit: Boolean,
    block: suspend ApplicationCall.(MobileAppApi) -> Unit,
) {
    val slug = (this as? io.ktor.server.routing.RoutingCall)?.pathParameters?.get("slug")
    val app = if (slug != null) deps.stores.apps.get(slug) else deps.stores.apps.default()
    if (app == null) {
        return error(
            HttpStatusCode.NotFound,
            "unknown_app",
            if (slug != null) "No app '$slug'." else "No apps on this server.",
        )
    }
    val role = effectiveAppRole(adminUser, deps.stores.apps, app.slug)
    if (requireEdit && !role.canEdit) {
        return error(HttpStatusCode.Forbidden, "read_only", "Read-only access to ${app.name}.")
    }
    // The screen AI and its helpers read this app's components and media from the context.
    attributes.put(AppContextKey, appContextFor(app, role, deps.stores, deps.publishing))
    block(deps.forApp(app))
}

@Serializable
private data class LoginRequest(val email: String = "", val password: String = "")

@Serializable
private data class NewScreenRequest(val id: String = "", val title: String = "")

@Serializable
internal data class ChatRequest(
    val message: String = "",
    /** T-083: an optional inspiration image (base64 of a PNG, JPEG or WebP) and its type. */
    val imageBase64: String? = null,
    val imageMime: String? = null,
)

private val RequestJson = Json { ignoreUnknownKeys = true }

/** A longer message is refused: the whole conversation goes to the model on every turn. */
internal const val MAX_CHAT_MESSAGE = 4000

/** The most stored turns sent to the model as history (newest kept). */
internal const val MAX_CHAT_HISTORY = 20

private suspend fun ApplicationCall.mobileLogin(deps: MobileApi) {
    insecureTransportError(deps.allowHttp)?.let { return httpsRequired() }
    val req = decode(LoginRequest.serializer()) ?: return
    val clientIp = deps.rateLimiter.clientKey(request.origin.remoteAddress, request.headers["X-Forwarded-For"])
    if (deps.rateLimiter.isLimited(clientIp)) {
        return error(HttpStatusCode.TooManyRequests, "rate_limited", "Too many failed login attempts. Try again later.")
    }
    val login = withContext(Dispatchers.Default) { deps.auth.login(req.email, req.password) }
    if (login == null) {
        deps.rateLimiter.recordFailure(clientIp)
        return error(HttpStatusCode.Unauthorized, "wrong_credentials", "Wrong email or password.")
    }
    deps.rateLimiter.recordSuccess(clientIp)
    if (!canEditAnyApp(login.user, deps.stores.apps)) {
        // Owner 2026-12-12: chatting, undo and publish need edit access to at least one app.
        deps.auth.logout(login.token)
        return error(HttpStatusCode.Forbidden, "needs_editor", "Creating screens needs the editor role.")
    }
    respondJson(
        buildJsonObject {
            put("token", login.token)
            put("email", login.user.email)
            put("role", login.user.role.id)
            put("expiresAt", login.expiresAt.toString())
            putApps(login.user, deps.stores.apps)
        },
    )
}

private fun kotlinx.serialization.json.JsonObjectBuilder.putApps(user: AdminUser, apps: AppStore) {
    putJsonArray("apps") {
        apps.list().forEach { app ->
            val role = effectiveAppRole(user, apps, app.slug)
            add(
                buildJsonObject {
                    put("slug", app.slug)
                    put("name", app.name)
                    put("default", app.isDefault)
                    put("role", role.id)
                    put("canEdit", role.canEdit)
                },
            )
        }
    }
}

private fun ApplicationCall.screenList(deps: MobileAppApi) = buildJsonObject {
    val home = deps.settings[SettingsStore.HOME_SCREEN]?.takeIf { it.isNotBlank() } ?: "main"
    val (fresh, rest) = deps.screens.list().partition(::isNewScreen)
    val role = effectiveAppRole(adminUser, deps.apps, deps.slug)
    put("appSlug", deps.slug)
    put("appName", deps.app.name)
    put("role", role.id)
    put("canEdit", role.canEdit)
    putJsonArray("screens") {
        // Newly added empty drafts (e.g. created by the AI from a chat) go first, newest on top.
        fresh.sortedWith(compareByDescending<ScreenStore.StoredScreen> { it.updatedAt }.thenBy { it.id })
            .forEach { add(screenEntry(it, home, isNew = true)) }
        ordered(rest, deps.settings[SettingsStore.SCREEN_ORDER])
            .forEach { add(screenEntry(it, home, isNew = false)) }
    }
}

private fun screenEntry(stored: ScreenStore.StoredScreen, home: String, isNew: Boolean = isNewScreen(stored)) =
    buildJsonObject {
        put("id", stored.id)
        put("title", screenTitle(stored))
        put("status", screenStatus(stored))
        put("home", stored.id == home)
        put("isNew", isNew)
    }

/** Unpublished screen with no components yet: created as an empty draft and waiting to be designed. */
internal fun isNewScreen(stored: ScreenStore.StoredScreen): Boolean =
    stored.liveJson == null && ScreenJson.check(stored.draftJson.orEmpty()).screen?.components?.isEmpty() == true

internal fun screenTitle(stored: ScreenStore.StoredScreen): String =
    ScreenJson.check(stored.draftJson ?: stored.liveJson.orEmpty()).screen?.title ?: stored.id

private suspend fun ApplicationCall.createScreen(deps: MobileAppApi) {
    val req = decode(NewScreenRequest.serializer()) ?: return
    val id = req.id.trim()
    if (!SCREEN_ID.matches(id)) {
        return error(
            HttpStatusCode.UnprocessableEntity,
            "invalid_id",
            "The id may use a–z, 0–9, '-' and '_' (at most 64, starting with a letter or digit).",
        )
    }
    if (deps.screens.get(id) != null) return error(HttpStatusCode.Conflict, "exists", "A screen '$id' already exists.")
    deps.screens.saveDraft(id, ScreenJson.encode(ScreenDefinition(id = id, title = req.title.trim().ifEmpty { id })))
    val home = deps.settings[SettingsStore.HOME_SCREEN]?.takeIf { it.isNotBlank() } ?: "main"
    respondJson(screenEntry(deps.screens.get(id)!!, home), HttpStatusCode.Created)
}

private suspend fun ApplicationCall.setHome(deps: MobileAppApi) {
    val stored = deps.screens.get(screenId) ?: return noScreen()
    val failure = publishOrProblem { deps.publishing.setHome(stored.id) }
    if (failure != null) return error(HttpStatusCode.UnprocessableEntity, "not_published", failure)
    respondJson(screenList(deps))
}

private suspend fun ApplicationCall.deleteScreen(deps: MobileAppApi) {
    val stored = deps.screens.get(screenId) ?: return noScreen()
    val failure = publishOrProblem { deps.publishing.delete(stored.id) }
    if (failure != null) return error(HttpStatusCode.UnprocessableEntity, "cannot_delete", failure)
    respondJson(screenList(deps))
}

/**
 * Routes that need `Authorization: Bearer <token>` of an editor or admin. Same transport rule as the
 * panel's login: over plain HTTP from another host only with `COMPOSECAST_ADMIN_ALLOW_HTTP=true`
 * (otherwise the token would travel unencrypted).
 */
private fun Route.withBearer(deps: MobileApi, build: Route.() -> Unit) {
    val child = createChild(BearerSelector)
    child.install(RequireBearer) { this.deps = deps }
    child.build()
}

private object BearerSelector : RouteSelector() {
    override suspend fun evaluate(context: RoutingResolveContext, segmentIndex: Int) =
        RouteSelectorEvaluation.Transparent

    override fun toString() = "(admin api: bearer)"
}

private class RequireBearerConfig {
    lateinit var deps: MobileApi
}

private val RequireBearer = createRouteScopedPlugin("MobileRequireBearer", ::RequireBearerConfig) {
    val deps = pluginConfig.deps
    onCall { call ->
        if (call.insecureTransportError(deps.allowHttp) != null) return@onCall call.httpsRequired()
        val user = call.bearerToken()?.let(deps.auth::user)
        when {
            user == null -> call.error(HttpStatusCode.Unauthorized, "unauthorized", "Sign in again.")
            !canEditAnyApp(user, deps.stores.apps) ->
                call.error(HttpStatusCode.Forbidden, "needs_editor", "Creating screens needs the editor role.")
            else -> call.attributes.put(AdminUserKey, user)
        }
    }
}

private fun ApplicationCall.bearerToken(): String? = request.headers[HttpHeaders.Authorization]
    ?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }
    ?.substring("Bearer ".length)?.trim()?.takeIf { it.isNotEmpty() }

private suspend fun ApplicationCall.httpsRequired() = error(
    HttpStatusCode.BadRequest,
    "https_required",
    "This server needs HTTPS to sign in. For local testing set COMPOSECAST_ADMIN_ALLOW_HTTP=true on the server.",
)

internal suspend fun ApplicationCall.noScreen() = error(HttpStatusCode.NotFound, "not_found", "No screen '$screenId'")

internal suspend fun <T> ApplicationCall.decode(serializer: kotlinx.serialization.KSerializer<T>): T? = try {
    RequestJson.decodeFromString(serializer, receiveText())
} catch (e: Exception) {
    error(HttpStatusCode.BadRequest, "bad_request", "Invalid request: ${e.message}")
    null
}

internal suspend fun ApplicationCall.error(status: HttpStatusCode, code: String, message: String) = respondJson(
    buildJsonObject {
        put("error", message)
        put("code", code)
    },
    status,
)

internal suspend fun ApplicationCall.respondJson(body: JsonObject, status: HttpStatusCode = HttpStatusCode.OK) =
    respondText(body.toString(), ContentType.Application.Json, status)
