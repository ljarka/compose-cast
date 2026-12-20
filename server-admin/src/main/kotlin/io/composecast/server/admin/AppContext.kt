package io.composecast.server.admin

import io.composecast.server.store.AppSlug
import io.composecast.server.store.AppStore
import io.composecast.server.store.ComponentStore
import io.composecast.server.store.MediaStore
import io.composecast.server.store.ScreenStore
import io.composecast.server.store.SettingsStore
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.createRouteScopedPlugin
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.route
import io.ktor.util.AttributeKey

/**
 * Per-request context of an app route (`/admin/apps/{slug}/…`, T-091, ADR 0062): the resolved app,
 * the signed-in user's effective role on that app, and the stores/publishing scoped to [slug].
 */
internal class AppContext(
    val slug: String,
    val app: AppStore.App,
    val effectiveRole: Role,
    val screens: ScreenStore,
    val settings: SettingsStore,
    val components: ComponentStore?,
    val media: MediaStore?,
    val publishing: ScreenPublishing,
) {
    val basePath: String get() = "/admin/apps/$slug"
}

internal val AppContextKey = AttributeKey<AppContext>("composecast.appContext")

internal val ApplicationCall.appContextOrNull: AppContext? get() = attributes.getOrNull(AppContextKey)
internal val ApplicationCall.appContext: AppContext get() = attributes[AppContextKey]
internal val ApplicationCall.appBase: String get() = appContextOrNull?.basePath ?: ""

/**
 * Central role policy for `(user, app)` (ADR 0062 §8):
 * - Server `admin` → `Role.ADMIN` on every app.
 * - Explicit `app_members` row → `Role.EDITOR` or `Role.ADMIN`.
 * - Everyone else → `Role.VIEWER` (read-only by default).
 */
internal fun effectiveAppRole(user: AdminUser, apps: AppStore, slug: String): Role {
    if (user.role == Role.ADMIN) return Role.ADMIN
    return apps.roleFor(user.id, slug)?.let(Role::of) ?: Role.VIEWER
}

/**
 * True when [user] is a server admin or has edit/admin rights on at least one app. A global
 * `editor` (pre-v9) counts only through its memberships, like everywhere else ([effectiveAppRole]).
 */
internal fun canEditAnyApp(user: AdminUser, apps: AppStore): Boolean = user.role == Role.ADMIN ||
    apps.membershipsFor(user.id).any { it.role == Role.EDITOR.id || it.role == Role.ADMIN.id }

/**
 * Mounts app-scoped routes under `/apps/{slug}` with [RequireApp]: unknown slugs return 404,
 * mutating requests from users with read-only access on that app return 403, and every handler
 * reads its scoped stores via [ApplicationCall.appContext].
 */
internal fun Route.inApp(stores: AdminStores, publishing: AppPublishing, build: Route.() -> Unit) {
    route("/apps/{slug}") {
        install(RequireApp) {
            this.stores = stores
            this.publishing = publishing
        }
        build()
    }
}

private class RequireAppConfig {
    lateinit var stores: AdminStores
    lateinit var publishing: AppPublishing
}

private val RequireApp = createRouteScopedPlugin("AdminRequireApp", ::RequireAppConfig) {
    val stores = pluginConfig.stores
    val publishing = pluginConfig.publishing
    onCall { call ->
        val path = call.request.path()
        val slug = if (path.startsWith("/admin/apps/")) {
            path.removePrefix("/admin/apps/").substringBefore('/').ifEmpty { null }
        } else {
            null
        }
        val app = slug?.takeIf(AppSlug::isValid)?.let { stores.apps.get(it) }
        if (slug == null || app == null) {
            return@onCall call.respond(HttpStatusCode.NotFound)
        }
        val effectiveRole = effectiveAppRole(call.adminUser, stores.apps, slug)
        if (call.request.httpMethod !in SAFE_METHODS && !effectiveRole.canEdit) {
            return@onCall call.respond(HttpStatusCode.Forbidden)
        }
        call.attributes.put(AppContextKey, appContextFor(app, effectiveRole, stores, publishing))
    }
}

/**
 * Every store of [app] (and nothing of another app): the one way an [AppContext] is built, by
 * [RequireApp] for panel pages and by the mobile API, so shared helpers (`customComponents()`,
 * the screen AI's components and media) never fall back to another app's stores.
 */
internal fun appContextFor(
    app: AppStore.App,
    effectiveRole: Role,
    stores: AdminStores,
    publishing: AppPublishing,
): AppContext = AppContext(
    slug = app.slug,
    app = app,
    effectiveRole = effectiveRole,
    screens = stores.screens.forApp(app.slug),
    settings = stores.settings.forApp(app.slug),
    components = stores.components?.forApp(app.slug),
    media = stores.media?.forApp(app.slug),
    publishing = publishing.forApp(app.slug),
)
