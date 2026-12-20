package io.composecast.server.admin

import io.composecast.server.store.AiLessonStore
import io.composecast.server.store.AiTraceStore
import io.composecast.server.store.AppStore
import io.composecast.server.store.ServerSettingsStore
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.freemarker.respondTemplate
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * `/admin/agents` (T-084, T-092): personal server-wide MCP agent tokens shared across all apps.
 * Effective permissions on each app are `min(token.role, account's role on that app)`.
 * The server-wide AI providers (server admins), AI lessons (editors of any app + admins) and
 * AI traces + provider probe (T-095) live here too.
 */
internal fun Route.agentsPages(
    tokens: AgentTokens?,
    apps: AppStore,
    serverSettings: ServerSettingsStore,
    lessons: AiLessonStore?,
    aiClient: ComponentAiClient = ComponentAiClient(),
) {
    get("/tokens") { call.seeOther("/admin/agents#tokens") }
    route("/agents") {
        get {
            val notice = NOTICES.entries.firstOrNull { it.key in call.request.queryParameters }?.value.orEmpty()
            call.agentsPage(tokens, apps, serverSettings, notice = notice)
        }
        post("/ai") {
            if (call.adminUser.role != Role.ADMIN) return@post call.respond(HttpStatusCode.Forbidden)
            val (form, problems) = AiForm.receive(
                call.receiveParameters().entries().associate { (k, v) ->
                    k to v.firstOrNull().orEmpty().trim()
                },
            )
            if (problems.isNotEmpty()) {
                call.response.status(HttpStatusCode.UnprocessableEntity)
                return@post call.agentsPage(tokens, apps, serverSettings, ai = form, aiProblems = problems)
            }
            form.save(serverSettings)
            call.seeOther("/admin/agents?saved#ai")
        }
        post("/probe") {
            if (!canEditAnyApp(call.adminUser, apps)) return@post call.respond(HttpStatusCode.Forbidden)
            val traceStore = call.application.attributes.getOrNull(AiTraceStoreKey)
            val result = withContext(Dispatchers.IO) {
                probeAiProvider(serverSettings, aiClient, traceStore, call.adminUser.id)
            }
            call.seeOther("/admin/agents?probed=${result.status.urlEncoded()}#traces")
        }
        lessons?.let { store ->
            post("/lessons/{lesson}/{decision}") {
                if (!canEditAnyApp(call.adminUser, apps)) return@post call.respond(HttpStatusCode.Forbidden)
                val id = call.parameters["lesson"]?.toIntOrNull()
                    ?: return@post call.respond(HttpStatusCode.NotFound)
                when (call.parameters["decision"]) {
                    "approve" -> store.approve(id, MAX_AI_LESSONS).first
                        ?: return@post call.respond(HttpStatusCode.NotFound)
                    "delete" -> if (!store.delete(id)) return@post call.respond(HttpStatusCode.NotFound)
                    else -> return@post call.respond(HttpStatusCode.NotFound)
                }
                call.seeOther("/admin/agents#lessons")
            }
        }
        tokens?.let { agentTokens ->
            post("/tokens") {
                val form = call.receiveParameters()
                val name = form["name"].orEmpty()
                val role = Role.of(form["role"].orEmpty())
                val validity = form["validity"].orEmpty()
                val maxRole = maxTokenRole(call.adminUser, apps)
                val effectiveUser = call.adminUser.copy(role = maxRole)
                val created = try {
                    requireNotNull(role) { "Choose a role." }
                    require(validity in AgentTokens.VALIDITY) { "Choose how long the token is valid." }
                    agentTokens.create(effectiveUser, name, role, AgentTokens.VALIDITY.getValue(validity))
                } catch (e: IllegalArgumentException) {
                    call.response.status(HttpStatusCode.UnprocessableEntity)
                    return@post call.agentsPage(
                        agentTokens,
                        apps,
                        serverSettings,
                        tokenError = e.message.orEmpty(),
                        newTokenName = name,
                    )
                }
                // Shown on this response only: the token is not stored and cannot be shown again.
                call.agentsPage(agentTokens, apps, serverSettings, created = created)
            }
            post("/tokens/{id}/revoke") {
                if (!agentTokens.revoke(call.adminUser, call.parameters["id"].orEmpty())) {
                    return@post call.respond(HttpStatusCode.NotFound)
                }
                call.seeOther("/admin/agents?revoked#tokens")
            }
        }
    }
}

private fun maxTokenRole(user: AdminUser, apps: AppStore): Role {
    if (user.role == Role.ADMIN) return Role.ADMIN
    val memberships = apps.membershipsFor(user.id)
    return memberships.mapNotNull { Role.of(it.role) }.maxOrNull() ?: Role.VIEWER
}

private val NOTICES = mapOf(
    "revoked" to "Token revoked.",
    "saved" to "AI settings saved.",
)

private val PROBE_NOTICES = mapOf(
    AiTraceStore.STATUS_OK to "Provider probe OK — canary echoed verbatim.",
    AiTraceStore.STATUS_REDACTED to
        "Provider probe detected redaction/alteration — check the top __probe__ row below and disable PII guardrails.",
    AiTraceStore.STATUS_FAILURE to "Provider probe failed — check the top __probe__ row below.",
    "unconfigured" to "AI provider is not configured.",
)

/** Where the MCP endpoint is mounted (inside `/admin`). */
internal const val MCP_PATH = "/admin/api/mcp"

private suspend fun ApplicationCall.agentsPage(
    tokens: AgentTokens?,
    apps: AppStore,
    serverSettings: ServerSettingsStore,
    notice: String = "",
    ai: AiForm = AiForm.current(serverSettings),
    aiProblems: List<String> = emptyList(),
    tokenError: String = "",
    newTokenName: String = "",
    created: AgentTokens.Created? = null,
) {
    val user = adminUser
    val maxRole = maxTokenRole(user, apps)
    val canCreate = maxRole.canEdit
    val endpoint = (publicServerUrl() ?: "https://<your server>") + MCP_PATH
    val lessons = application.attributes.getOrNull(AiLessonStoreKey)
    val traces = application.attributes.getOrNull(AiTraceStoreKey)
    val probed = request.queryParameters["probed"]
    respondTemplate(
        "admin/agents.ftl",
        page("Agents") + mapOf(
            "canEdit" to canCreate,
            "isAdmin" to (user.role == Role.ADMIN),
            "canManageLessons" to canEditAnyApp(user, apps),
            "hasAi" to hasAi,
            "aiProblems" to aiProblems,
            "aiProvider" to ai.provider,
            "aiBaseUrl" to ai.baseUrl,
            "aiModel" to ai.model,
            "hasAiApiKey" to !serverSettings[AppKeys.AI_API_KEY].isNullOrEmpty(),
            "aiImageProvider" to ai.imageProvider,
            "aiImageBaseUrl" to ai.imageBaseUrl,
            "aiImageModel" to ai.imageModel,
            "hasAiImageApiKey" to !serverSettings[AppKeys.AI_IMAGE_API_KEY].isNullOrEmpty(),
            "hasLessons" to (lessons != null),
            "lessons" to lessons?.list().orEmpty().map(::lessonRow),
            "maxLessons" to MAX_AI_LESSONS,
            "hasTraces" to (traces != null),
            "traces" to traces?.list(limit = AiTraceStore.DEFAULT_LIMIT).orEmpty().map(::traceRow),
            "maxTraces" to AiTraceStore.DEFAULT_LIMIT,
            "probeNotice" to probed?.let(PROBE_NOTICES::get).orEmpty(),
            "probeOk" to (probed == AiTraceStore.STATUS_OK),
            "notice" to notice,
            "hasTokens" to (tokens != null),
            "tokens" to tokens?.takeIf { canCreate }?.list(user).orEmpty().map { t ->
                mapOf(
                    "id" to t.id,
                    "name" to t.name,
                    "role" to t.role,
                    "prefix" to t.prefix,
                    *timeFields("createdAt", t.createdAt).toTypedArray(),
                    *timeFields("expiresAt", t.expiresAt).toTypedArray(),
                    *timeFields("lastUsedAt", t.lastUsedAt).toTypedArray(),
                )
            },
            "roles" to Role.entries.filter { it <= maxRole }.map { it.id },
            "defaultRole" to Role.EDITOR.coerceAtMost(maxRole).id,
            "validities" to AgentTokens.VALIDITY.keys.toList(),
            "endpoint" to endpoint,
            "tokenError" to tokenError,
            "newTokenName" to newTokenName,
            "createdToken" to (created?.token ?: ""),
            "createdName" to (created?.info?.name ?: ""),
            "command" to (
                created?.let {
                    "claude mcp add --transport http compose-cast $endpoint " +
                        "--header \"Authorization: Bearer ${it.token}\""
                } ?: ""
                ),
        ),
    )
}

/** One row of the traces table (T-095, shown on `/admin/agents`). */
internal fun traceRow(trace: AiTraceStore.Trace) = mapOf(
    "id" to trace.id,
    "appId" to trace.appId.orEmpty(),
    "screenId" to trace.screenId,
    "provider" to trace.provider,
    "model" to trace.model,
    "requestBytes" to trace.requestBytes,
    "messagesCount" to trace.messagesCount,
    "status" to trace.status,
    "statusClass" to when (trace.status) {
        AiTraceStore.STATUS_OK -> "status-published"
        AiTraceStore.STATUS_INVALID -> "status-draft"
        AiTraceStore.STATUS_FAILURE, AiTraceStore.STATUS_REDACTED -> "status-error"
        else -> "status-unpublished"
    },
    "latencyMs" to trace.latencyMs,
    "detail" to trace.detail.orEmpty(),
    *timeFields("createdAt", trace.createdAt).toTypedArray(),
)

/** One row of the lessons table (T-080, shown on `/admin/agents`). */
internal fun lessonRow(lesson: AiLessonStore.Lesson) = mapOf(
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

/** The AI providers form: the assistant (chat) and image generation, kept in `server_settings`. */
internal data class AiForm(
    val provider: String = "",
    val baseUrl: String = "",
    val model: String = "",
    /** null = keep the saved key, "" = clear it, else the new key. */
    val apiKeyUpdate: String? = null,
    val imageProvider: String = "",
    val imageBaseUrl: String = "",
    val imageModel: String = "",
    /** null = keep the saved key, "" = clear it, else the new key. */
    val imageApiKeyUpdate: String? = null,
) {
    fun save(settings: ServerSettingsStore) {
        settings[AppKeys.AI_PROVIDER] = provider
        settings[AppKeys.AI_BASE_URL] = baseUrl
        settings[AppKeys.AI_MODEL] = model
        apiKeyUpdate?.let { settings[AppKeys.AI_API_KEY] = it }
        settings[AppKeys.AI_IMAGE_PROVIDER] = imageProvider
        settings[AppKeys.AI_IMAGE_BASE_URL] = imageBaseUrl
        settings[AppKeys.AI_IMAGE_MODEL] = imageModel
        imageApiKeyUpdate?.let { settings[AppKeys.AI_IMAGE_API_KEY] = it }
    }

    companion object {
        private val PROVIDERS = setOf("", "ollama", "openai")
        private val IMAGE_PROVIDERS = setOf("", "openai")

        fun current(settings: ServerSettingsStore) = AiForm(
            provider = settings[AppKeys.AI_PROVIDER].orEmpty(),
            baseUrl = settings[AppKeys.AI_BASE_URL].orEmpty(),
            model = settings[AppKeys.AI_MODEL].orEmpty(),
            imageProvider = settings[AppKeys.AI_IMAGE_PROVIDER].orEmpty(),
            imageBaseUrl = settings[AppKeys.AI_IMAGE_BASE_URL].orEmpty(),
            imageModel = settings[AppKeys.AI_IMAGE_MODEL].orEmpty(),
        )

        /** The form from its fields, with every problem (each starting with the field name). */
        fun receive(fields: Map<String, String>): Pair<AiForm, List<String>> {
            val problems = mutableListOf<String>()
            val chat = provider(fields, "ai", "aiProvider", PROVIDERS, "an AI provider is enabled", problems)
            val image =
                provider(
                    fields,
                    "aiImage",
                    "aiImageProvider",
                    IMAGE_PROVIDERS,
                    "AI image generation is enabled",
                    problems,
                )
            return AiForm(
                provider = chat.provider,
                baseUrl = chat.baseUrl,
                model = chat.model,
                apiKeyUpdate = chat.keyUpdate(fields["clearAiApiKey"], fields["aiApiKey"]),
                imageProvider = image.provider,
                imageBaseUrl = image.baseUrl,
                imageModel = image.model,
                imageApiKeyUpdate = image.keyUpdate(fields["clearAiImageApiKey"], fields["aiImageApiKey"]),
            ) to problems
        }

        private class Provider(val provider: String, val baseUrl: String, val model: String) {
            fun keyUpdate(clear: String?, key: String?): String? = when {
                clear == "on" -> ""
                !key.isNullOrEmpty() -> key
                else -> null
            }
        }

        @Suppress("LongParameterList")
        private fun provider(
            fields: Map<String, String>,
            prefix: String,
            providerField: String,
            allowed: Set<String>,
            enabled: String,
            problems: MutableList<String>,
        ): Provider {
            val provider = fields[providerField].orEmpty().lowercase()
            val baseUrl = fields["${prefix}BaseUrl"].orEmpty().trimEnd('/')
            val model = fields["${prefix}Model"].orEmpty()
            if (provider !in allowed) {
                problems +=
                    "$providerField: expected ${allowed.map {
                        it.ifEmpty { "none" }
                    }.joinToString(", ")}, was '$provider'"
            }
            if (provider.isNotEmpty() && baseUrl.isEmpty()) problems += "${prefix}BaseUrl: required when $enabled"
            urlProblem(baseUrl)?.let { problems += "${prefix}BaseUrl: $it" }
            if (provider.isNotEmpty() && model.isBlank()) problems += "${prefix}Model: required when $enabled"
            return Provider(provider, baseUrl, model)
        }
    }
}
