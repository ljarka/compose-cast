package io.composecast.server.admin

import io.composecast.protocol.BrandConfig
import io.composecast.server.store.AiLessonStore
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
internal fun Route.settingsPages(
    settings: SettingsStore,
    publishing: ScreenPublishing,
    lessons: AiLessonStore? = null,
) {
    route("/settings") {
        get {
            val form = SettingsForm.current(settings)
            call.settingsPage(settings, form, problems = emptyList(), saved = "saved" in call.request.queryParameters)
        }
        // T-080: the screen AI's lessons; the people who create screens (editors) approve or remove them.
        lessons?.let { store ->
            post("/lessons/{lesson}/{decision}") {
                if (!call.adminUser.role.canEdit) return@post call.respond(HttpStatusCode.Forbidden)
                val id = call.parameters["lesson"]?.toIntOrNull()
                    ?: return@post call.respond(HttpStatusCode.NotFound)
                when (call.parameters["decision"]) {
                    "approve" -> store.approve(id, MAX_AI_LESSONS).first
                        ?: return@post call.respond(HttpStatusCode.NotFound)
                    "delete" -> if (!store.delete(id)) return@post call.respond(HttpStatusCode.NotFound)
                    else -> return@post call.respond(HttpStatusCode.NotFound)
                }
                call.seeOther("/admin/settings#lessons")
            }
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
                return@post call.settingsPage(settings, form, problems + listOfNotNull(failure), saved = false)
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
    val aiProvider: String = "",
    val aiBaseUrl: String = "",
    val aiModel: String = "",
    /** null = keep existing key, "" = clear key, non-empty = save new key. */
    val aiApiKeyUpdate: String? = null,
    val aiImageProvider: String = "",
    val aiImageBaseUrl: String = "",
    val aiImageModel: String = "",
    /** null = keep existing key, "" = clear key, non-empty = save new key. */
    val aiImageApiKeyUpdate: String? = null,
) {
    fun saveAppSettings(settings: SettingsStore) {
        settings[AppKeys.NAME] = brand.name
        settings[AppKeys.APPLICATION_ID] = applicationId
        settings[AppKeys.SERVER_URL] = serverUrl
        settings[AppKeys.DEBUG_MODE] = if (debugMode) "true" else ""
        settings[AppKeys.AI_PROVIDER] = aiProvider
        settings[AppKeys.AI_BASE_URL] = aiBaseUrl
        settings[AppKeys.AI_MODEL] = aiModel
        aiApiKeyUpdate?.let { settings[AppKeys.AI_API_KEY] = it }
        settings[AppKeys.AI_IMAGE_PROVIDER] = aiImageProvider
        settings[AppKeys.AI_IMAGE_BASE_URL] = aiImageBaseUrl
        settings[AppKeys.AI_IMAGE_MODEL] = aiImageModel
        aiImageApiKeyUpdate?.let { settings[AppKeys.AI_IMAGE_API_KEY] = it }
    }

    companion object {
        private val AI_PROVIDERS = setOf("", "ollama", "openai")
        private val AI_IMAGE_PROVIDERS = setOf("", "openai")

        fun current(settings: SettingsStore) = SettingsForm(
            brand = currentBrand(settings),
            applicationId = settings[AppKeys.APPLICATION_ID].orEmpty(),
            serverUrl = settings[AppKeys.SERVER_URL].orEmpty(),
            debugMode = settings[AppKeys.DEBUG_MODE] == "true",
            aiProvider = settings[AppKeys.AI_PROVIDER].orEmpty(),
            aiBaseUrl = settings[AppKeys.AI_BASE_URL].orEmpty(),
            aiModel = settings[AppKeys.AI_MODEL].orEmpty(),
            aiImageProvider = settings[AppKeys.AI_IMAGE_PROVIDER].orEmpty(),
            aiImageBaseUrl = settings[AppKeys.AI_IMAGE_BASE_URL].orEmpty(),
            aiImageModel = settings[AppKeys.AI_IMAGE_MODEL].orEmpty(),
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
            serverUrlProblem(serverUrl)?.let { problems += "serverUrl: $it" }
            val debugMode = fields["debugMode"] == "on"
            val aiProvider = fields["aiProvider"].orEmpty().lowercase()
            val aiBaseUrl = fields["aiBaseUrl"].orEmpty().trimEnd('/')
            val aiModel = fields["aiModel"].orEmpty()
            val aiApiKeyUpdate = when {
                fields["clearAiApiKey"] == "on" -> ""
                !fields["aiApiKey"].isNullOrEmpty() -> fields["aiApiKey"]
                else -> null
            }
            if (aiProvider !in AI_PROVIDERS) {
                problems += "aiProvider: expected none, ollama or openai, was '$aiProvider'"
            }
            if (aiProvider.isNotEmpty()) {
                if (aiBaseUrl.isEmpty()) {
                    problems += "aiBaseUrl: required when an AI provider is enabled"
                } else {
                    serverUrlProblem(aiBaseUrl)?.let { problems += "aiBaseUrl: $it" }
                }
                if (aiModel.isBlank()) problems += "aiModel: required when an AI provider is enabled"
            } else if (aiBaseUrl.isNotEmpty()) {
                serverUrlProblem(aiBaseUrl)?.let { problems += "aiBaseUrl: $it" }
            }
            val imageAi = parseImageAi(fields, problems)
            return SettingsForm(
                brand = brand,
                applicationId = applicationId,
                serverUrl = serverUrl,
                debugMode = debugMode,
                aiProvider = aiProvider,
                aiBaseUrl = aiBaseUrl,
                aiModel = aiModel,
                aiApiKeyUpdate = aiApiKeyUpdate,
                aiImageProvider = imageAi.provider,
                aiImageBaseUrl = imageAi.baseUrl,
                aiImageModel = imageAi.model,
                aiImageApiKeyUpdate = imageAi.apiKeyUpdate,
            ) to problems
        }

        private data class ImageAiFields(
            val provider: String,
            val baseUrl: String,
            val model: String,
            val apiKeyUpdate: String?,
        )

        private fun parseImageAi(fields: Map<String, String>, problems: MutableList<String>): ImageAiFields {
            val provider = fields["aiImageProvider"].orEmpty().lowercase()
            val baseUrl = fields["aiImageBaseUrl"].orEmpty().trimEnd('/')
            val model = fields["aiImageModel"].orEmpty()
            val apiKeyUpdate = when {
                fields["clearAiImageApiKey"] == "on" -> ""
                !fields["aiImageApiKey"].isNullOrEmpty() -> fields["aiImageApiKey"]
                else -> null
            }
            if (provider !in AI_IMAGE_PROVIDERS) {
                problems += "aiImageProvider: expected none or openai, was '$provider'"
            }
            if (provider.isNotEmpty()) {
                if (baseUrl.isEmpty()) {
                    problems += "aiImageBaseUrl: required when AI image generation is enabled"
                } else {
                    serverUrlProblem(baseUrl)?.let { problems += "aiImageBaseUrl: $it" }
                }
                if (model.isBlank()) problems += "aiImageModel: required when AI image generation is enabled"
            } else if (baseUrl.isNotEmpty()) {
                serverUrlProblem(baseUrl)?.let { problems += "aiImageBaseUrl: $it" }
            }
            return ImageAiFields(provider, baseUrl, model, apiKeyUpdate)
        }

        private fun serverUrlProblem(url: String): String? {
            if (url.isEmpty()) return null
            val uri = runCatching { URI(url) }.getOrNull()
            return when {
                uri == null || uri.host.isNullOrEmpty() -> "expected a URL like https://app.example.com, was '$url'"
                uri.scheme !in setOf("http", "https") -> "must start with https:// (or http:// for local testing)"
                else -> null
            }
        }
    }
}

private suspend fun ApplicationCall.settingsPage(
    settings: SettingsStore,
    form: SettingsForm,
    problems: List<String>,
    saved: Boolean,
) = respondTemplate(
    "admin/settings.ftl",
    page("Settings") + mapOf(
        "isAdmin" to (adminUser.role == Role.ADMIN),
        "brand" to form.brand,
        "applicationId" to form.applicationId,
        "serverUrl" to form.serverUrl,
        "debugMode" to form.debugMode,
        "aiProvider" to form.aiProvider,
        "aiBaseUrl" to form.aiBaseUrl,
        "aiModel" to form.aiModel,
        "hasAiApiKey" to !settings[AppKeys.AI_API_KEY].isNullOrEmpty(),
        "aiImageProvider" to form.aiImageProvider,
        "aiImageBaseUrl" to form.aiImageBaseUrl,
        "aiImageModel" to form.aiImageModel,
        "hasAiImageApiKey" to !settings[AppKeys.AI_IMAGE_API_KEY].isNullOrEmpty(),
        "problems" to problems,
        "saved" to saved,
        "hasLessons" to application.attributes.contains(AiLessonStoreKey),
        "lessons" to application.attributes.getOrNull(AiLessonStoreKey)?.list().orEmpty().map(::lessonRow),
        "maxLessons" to MAX_AI_LESSONS,
    ),
)

/** One row of the Settings lessons table (T-080). */
private fun lessonRow(lesson: AiLessonStore.Lesson) = mapOf(
    "id" to lesson.id,
    "approved" to lesson.approved,
    "text" to lesson.text,
    "signature" to lesson.signature,
    "protocolSuggestion" to lesson.protocolSuggestion.orEmpty(),
    "problem" to lesson.problem,
    "screenId" to lesson.screenId,
    "occurrences" to lesson.occurrences,
    "uses" to lesson.uses,
    "helped" to lesson.helped,
    "repeats" to lesson.repeats,
    "lastUsedAt" to lesson.lastUsedAt?.toString()?.take(16)?.replace('T', ' ').orEmpty(),
)
