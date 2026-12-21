package io.composecast.server.admin

import io.composecast.protocol.BrandConfig
import io.composecast.server.store.AppStore
import io.composecast.server.store.ServerSettingsStore
import io.composecast.server.store.SettingsStore
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.PartData
import io.ktor.http.content.forEachPart
import io.ktor.server.application.ApplicationCall
import io.ktor.server.freemarker.respondTemplate
import io.ktor.server.request.receiveMultipart
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import kotlinx.serialization.json.Json
import java.net.URI

/**
 * Per-app settings (`/admin/apps/{slug}/settings`, T-007 A5, T-091): the app display name
 * (`apps.name` = single source of truth, synced with `BrandConfig.name`), brand colors, build
 * metadata (`app.applicationId`, `app.serverUrl`), and per-app team access (app admins and server
 * admins can grant/revoke `editor`/`admin` on this app). Server-wide `debugMode` lives on
 * `/admin/server`.
 */
internal fun Route.settingsPages(auth: AdminAuth, apps: AppStore) {
    route("/settings") {
        get {
            val ctx = call.appContext
            val form = SettingsForm.current(ctx.settings, apps)
            call.settingsPage(
                auth,
                apps,
                form,
                problems = emptyList(),
                saved = "saved" in call.request.queryParameters,
                accessUpdated = "accessUpdated" in call.request.queryParameters,
            )
        }
        post {
            val ctx = call.appContext
            if (ctx.effectiveRole != Role.ADMIN) return@post call.respond(HttpStatusCode.Forbidden)
            val (form, problems) = try {
                SettingsForm.receive(call, SettingsForm.current(ctx.settings, apps))
            } catch (e: Exception) { // a body over the limit or a broken request
                SettingsForm.current(ctx.settings, apps) to listOf("could not read the form (${e.message})")
            }
            val brandJson = Json.encodeToString(BrandConfig.serializer(), form.brand)
            val failure = if (problems.isEmpty()) {
                try {
                    ctx.publishing.publishBrand(brandJson)
                    null
                } catch (e: PublishException) {
                    "Not saved, nothing changed: ${e.message}"
                }
            } else {
                null
            }
            if (problems.isNotEmpty() || failure != null) {
                call.response.status(HttpStatusCode.UnprocessableEntity)
                return@post call.settingsPage(
                    auth,
                    apps,
                    form,
                    problems + listOfNotNull(failure),
                    saved = false,
                )
            }
            form.saveAppSettings(ctx.settings, apps)
            call.seeOther("${ctx.basePath}/settings?saved")
        }
    }
    route("/members") {
        post {
            val ctx = call.appContext
            if (ctx.effectiveRole != Role.ADMIN) return@post call.respond(HttpStatusCode.Forbidden)
            val form = call.receiveParameters()
            val userId = form["userId"]?.toIntOrNull() ?: return@post call.respond(HttpStatusCode.BadRequest)
            val role = form["role"].orEmpty().trim()
            if (auth.findUser(userId) == null) return@post call.respond(HttpStatusCode.NotFound)
            if (role !in AppStore.ALLOWED_MEMBER_ROLES) return@post call.respond(HttpStatusCode.UnprocessableEntity)
            apps.setMember(ctx.slug, userId, role)
            call.seeOther("${ctx.basePath}/settings?accessUpdated#access")
        }
        post("/{userId}/remove") {
            val ctx = call.appContext
            if (ctx.effectiveRole != Role.ADMIN) return@post call.respond(HttpStatusCode.Forbidden)
            val userId = call.parameters["userId"]?.toIntOrNull()
                ?: return@post call.respond(HttpStatusCode.NotFound)
            apps.removeMember(ctx.slug, userId)
            call.seeOther("${ctx.basePath}/settings?accessUpdated#access")
        }
    }
}

/** Defaults when no brand was imported: the renderer's built-in look. */
private val DEFAULT_BRAND = BrandConfig(name = "My app", primaryColor = "#6200EE", secondaryColor = "#03DAC6")

/** The saved brand, or the built-in look named after the app (settings form, phone API). */
internal fun currentBrand(settings: SettingsStore, apps: AppStore? = null): BrandConfig =
    settings[SettingsStore.BRAND]?.let { Json.decodeFromString(BrandConfig.serializer(), it) }
        ?: DEFAULT_BRAND.copy(name = apps?.get(settings.appId)?.name ?: DEFAULT_BRAND.name)

/** Setting keys: per-app (`app_settings`) and server-wide (`server_settings`, ADR 0062 §3). */
internal object AppKeys {
    const val APPLICATION_ID = "app.applicationId"
    const val SERVER_URL = "app.serverUrl"

    /** Admin debug mode (server-wide): `"true"` shows copyable AI reference IDs next to headings. */
    const val DEBUG_MODE = ServerSettingsStore.DEBUG_MODE

    /** AI assistant provider config (server-wide: `""`, `"ollama"`, or `"openai"`). */
    const val AI_PROVIDER = ServerSettingsStore.AI_PROVIDER
    const val AI_BASE_URL = ServerSettingsStore.AI_BASE_URL
    const val AI_MODEL = ServerSettingsStore.AI_MODEL
    const val AI_API_KEY = ServerSettingsStore.AI_API_KEY

    /** AI image generation config (server-wide: `""` or `"openai"`). */
    const val AI_IMAGE_PROVIDER = ServerSettingsStore.AI_IMAGE_PROVIDER
    const val AI_IMAGE_BASE_URL = ServerSettingsStore.AI_IMAGE_BASE_URL
    const val AI_IMAGE_MODEL = ServerSettingsStore.AI_IMAGE_MODEL
    const val AI_IMAGE_API_KEY = ServerSettingsStore.AI_IMAGE_API_KEY
}

/** The form has no file fields: text values only. */
private const val MAX_FORM_FIELD_BYTES = 64L * 1024

/** Same rule as the `io.composecast.app` Gradle plugin (`ComposeCastAppConfig`). */
private val APPLICATION_ID = Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+")

/** `Name: value` of one HTTP header the server does not set itself. */
private val WEBHOOK_HEADER =
    Regex(
        "(?i)(?!(host|content-length|content-type|connection|accept)\\s*:)" +
            "[A-Za-z0-9-]{1,64}\\s*:\\s*[\\x20-\\x7E]{1,1024}",
    )

/** The settings form: the brand plus the app's build settings. */
private data class SettingsForm(
    val brand: BrandConfig,
    val applicationId: String,
    val serverUrl: String,
    /** Where app events go (T-099, ADR 0067) and one header sent with them. */
    val webhookUrl: String,
    val webhookHeader: String,
) {
    fun saveAppSettings(settings: SettingsStore, apps: AppStore) {
        apps.rename(settings.appId, brand.name)
        settings[AppKeys.APPLICATION_ID] = applicationId
        settings[AppKeys.SERVER_URL] = serverUrl
        settings[SettingsStore.EVENT_WEBHOOK_URL] = webhookUrl
        settings[SettingsStore.EVENT_WEBHOOK_HEADER] = webhookHeader
    }

    companion object {

        fun current(settings: SettingsStore, apps: AppStore) = SettingsForm(
            brand = currentBrand(settings, apps),
            applicationId = settings[AppKeys.APPLICATION_ID].orEmpty(),
            serverUrl = settings[AppKeys.SERVER_URL].orEmpty(),
            webhookUrl = settings[SettingsStore.EVENT_WEBHOOK_URL].orEmpty(),
            webhookHeader = settings[SettingsStore.EVENT_WEBHOOK_HEADER].orEmpty(),
        )

        /** Reads the multipart form; returns it with every problem, each starting with the field name. */
        suspend fun receive(call: ApplicationCall, current: SettingsForm): Pair<SettingsForm, List<String>> {
            val fields = mutableMapOf<String, String>()
            call.receiveMultipart(formFieldLimit = MAX_FORM_FIELD_BYTES).forEachPart { part ->
                if (part is PartData.FormItem) part.name?.let { fields[it] = part.value.trim() }
                part.dispose()
            }
            fun optional(name: String) = fields[name]?.takeIf { it.isNotEmpty() }
            val brand = current.brand.copy(
                name = fields["name"].orEmpty(),
                primaryColor = fields["primaryColor"].orEmpty(),
                secondaryColor = fields["secondaryColor"].orEmpty(),
                backgroundColor = fields["backgroundColor"].orEmpty(),
                surfaceColor = optional("surfaceColor"),
                textColor = optional("textColor"),
                outlineColor = optional("outlineColor"),
                darkPrimaryColor = optional("darkPrimaryColor"),
                darkSecondaryColor = optional("darkSecondaryColor"),
                darkBackgroundColor = optional("darkBackgroundColor"),
                darkSurfaceColor = optional("darkSurfaceColor"),
                darkTextColor = optional("darkTextColor"),
                darkOutlineColor = optional("darkOutlineColor"),
            )
            val problems = brand.problems().toMutableList()
            val applicationId = fields["applicationId"].orEmpty()
            if (applicationId.isNotEmpty() && !APPLICATION_ID.matches(applicationId)) {
                problems += "applicationId: expected a package name like com.example.app, was '$applicationId'"
            }
            val serverUrl = fields["serverUrl"].orEmpty().trimEnd('/')
            urlProblem(serverUrl)?.let { problems += "serverUrl: $it" }
            val webhookUrl = fields["webhookUrl"].orEmpty()
            urlProblem(webhookUrl)?.let { problems += "webhookUrl: $it" }
            val webhookHeader = fields["webhookHeader"].orEmpty()
            if (webhookHeader.isNotEmpty() && !WEBHOOK_HEADER.matches(webhookHeader)) {
                problems += "webhookHeader: expected 'Name: value', e.g. Authorization: Bearer {{secret.WEBHOOK}}"
            }
            return SettingsForm(
                brand = brand,
                applicationId = applicationId,
                serverUrl = serverUrl,
                webhookUrl = webhookUrl,
                webhookHeader = webhookHeader,
            ) to problems
        }
    }
}

private suspend fun ApplicationCall.settingsPage(
    auth: AdminAuth,
    apps: AppStore,
    form: SettingsForm,
    problems: List<String>,
    saved: Boolean,
    accessUpdated: Boolean = false,
) {
    val ctx = appContext
    val allUsers = auth.listUsers()
    val byId = allUsers.associateBy { it.id }
    val memberRows = apps.members(ctx.slug).mapNotNull { m ->
        val u = byId[m.userId] ?: return@mapNotNull null
        mapOf("userId" to u.id, "email" to u.email, "role" to m.role)
    }
    val nonAdmins = allUsers.filter { it.role != Role.ADMIN }.map { mapOf("id" to it.id, "email" to it.email) }
    respondTemplate(
        "admin/settings.ftl",
        page("Settings") + mapOf(
            "isAppAdmin" to (ctx.effectiveRole == Role.ADMIN),
            "slug" to ctx.slug,
            "brand" to form.brand,
            "applicationId" to form.applicationId,
            "serverUrl" to form.serverUrl,
            // Read-only viewers do not see where events go: the URL may carry a token.
            "webhookUrl" to if (ctx.effectiveRole == Role.ADMIN) form.webhookUrl else "",
            "webhookHeader" to if (ctx.effectiveRole == Role.ADMIN) form.webhookHeader else "",
            "problems" to problems,
            "saved" to saved,
            "accessUpdated" to accessUpdated,
            "members" to memberRows,
            "assignableUsers" to nonAdmins,
        ),
    )
}

/** A problem with [url] (an http(s) URL with a host), or null; empty is no problem. */
internal fun urlProblem(url: String): String? {
    if (url.isEmpty()) return null
    val uri = runCatching { URI(url) }.getOrNull()
    return when {
        uri == null || uri.host.isNullOrEmpty() -> "expected a URL like https://app.example.com, was '$url'"
        uri.scheme !in setOf("http", "https") -> "must start with https:// (or http:// for local testing)"
        else -> null
    }
}
