package io.composecast.server.admin

import io.composecast.protocol.ChromeIcons
import io.composecast.protocol.ChromeJson
import io.composecast.protocol.ScreenJson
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
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * The MCP tools' backend (T-084): the same stores, checks and publishing as the panel's editor, for
 * one agent request. Data sources are server-owned for agents (ADR 0036, ADR 0060): screens are
 * shown without `data`, and a saved screen always keeps the stored `data`.
 */
internal class AgentAuthoring(
    private val call: ApplicationCall,
    private val identity: AgentTokens.Identity,
    private val screens: ScreenStore,
    private val settings: SettingsStore,
    private val publishing: ScreenPublishing,
) : ScreenAuthoring {
    private val previewOwner = "agent:${identity.user.id}:${identity.name}"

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

    override fun components(): List<ComponentSummary> = call.customComponents().values.map { c ->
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
        call.draftUndoHistory.record(id, DraftUndoHistory.Snapshot(before, ""), canonical)
        screens.saveDraft(id, canonical)
        publishing.updatePreview(canonical, previewOwner) // the agent's phone preview follows
        return checked.result
    }

    override fun previewLink(id: String): PreviewLink {
        val stored = screens.get(id) ?: return PreviewLink(null, listOf("No screen '$id'."))
        val json = stored.draftJson ?: stored.liveJson ?: return PreviewLink(null, listOf("Screen '$id' is empty."))
        val serverUrl = call.publicServerUrl() ?: return PreviewLink(null, listOf("Unknown server address."))
        return try {
            PreviewLink("$serverUrl/connect?screen=${publishing.preview(json, previewOwner)}")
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
        call.draftUndoHistory.clear(id)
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
            if (screen != null) addAll(customUseProblems(screen, call.customComponents()))
        }
        val canonical = screen?.takeIf { problems.isEmpty() }?.let(ScreenJson::encode)
        return Checked(CheckResult(problems, screen?.warnings().orEmpty(), notes), canonical)
    }

    private fun storedData(stored: ScreenStore.StoredScreen): JsonObject? = (stored.draftJson ?: stored.liveJson)?.let {
        (Json.parseToJsonElement(it) as? JsonObject)?.get("data") as? JsonObject
    }

    private fun withoutData(json: String): String =
        (Json.parseToJsonElement(json) as? JsonObject)?.let { JsonObject(it - "data").toString() } ?: json
}
