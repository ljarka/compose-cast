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
}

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

/** The caller, resolved from its agent token by the host. */
data class AgentCaller(
    /** Shown in history, e.g. `agent:claude (dev@example.com)`. */
    val label: String,
    /** May save drafts and publish (an `editor` or `admin` token). */
    val canEdit: Boolean,
)

/** One authenticated MCP request: the tools' backend and who calls. */
class McpSession(val authoring: ScreenAuthoring, val caller: AgentCaller)
