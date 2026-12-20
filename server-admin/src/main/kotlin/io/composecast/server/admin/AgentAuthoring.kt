package io.composecast.server.admin

import io.composecast.protocol.ChromeIcons
import io.composecast.protocol.ChromeJson
import io.composecast.protocol.ComponentDefinition
import io.composecast.protocol.ComponentJson
import io.composecast.protocol.ScreenJson
import io.composecast.server.mcp.AiProbeResult
import io.composecast.server.mcp.AiTraceSummary
import io.composecast.server.mcp.AppBuilding
import io.composecast.server.mcp.AppSummary
import io.composecast.server.mcp.CheckResult
import io.composecast.server.mcp.ComponentSummary
import io.composecast.server.mcp.PreviewLink
import io.composecast.server.mcp.RenderResult
import io.composecast.server.mcp.ScreenAuthoring
import io.composecast.server.mcp.ScreenSource
import io.composecast.server.mcp.ScreenSummary
import io.composecast.server.store.ScreenStore
import io.composecast.server.store.SettingsStore
import io.ktor.server.application.ApplicationCall
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * The MCP tools' backend (T-084, multi-app T-092): the same stores, checks and publishing as the
 * panel's editor, for one agent request. A single shared server-wide token can target any app via
 * [forApp]; effective permissions on each app are `min(token.role, effectiveAppRole(user, app))`.
 * Data sources are server-owned for agents (ADR 0036, ADR 0060): screens are shown without `data`,
 * and a saved screen always keeps the stored `data`.
 */
internal class AgentAuthoring(
    private val call: ApplicationCall,
    private val identity: AgentTokens.Identity,
    private val stores: AdminStores,
    private val allPublishing: AppPublishing,
    private val appSlug: String? = null,
    private val aiClient: ComponentAiClient = ComponentAiClient(),
) : ScreenAuthoring {
    private val previewOwner = "agent:${identity.user.id}:${identity.name}"

    private val resolvedSlug: String by lazy {
        if (appSlug != null) {
            requireNotNull(stores.apps.get(appSlug)) { "Unknown app '$appSlug'. list_apps shows the apps." }.slug
        } else {
            requireNotNull(stores.apps.default()) { "No apps on this server." }.slug
        }
    }

    private val screens: ScreenStore by lazy { stores.screens.forApp(resolvedSlug) }
    private val settings: SettingsStore by lazy { stores.settings.forApp(resolvedSlug) }
    private val publishing: ScreenPublishing by lazy { allPublishing.forApp(resolvedSlug) }

    override fun apps(): List<AppSummary> = stores.apps.list().map { app ->
        val role = minOf(identity.role, effectiveAppRole(identity.user, stores.apps, app.slug))
        AppSummary(slug = app.slug, name = app.name, isDefault = app.isDefault, role = role.id)
    }

    override fun forApp(slug: String?): ScreenAuthoring {
        val target = if (slug == null) {
            requireNotNull(stores.apps.default()) { "No apps on this server." }.slug
        } else {
            requireNotNull(stores.apps.get(slug)) { "Unknown app '$slug'. list_apps shows the apps." }.slug
        }
        return AgentAuthoring(call, identity, stores, allPublishing, target, aiClient)
    }

    override fun canEdit(): Boolean =
        minOf(identity.role, effectiveAppRole(identity.user, stores.apps, resolvedSlug)).canEdit

    override fun formatNotes(): String = buildString {
        append("## This server\n\n")
        append("Screen ids: lowercase letters, digits, `-` and `_` (`[a-z0-9][a-z0-9_-]{0,63}`).\n")
        append("Navigate only to screens that exist (list_screens) or that you create with save_draft.\n")
        append("Data sources (`data`) are set up in the admin panel; reuse them by name.\n")
        append("Icons for `toolbar` actions and navigation items: ${ChromeIcons.NAMES.joinToString()}.")
        call.application.attributes.getOrNull(AiLessonStoreKey)?.approved()?.let { append(lessonsPromptSection(it)) }
    }

    override fun screens(): List<ScreenSummary> {
        val home = settings[SettingsStore.HOME_SCREEN]?.takeIf { it.isNotBlank() } ?: "main"
        return ordered(screens.list(), settings[SettingsStore.SCREEN_ORDER]).map { stored ->
            val title = (stored.draftJson ?: stored.liveJson)?.let { ScreenJson.check(it).screen?.title } ?: stored.id
            ScreenSummary(stored.id, title, screenStatus(stored), home = stored.id == home)
        }
    }

    override fun screen(id: String): ScreenSource? = screens.get(id)?.let { stored ->
        ScreenSource(
            id = stored.id,
            status = screenStatus(stored),
            draftJson = stored.draftJson?.let(::withoutData),
            liveJson = stored.liveJson?.let(::withoutData),
            dataSources = storedData(stored)?.keys?.toList().orEmpty(),
        )
    }

    override fun components(): List<ComponentSummary> = appCustomComponents(stores, resolvedSlug).values.map { c ->
        ComponentSummary(
            id = c.id,
            title = c.title,
            description = c.description,
            params = c.params.mapValues { (_, p) ->
                listOfNotNull(
                    p.type.name.lowercase(),
                    p.default?.let { "default \"$it\"" } ?: "required",
                    p.description.takeIf { it.isNotBlank() },
                ).joinToString(", ")
            },
        )
    }

    override fun brand(): String = brandColors(currentBrand(settings))

    override fun check(id: String, json: String): CheckResult = checked(id, json).result

    override fun render(id: String, json: String, dark: Boolean): RenderResult {
        val checked = checked(id, json)
        val canonical = checked.canonical ?: return RenderResult(null, "", checked.result.problems)
        return try {
            val renderer = call.application.attributes.getOrNull(PhoneRendererKey)
            if (renderer == null) {
                RenderResult(
                    null,
                    "No phone renderer on this server; the Remote Compose tree:\n" + publishing.describe(canonical),
                )
            } else {
                val rendered = renderer.renderWithLayout(publishing.document(canonical), dark)
                val layout = rendered.layout?.let { l ->
                    "Phone ${l.width}×${l.height} px; laid-out nodes:\n" + l.nodes.joinToString("\n") {
                        "- ${it.description}: [${it.left}, ${it.top}, ${it.right}, ${it.bottom}]"
                    }
                }.orEmpty()
                RenderResult(rendered.png, layout)
            }
        } catch (e: PublishException) {
            RenderResult(null, "", listOf("Cannot render: ${e.message}"))
        } catch (e: IllegalStateException) {
            RenderResult(null, "", listOf("Cannot render: ${e.message}"))
        }
    }

    override fun saveDraft(id: String, json: String): CheckResult {
        val checked = checked(id, json)
        val canonical = checked.canonical ?: return checked.result
        val before = screens.get(id)?.let { it.draftJson ?: it.liveJson }.orEmpty()
        call.draftUndoHistory.record(id, DraftUndoHistory.Snapshot(before, ""), canonical, resolvedSlug)
        screens.saveDraft(id, canonical)
        publishing.updatePreview(canonical, previewOwner) // the agent's phone preview follows
        return checked.result
    }

    override fun previewLink(id: String): PreviewLink {
        val stored = screens.get(id) ?: return PreviewLink(null, listOf("No screen '$id'."))
        val json = stored.draftJson ?: stored.liveJson ?: return PreviewLink(null, listOf("Screen '$id' is empty."))
        val serverUrl = call.publicServerUrl() ?: return PreviewLink(null, listOf("Unknown server address."))
        return try {
            PreviewLink("$serverUrl/$resolvedSlug/connect?screen=${publishing.preview(json, previewOwner)}")
        } catch (e: PublishException) {
            PreviewLink(null, listOf("No preview: ${e.message}"))
        }
    }

    override fun publish(id: String): CheckResult {
        val stored = screens.get(id) ?: return CheckResult(listOf("No screen '$id'."))
        val json =
            stored.draftJson ?: return CheckResult(emptyList(), notes = listOf("No draft: '$id' is already live."))
        val screen = ScreenJson.check(json).screen
            ?: return CheckResult(listOf("The stored draft is invalid; save_draft a fixed one first."))
        publishOrProblem { publishing.publish(id, ScreenJson.encode(screen), identity.label) }
            ?.let { return CheckResult(listOf(it)) }
        call.draftUndoHistory.clear(id, resolvedSlug)
        return CheckResult(emptyList())
    }

    override fun navigation(): String = ChromeJson.encode(publishing.navigation())

    override fun setNavigation(json: String): CheckResult {
        val checked = ChromeJson.checkNavigation(json)
        val navigation = checked.navigation ?: return CheckResult(checked.problems)
        publishOrProblem { publishing.publishNavigation(ChromeJson.encode(navigation)) }
            ?.let { return CheckResult(listOf(it)) }
        return CheckResult(emptyList())
    }

    override fun building(): AppBuilding = AgentAppBuilding(call, identity, stores, allPublishing, resolvedSlug)

    override fun aiTraces(app: String?, limit: Int): List<AiTraceSummary> {
        if (app != null) {
            requireNotNull(stores.apps.get(app)) { "Unknown app '$app'. list_apps shows the apps." }
        }
        val traceStore = call.application.attributes.getOrNull(AiTraceStoreKey) ?: return emptyList()
        return traceStore.list(appId = app, limit = limit).map { t ->
            AiTraceSummary(
                id = t.id,
                appId = t.appId,
                screenId = t.screenId,
                userId = t.userId,
                turnId = t.turnId,
                provider = t.provider,
                model = t.model,
                requestBytes = t.requestBytes,
                messagesCount = t.messagesCount,
                status = t.status,
                latencyMs = t.latencyMs,
                detail = t.detail,
                createdAt = t.createdAt.toString(),
            )
        }
    }

    override suspend fun probeAi(): AiProbeResult {
        val traceStore = call.application.attributes.getOrNull(AiTraceStoreKey)
        return withContext(Dispatchers.IO) {
            probeAiProvider(stores.serverSettings, aiClient, traceStore, identity.user.id)
        }
    }

    private class Checked(val result: CheckResult, val canonical: String?)

    /** The panel's checks for [json] as screen [id], with the stored data sources put back. */
    private fun checked(id: String, json: String): Checked {
        val stored = screens.get(id)
        if (stored == null && !SCREEN_ID.matches(id)) {
            return Checked(CheckResult(listOf("id: '$id' is not a valid screen id ([a-z0-9][a-z0-9_-]{0,63})")), null)
        }
        val sent = try {
            Json.parseToJsonElement(json) as? JsonObject
        } catch (e: SerializationException) {
            return Checked(CheckResult(listOf("Not JSON: ${e.message}")), null)
        } ?: return Checked(CheckResult(listOf("The screen must be a JSON object.")), null)
        val data = stored?.let(::storedData)
        val notes = buildList {
            if ("data" in sent && sent["data"] != data) {
                add(
                    "`data` (data sources) is server-owned: the stored data sources were kept. " +
                        "Change them in the admin panel.",
                )
            }
        }
        val merged = JsonObject(sent - "data" + (data?.let { mapOf("data" to it) } ?: emptyMap()))
        val result = ScreenJson.check(merged.toString())
        val screen = result.screen
        val problems = buildList {
            addAll(result.problems)
            if (screen != null && screen.id != id) add("id: must be '$id' (the id given to the tool)")
            if (screen != null) addAll(customUseProblems(screen, appCustomComponents(stores, resolvedSlug)))
        }
        val canonical = screen?.takeIf { problems.isEmpty() }?.let(ScreenJson::encode)
        return Checked(CheckResult(problems, screen?.warnings().orEmpty(), notes), canonical)
    }
}

private fun appCustomComponents(stores: AdminStores, slug: String): Map<String, ComponentDefinition> =
    stores.components?.forApp(slug)?.live().orEmpty().mapNotNull { (id, json) ->
        ComponentJson.check(json).definition?.let { id to it }
    }.toMap()

private fun storedData(stored: ScreenStore.StoredScreen): JsonObject? = (stored.draftJson ?: stored.liveJson)?.let {
    (Json.parseToJsonElement(it) as? JsonObject)?.get("data") as? JsonObject
}

private fun withoutData(json: String): String =
    (Json.parseToJsonElement(json) as? JsonObject)?.let { JsonObject(it - "data").toString() } ?: json
