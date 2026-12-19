package io.composecast.server.admin

import io.composecast.protocol.BrandConfig
import io.composecast.server.store.SettingsStore
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.PartData
import io.ktor.http.content.forEachPart
import io.ktor.server.application.ApplicationCall
import io.ktor.server.freemarker.respondTemplate
import io.ktor.server.request.receiveMultipart
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import kotlinx.serialization.json.Json
import java.net.URI

/**
 * App settings (T-007 A5): the brand (served by `/brand`, used by every screen; saving rebuilds the
 * screens through [ScreenPublishing.publishBrand]) and what an app build needs later (T-010:
 * name, applicationId, server URL), kept in `app_settings`. Admins only may change them. No logo:
 * developers set the launcher icon in their own app (ADR 0045).
 */
internal fun Route.settingsPages(settings: SettingsStore, publishing: ScreenPublishing) {
    route("/settings") {
        get {
            val form = SettingsForm.current(settings)
            call.settingsPage(form, problems = emptyList(), saved = "saved" in call.request.queryParameters)
        }
        post {
            if (call.adminUser.role != Role.ADMIN) return@post call.respond(HttpStatusCode.Forbidden)
            val (form, problems) = try {
                SettingsForm.receive(call, SettingsForm.current(settings))
            } catch (e: Exception) { // a body over the limit or a broken request
                SettingsForm.current(settings) to listOf("could not read the form (${e.message})")
            }
            val brandJson = Json.encodeToString(BrandConfig.serializer(), form.brand)
            val failure = if (problems.isEmpty()) {
                try {
                    publishing.publishBrand(brandJson)
                    null
                } catch (e: PublishException) {
                    "Not saved, nothing changed: ${e.message}"
                }
            } else {
                null
            }
            if (problems.isNotEmpty() || failure != null) {
                call.response.status(HttpStatusCode.UnprocessableEntity)
                return@post call.settingsPage(form, problems + listOfNotNull(failure), saved = false)
            }
            form.saveAppSettings(settings)
            call.seeOther("/admin/settings?saved")
        }
    }
}

/** Defaults when no brand was imported: the renderer's built-in look. */
private val DEFAULT_BRAND = BrandConfig(name = "My app", primaryColor = "#6200EE", secondaryColor = "#03DAC6")

/** The saved brand, or the built-in look named after the app (settings form, phone API). */
internal fun currentBrand(settings: SettingsStore): BrandConfig =
    settings[SettingsStore.BRAND]?.let { Json.decodeFromString(BrandConfig.serializer(), it) }
        ?: DEFAULT_BRAND.copy(name = settings[AppKeys.NAME] ?: DEFAULT_BRAND.name)

/** `app_settings` keys of the app build (T-010 reads them; names follow `compose-cast.properties`). */
internal object AppKeys {
    const val NAME = "app.name"
    const val APPLICATION_ID = "app.applicationId"
    const val SERVER_URL = "app.serverUrl"

    /** Admin debug mode: `"true"` shows copyable AI reference IDs next to headings. */
    const val DEBUG_MODE = "admin.debugMode"

    /** AI assistant provider config (`""`, `"ollama"`, or `"openai"`). */
    const val AI_PROVIDER = "ai.provider"
    const val AI_BASE_URL = "ai.baseUrl"
    const val AI_MODEL = "ai.model"
    const val AI_API_KEY = "ai.apiKey"

    /** AI image generation config (`""` or `"openai"`). */
    const val AI_IMAGE_PROVIDER = "ai.image.provider"
    const val AI_IMAGE_BASE_URL = "ai.image.baseUrl"
    const val AI_IMAGE_MODEL = "ai.image.model"
    const val AI_IMAGE_API_KEY = "ai.image.apiKey"
}

/** The form has no file fields: text values only. */
private const val MAX_FORM_FIELD_BYTES = 64L * 1024

/** Same rule as the `io.composecast.app` Gradle plugin (`ComposeCastAppConfig`). */
private val APPLICATION_ID = Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+")

/** The settings form: the brand plus the app's build settings. */
private data class SettingsForm(
    val brand: BrandConfig,
    val applicationId: String,
    val serverUrl: String,
    val debugMode: Boolean = false,
) {
    fun saveAppSettings(settings: SettingsStore) {
        settings[AppKeys.NAME] = brand.name
        settings[AppKeys.APPLICATION_ID] = applicationId
        settings[AppKeys.SERVER_URL] = serverUrl
        settings[AppKeys.DEBUG_MODE] = if (debugMode) "true" else ""
    }

    companion object {

        fun current(settings: SettingsStore) = SettingsForm(
            brand = currentBrand(settings),
            applicationId = settings[AppKeys.APPLICATION_ID].orEmpty(),
            serverUrl = settings[AppKeys.SERVER_URL].orEmpty(),
            debugMode = settings[AppKeys.DEBUG_MODE] == "true",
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
            val debugMode = fields["debugMode"] == "on"
            return SettingsForm(
                brand = brand,
                applicationId = applicationId,
                serverUrl = serverUrl,
                debugMode = debugMode,
            ) to problems
        }
    }
}

private suspend fun ApplicationCall.settingsPage(form: SettingsForm, problems: List<String>, saved: Boolean) =
    respondTemplate(
        "admin/settings.ftl",
        page("Settings") + mapOf(
            "isAdmin" to (adminUser.role == Role.ADMIN),
            "brand" to form.brand,
            "applicationId" to form.applicationId,
            "serverUrl" to form.serverUrl,
            "debugMode" to form.debugMode,
            "problems" to problems,
            "saved" to saved,
        ),
    )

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
