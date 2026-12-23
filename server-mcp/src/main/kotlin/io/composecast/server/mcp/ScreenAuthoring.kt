package io.composecast.server.mcp

/**
 * What the MCP tools need from the server (T-084). Implemented by `server-admin`, which owns the
 * stores, the checks and publishing; this module only speaks MCP. One instance serves one request.
 *
 * Every screen JSON the agent sees has its data sources reduced to names (ADR 0036: URLs, headers
 * and credentials never leave the server); every JSON it sends keeps the stored data sources.
 */
interface ScreenAuthoring {
    /** Server-specific notes appended to the format reference: approved AI lessons and the like. */
    fun formatNotes(): String

    /** All apps on the server and this token's effective role on each (T-092). */
    fun apps(): List<AppSummary> = emptyList()

    /**
     * Returns an authoring view scoped to app [slug] (null = the server's default app).
     * Throws [IllegalArgumentException] when [slug] does not exist or the server has no apps.
     */
    fun forApp(slug: String?): ScreenAuthoring = this

    /** Whether the caller may edit this app (checked before every write tool). */
    fun canEdit(): Boolean = true

    fun screens(): List<ScreenSummary>

    /** Draft and live JSON of [id] (data sources as names only); null = no such screen. */
    fun screen(id: String): ScreenSource?

    fun components(): List<ComponentSummary>

    /** The brand colors as JSON (light and dark). */
    fun brand(): String

    /** Checks [json] as screen [id] would be saved: every problem (with its JSON path) and warning. */
    fun check(id: String, json: String): CheckResult

    /** Renders [json] as an app would get it; nothing is saved. */
    fun render(id: String, json: String, dark: Boolean): RenderResult

    /** Validates and saves [json] as the draft of [id] (a new id creates the screen). */
    fun saveDraft(id: String, json: String): CheckResult

    /** A link that opens the current draft of [id] in the Preview app; it follows every saved draft. */
    fun previewLink(id: String): PreviewLink

    /** Publishes the draft of [id] exactly like the panel (the app's screens are built first). */
    fun publish(id: String): CheckResult

    /** The app's bottom navigation bar as `NavigationConfig` JSON (T-086); no items = no bar. */
    fun navigation(): String

    /** Validates [json] (`NavigationConfig`) and makes it the live bottom navigation bar at once (T-086). */
    fun setNavigation(json: String): CheckResult

    /** T-094: the rest of the app (brand, home, components, media) and creating apps; see [AppBuilding]. */
    fun building(): AppBuilding = AppBuilding.Unsupported

    /** T-095: recent AI chat and probe traces (newest first, metadata only — never message bodies). */
    fun aiTraces(app: String? = null, limit: Int = 50): List<AiTraceSummary> = emptyList()

    /** T-095: sends a canary through the configured AI provider and reports redaction/failure/ok. */
    suspend fun probeAi(): AiProbeResult = AiProbeResult(
        status = "failure",
        provider = "",
        model = "",
        latencyMs = 0,
        altered = false,
        detail = "AI probe is not supported on this server.",
        summary = "AI probe is not supported on this server.",
    )
}

/**
 * T-094 (ADR 0063): everything of an app besides screens and navigation, plus creating apps, for the
 * same app as the [ScreenAuthoring] that returned it. Same checks and publishing as the panel.
 */
interface AppBuilding {
    /** Whether the caller administers this app (brand); server admins administer every app. */
    fun canAdmin(): Boolean = false

    /** The bundled app templates `createApp` accepts (ids). */
    fun templates(): List<String> = emptyList()

    /** Creates app [slug] named [name] (optionally from a bundled template); server admins only. */
    fun createApp(slug: String, name: String, template: String?): CheckResult = unsupported()

    /** Points live link [alias] at [app] (created when missing), opening [screen]; server admins only. */
    fun setAlias(alias: String, app: String, screen: String?): CheckResult = unsupported()

    /** The whole brand (`BrandConfig` JSON: name and colors) as stored. */
    fun brandConfig(): String

    /** Validates [json] (`BrandConfig`) and makes it the app's live brand; its `name` renames the app. */
    fun setBrand(json: String): CheckResult = unsupported()

    /** Makes the published screen [id] the app's home screen (served for `main`). */
    fun setHome(id: String): CheckResult = unsupported()

    /**
     * Removes screen [id] of this app with its history, like the panel (not the home screen, not one
     * a navigation item opens); the same id in other apps stays.
     */
    fun deleteScreen(id: String): CheckResult = unsupported()

    /** Draft and live JSON of custom component [id]; null = no such component. */
    fun component(id: String): ComponentSource? = null

    /** Validates and saves [json] as the draft of custom component [id] (a new id creates it). */
    fun saveComponent(id: String, json: String): CheckResult = unsupported()

    /** Publishes the draft of custom component [id]: screens can use it at once. */
    fun publishComponent(id: String): CheckResult = unsupported()

    /** The app's media (images and 3D models served at `/media/<id>`, relative to the app). */
    fun media(): List<MediaSummary> = emptyList()

    /** Stores an image (PNG, JPEG or WebP bytes) or a 3D model (`.glb`) in the app's media. */
    fun addMedia(bytes: ByteArray, description: String): MediaResult = MediaResult(null, listOf("No media here."))

    /** Copies media [id] from app [fromApp] into this app's media under the same id. */
    fun copyMedia(fromApp: String, id: String): MediaResult = MediaResult(null, listOf("No media here."))

    /** A server without these features: every write is refused. */
    object Unsupported : AppBuilding {
        override fun brandConfig(): String = "{}"
    }
}

private fun unsupported() = CheckResult(listOf("This server does not support this tool."))

data class ComponentSource(val id: String, val status: String, val draftJson: String?, val liveJson: String?)

data class MediaSummary(
    val id: String,
    val url: String,
    val contentType: String,
    val bytes: Int,
    val description: String,
)

/** A stored image or 3D model: [url] to use in screens (`/media/<id>`), or [problems]. */
data class MediaResult(val url: String?, val problems: List<String> = emptyList())

data class AppSummary(val slug: String, val name: String, val isDefault: Boolean, val role: String)

data class ScreenSummary(val id: String, val title: String, val status: String, val home: Boolean)

data class ScreenSource(
    val id: String,
    val status: String,
    val draftJson: String?,
    val liveJson: String?,
    /** Names of the screen's data sources; their URLs and headers stay on the server. */
    val dataSources: List<String>,
)

data class ComponentSummary(
    val id: String,
    val title: String,
    val description: String,
    /** Param name → "type, default …, description". */
    val params: Map<String, String>,
)

data class CheckResult(
    val problems: List<String>,
    val warnings: List<String> = emptyList(),
    /** Extra facts for the agent, e.g. "data sources are kept from the stored screen". */
    val notes: List<String> = emptyList(),
) {
    val ok: Boolean get() = problems.isEmpty()
}

/** A PNG of the phone screen when a renderer is configured, else [text] (the decoded RC tree). */
data class RenderResult(val png: ByteArray?, val text: String, val problems: List<String> = emptyList())

data class PreviewLink(val url: String?, val problems: List<String> = emptyList())

/** T-095: one AI turn or provider probe diagnostic trace (metadata only — never user message bodies). */
data class AiTraceSummary(
    val id: Int,
    val appId: String?,
    val screenId: String,
    val userId: Int,
    val turnId: Int?,
    val provider: String,
    val model: String,
    val requestBytes: Int,
    val messagesCount: Int,
    val status: String,
    val latencyMs: Long,
    val detail: String?,
    val createdAt: String,
)

/** T-095: result of probing the configured AI provider with a synthetic canary. */
data class AiProbeResult(
    val status: String,
    val provider: String,
    val model: String,
    val latencyMs: Long,
    val altered: Boolean,
    val detail: String?,
    val summary: String,
)

/** The caller, resolved from its agent token by the host. */
data class AgentCaller(
    /** Shown in history, e.g. `agent:claude (dev@example.com)`. */
    val label: String,
    /** May save drafts and publish (an `editor` or `admin` token). */
    val canEdit: Boolean,
    /** May create apps (an `admin` token of a server admin, T-094). */
    val isServerAdmin: Boolean = false,
)

/** One authenticated MCP request: the tools' backend and who calls. */
class McpSession(val authoring: ScreenAuthoring, val caller: AgentCaller)
