package io.composecast.server.admin

import io.composecast.protocol.BrandConfig
import io.composecast.protocol.ScreenJson
import io.composecast.server.store.AppSlug
import io.composecast.server.store.AppStore
import io.composecast.server.store.SettingsStore
import io.composecast.templates.AppTemplates
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.freemarker.respondTemplate
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * Top-level Apps list (`/admin/apps`, T-091, ADR 0062): always the landing page of `/admin`
 * (even with 1 or 0 apps). Every logged-in user sees all apps with their effective role; server
 * admins create apps (empty or from a bundled template), switch the default app, and delete apps
 * (including the last remaining app, with slug confirmation).
 */
internal fun Route.appsPages(stores: AdminStores, publishing: AppPublishing) {
    liveLinkRoutes(stores, publishing) { call, problem ->
        call.response.status(HttpStatusCode.UnprocessableEntity)
        call.appsPage(stores, publishing, linkError = problem)
    }
    route("/apps") {
        get {
            val notice = APP_NOTICES.entries.firstOrNull { it.key in call.request.queryParameters }?.value.orEmpty()
            call.appsPage(stores, publishing, notice = notice)
        }
        post {
            if (call.adminUser.role != Role.ADMIN) return@post call.respond(HttpStatusCode.Forbidden)
            val form = call.receiveParameters()
            val slug = form["slug"].orEmpty().trim().lowercase()
            val name = form["name"].orEmpty().trim()
            val templateId = form["template"].orEmpty().trim()
            val error = validateNewApp(slug, name, templateId, stores.apps)
            if (error != null) {
                call.response.status(HttpStatusCode.UnprocessableEntity)
                return@post call.appsPage(
                    stores,
                    publishing,
                    createError = error,
                    newSlug = slug,
                    newName = name,
                    newTemplate = templateId,
                )
            }
            stores.apps.create(slug, name, by = call.adminUser.email)
            if (templateId.isNotEmpty()) {
                applyTemplateToNewApp(templateId, slug, name, stores, publishing)
            }
            call.seeOther("/admin/apps/$slug/screens")
        }
        post("/{slug}/default") {
            if (call.adminUser.role != Role.ADMIN) return@post call.respond(HttpStatusCode.Forbidden)
            val slug = call.parameters["slug"].orEmpty()
            if (!stores.apps.setDefault(slug)) return@post call.respond(HttpStatusCode.NotFound)
            call.seeOther("/admin/apps?defaultChanged")
        }
        post("/{slug}/delete") {
            if (call.adminUser.role != Role.ADMIN) return@post call.respond(HttpStatusCode.Forbidden)
            val slug = call.parameters["slug"].orEmpty()
            if (stores.apps.get(slug) == null) return@post call.respond(HttpStatusCode.NotFound)
            val confirm = call.receiveParameters()["confirm"].orEmpty().trim()
            if (confirm != slug) {
                call.response.status(HttpStatusCode.UnprocessableEntity)
                return@post call.appsPage(
                    stores,
                    publishing,
                    deleteError = "Type '$slug' to confirm deleting this app.",
                )
            }
            val failure = try {
                stores.apps.delete(slug)
                publishing.onAppDeleted(slug)
                call.draftUndoHistory.clearApp(slug)
                null
            } catch (e: IllegalStateException) {
                e.message ?: "Cannot delete app '$slug'."
            }
            if (failure != null) {
                call.response.status(HttpStatusCode.UnprocessableEntity)
                return@post call.appsPage(stores, publishing, deleteError = failure)
            }
            call.seeOther("/admin/apps?deleted")
        }
    }
}

@Serializable
private data class NewMobileAppRequest(val slug: String = "", val name: String = "", val template: String? = null)

/** `POST /admin/api/mobile/apps`: server-admin app creation from the Preview app. */
internal suspend fun ApplicationCall.createMobileApp(deps: MobileApi) {
    if (adminUser.role != Role.ADMIN) {
        return error(HttpStatusCode.Forbidden, "needs_admin", "Only a server admin can create apps.")
    }
    val req = decode(NewMobileAppRequest.serializer()) ?: return
    val slug = req.slug.trim().lowercase()
    val name = req.name.trim()
    val templateId = req.template.orEmpty().trim()
    val problem = validateNewApp(slug, name, templateId, deps.stores.apps)
    if (problem != null) {
        val exists = deps.stores.apps.get(slug) != null
        return error(
            if (exists) HttpStatusCode.Conflict else HttpStatusCode.UnprocessableEntity,
            if (exists) "exists" else "invalid_app",
            problem,
        )
    }
    val created = deps.stores.apps.create(slug, name, by = adminUser.email)
    if (templateId.isNotEmpty()) {
        applyTemplateToNewApp(templateId, slug, name, deps.stores, deps.publishing)
    }
    respondJson(
        buildJsonObject {
            put("slug", created.slug)
            put("name", created.name)
            put("default", created.isDefault)
            put("url", "/${created.slug}")
            putJsonArray("apps") {
                deps.stores.apps.list().forEach { app ->
                    add(
                        buildJsonObject {
                            put("slug", app.slug)
                            put("name", app.name)
                            put("default", app.isDefault)
                            put("url", "/${app.slug}")
                        },
                    )
                }
            }
        },
        HttpStatusCode.Created,
    )
}

internal fun validateNewApp(slug: String, name: String, templateId: String, apps: AppStore): String? = when {
    AppSlug.validate(slug) != null -> "Slug ${AppSlug.validate(slug)}."
    name.isEmpty() -> "App name is required."
    apps.alias(slug) != null -> "'$slug' is already a live link."
    apps.get(slug) != null -> "An app with slug '$slug' already exists."
    templateId.isNotEmpty() && AppTemplates[templateId] == null -> "Unknown template '$templateId'."
    else -> null
}

internal fun applyTemplateToNewApp(
    templateId: String,
    slug: String,
    name: String,
    stores: AdminStores,
    publishing: AppPublishing,
) {
    val template = AppTemplates[templateId] ?: return
    val screens = stores.screens.forApp(slug)
    template.screens.forEach { def ->
        screens.saveDraft(def.id, ScreenJson.encode(def))
    }
    template.brand?.let { brand ->
        runCatching {
            publishing.forApp(slug).publishBrand(Json.encodeToString(BrandConfig.serializer(), brand.copy(name = name)))
        }
    }
}

private suspend fun ApplicationCall.appsPage(
    stores: AdminStores,
    publishing: AppPublishing,
    notice: String = "",
    createError: String = "",
    deleteError: String = "",
    linkError: String = "",
    newSlug: String = "",
    newName: String = "",
    newTemplate: String = "",
) {
    val user = adminUser
    val serverUrl = publicServerUrl() ?: "https://<your server>"
    val allApps = stores.apps.list()
    val cards = allApps.map { app ->
        val appScreens = stores.screens.forApp(app.slug)
        val appSettings = stores.settings.forApp(app.slug)
        val list = appScreens.list()
        val homeId = appSettings[SettingsStore.HOME_SCREEN]?.takeIf { it.isNotBlank() } ?: "main"
        val homeStored = appScreens.get(homeId) ?: list.firstOrNull()
        val hasThumb = hasPhonePreview && homeStored != null
        val navigation = runCatching { publishing.forApp(app.slug).navigation() }.getOrNull()
        val chrome = if (hasThumb && navigation != null) {
            val raw = homeStored.draftJson ?: homeStored.liveJson.orEmpty()
            ScreenJson.check(raw).screen?.let { thumbChrome(phoneChrome(it, navigation, homeId)) }
        } else {
            null
        }
        val connectUrl = "$serverUrl/${app.slug}/connect"
        mapOf(
            "slug" to app.slug,
            "name" to app.name,
            "isDefault" to app.isDefault,
            "role" to effectiveAppRole(user, stores.apps, app.slug).id,
            "screenCount" to list.size,
            "publicUrl" to "$serverUrl/${app.slug}",
            "connectUrl" to connectUrl,
            "qrSvg" to QrCode.svg(connectUrl),
            "hasThumb" to hasThumb,
            "thumbUrl" to (
                homeStored?.let { "/admin/apps/${app.slug}/screens/${it.id.urlEncoded()}/thumb.png" } ?: ""
                ),
            "thumbChrome" to (chrome ?: false),
            "canDelete" to (!app.isDefault || allApps.size == 1),
            "playUrl" to "$serverUrl/${app.slug}/play",
        )
    }
    respondTemplate(
        "admin/apps.ftl",
        page("Apps") + mapOf(
            "apps" to cards,
            "templates" to AppTemplates.all.map {
                mapOf("id" to it.id, "name" to it.manifest.name, "summary" to it.manifest.description)
            },
            "reservedSlugs" to AppSlug.RESERVED.sorted().joinToString(", "),
            "notice" to notice,
            "createError" to createError,
            "deleteError" to deleteError,
            "linkError" to linkError,
            "liveLinks" to liveLinkRows(stores.apps, serverUrl),
            "playLocked" to PlayPassword(stores.serverSettings).isSet,
            "newSlug" to newSlug,
            "newName" to newName,
            "newTemplate" to newTemplate,
        ),
    )
}

private val APP_NOTICES = mapOf(
    "defaultChanged" to "Default app updated.",
    "deleted" to "App deleted.",
    "linkSaved" to "Live link saved: open apps switch now.",
    "linkDeleted" to "Live link removed.",
    "playLocked" to "Browser password saved.",
    "playOpen" to "Browser password removed.",
)
