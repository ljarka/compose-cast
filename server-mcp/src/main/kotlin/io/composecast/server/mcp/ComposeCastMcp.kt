package io.composecast.server.mcp

import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.ServerOptions
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequest
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.ImageContent
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.ServerCapabilities
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import io.modelcontextprotocol.kotlin.sdk.types.ToolAnnotations
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.util.Base64

/**
 * The compose-cast MCP server (T-084, ADR 0060): tools for an agent that writes screens. Built per
 * request (stateless HTTP); a viewer token gets the read tools only.
 */
object ComposeCastMcp {
    const val NAME = "compose-cast"

    /** The screen format reference bundled from `docs/screen-json-format.md`. */
    val formatReference: String by lazy {
        ComposeCastMcp::class.java.getResource("/composecast/screen-json-format.md")?.readText()
            ?: "(the screen format reference is missing from this build)"
    }

    internal val INSTRUCTIONS = """
        compose-cast serves server-driven screens to Android apps. One server can host several apps
        (call list_apps to see their slugs and your role on each; pass `app` to any tool, or omit it
        for the default app). Each screen is one JSON document.
        Workflow: get_format once (the JSON reference), list_apps, list_screens / get_screen, write
        the JSON, validate_screen and render_preview until it is right, save_draft (nothing changes
        in the app yet; phone_preview_link shows the draft on a phone), then publish when the user
        asks. Data sources (`data`) are configured in the admin panel: you see their names only, and
        the server keeps them unchanged on save.
        A whole app: create_app (server admin tokens), set_brand, save_component + publish_component
        for custom components, add_media / copy_media for images and 3D models (use the returned
        `/media/<id>`), screens as above, set_home_screen and set_navigation once the screens are
        published.
    """.trimIndent()

    fun server(authoring: ScreenAuthoring, caller: AgentCaller, version: String = "dev"): Server = Server(
        Implementation(name = NAME, version = version, title = "compose-cast screens"),
        ServerOptions(capabilities = ServerCapabilities(tools = ServerCapabilities.Tools(listChanged = false))),
        INSTRUCTIONS,
    ) {
        readTools(authoring)
        appReadTools(authoring)
        inspectTools(authoring)
        if (caller.canEdit) writeTools(authoring)
        if (caller.canEdit) appWriteTools(authoring)
        if (caller.isServerAdmin) serverAdminTools(authoring)
    }

    private fun Server.readTools(authoring: ScreenAuthoring) {
        tool("get_format", "The screen JSON reference: every component, modifier and binding. Read it first.") {
            text(formatReference + authoring.formatNotes().let { if (it.isBlank()) "" else "\n\n$it" })
        }
        tool("list_apps", "All apps on this server: slug, name, default, and your effective role on each.") {
            json(
                buildJsonArray {
                    authoring.apps().forEach { a ->
                        add(
                            buildJsonObject {
                                put("slug", a.slug)
                                put("name", a.name)
                                put("default", a.isDefault)
                                put("role", a.role)
                            },
                        )
                    }
                },
            )
        }
        tool(
            "list_screens",
            "All screens of an app: id, title, status (published | draft | unpublished), home.",
            schema(required = emptyList()) { app() },
        ) { args ->
            json(
                buildJsonArray {
                    authoring.forApp(args.stringOrNull("app")).screens().forEach { s ->
                        add(
                            buildJsonObject {
                                put("id", s.id)
                                put("title", s.title)
                                put("status", s.status)
                                put("home", s.home)
                            },
                        )
                    }
                },
            )
        }
        tool(
            "get_screen",
            "Draft and live JSON of one screen (data sources by name only).",
            schema(required = listOf("id")) {
                id()
                app()
            },
        ) { args ->
            val id = args.string("id")
            val s = authoring.forApp(args.stringOrNull("app")).screen(id)
                ?: return@tool error("No screen '$id'. list_screens shows the ids.")
            json(
                buildJsonObject {
                    put("id", s.id)
                    put("status", s.status)
                    put("draft", s.draftJson?.let(Json::parseToJsonElement) ?: JsonPrimitive(null as String?))
                    put("live", s.liveJson?.let(Json::parseToJsonElement) ?: JsonPrimitive(null as String?))
                    putJsonArray("dataSources") { s.dataSources.forEach { add(JsonPrimitive(it)) } }
                },
            )
        }
        tool(
            "list_components",
            "Custom components (`custom` type) of an app: id, description, params.",
            schema(required = emptyList()) { app() },
        ) { args ->
            json(
                buildJsonArray {
                    authoring.forApp(args.stringOrNull("app")).components().forEach { c ->
                        add(
                            buildJsonObject {
                                put("id", c.id)
                                put("title", c.title)
                                put("description", c.description)
                                putJsonObject("params") { c.params.forEach { (k, v) -> put(k, v) } }
                            },
                        )
                    }
                },
            )
        }
        tool(
            "get_navigation",
            "The app's bottom navigation bar (NavigationConfig JSON: items with id, label, icon, screen, " +
                "params; none = no bar). Apps draw it natively; a screen hides it with \"bottomBar\": false " +
                "and sets its native top app bar with \"toolbar\" (see get_format).",
            schema(required = emptyList()) { app() },
        ) { args -> text(authoring.forApp(args.stringOrNull("app")).navigation()) }
    }

    private fun Server.inspectTools(authoring: ScreenAuthoring) {
        tool(
            "validate_screen",
            "Checks a screen JSON as save_draft would; nothing is saved. Lists every problem with its JSON path.",
            schema(required = listOf("id", "json")) {
                id()
                screenJson()
                app()
            },
        ) { args ->
            checkResult(
                authoring.forApp(args.stringOrNull("app")).check(args.string("id"), args.screenJson()),
                "Valid.",
            )
        }
        tool(
            "render_preview",
            "Renders a screen as the app shows it: a phone PNG when the server has a renderer, else the " +
                "Remote Compose tree. Pass `json`, or only `id` for its current draft (else live).",
            schema(required = listOf("id")) {
                id()
                put(
                    "json",
                    prop("string", "Screen JSON to render (optional: default = the stored draft, else live)"),
                )
                put("dark", prop("boolean", "Dark theme (default false)"))
                app()
            },
        ) { args ->
            val target = authoring.forApp(args.stringOrNull("app"))
            val id = args.string("id")
            val json = args.screenJsonOrNull()
                ?: target.screen(id)?.let { it.draftJson ?: it.liveJson }
                ?: return@tool error("No screen '$id' and no json given.")
            val rendered = target.render(id, json, args.bool("dark"))
            if (rendered.problems.isNotEmpty()) return@tool error(rendered.problems.joinToString("\n"))
            val content = buildList {
                rendered.png?.let { add(ImageContent(Base64.getEncoder().encodeToString(it), "image/png")) }
                if (rendered.text.isNotBlank()) add(TextContent(rendered.text))
            }
            CallToolResult(content.ifEmpty { listOf(TextContent("(nothing rendered)")) })
        }
        tool(
            "get_ai_traces",
            "Recent AI chat and provider probe traces (newest first): metadata only (provider, model, " +
                "requestBytes, messagesCount, status, latencyMs, detail — never message bodies).",
            schema(required = emptyList()) {
                app()
                put("limit", prop("integer", "Maximum number of traces to return (1–200, default 50)"))
            },
        ) { args ->
            val limit = (args["limit"] as? JsonPrimitive)?.intOrNull ?: DEFAULT_TRACE_LIMIT
            json(
                buildJsonArray {
                    authoring.aiTraces(args.stringOrNull("app"), limit).forEach { t ->
                        add(
                            buildJsonObject {
                                put("id", t.id)
                                put("appId", t.appId)
                                put("screenId", t.screenId)
                                put("userId", t.userId)
                                put("turnId", t.turnId)
                                put("provider", t.provider)
                                put("model", t.model)
                                put("requestBytes", t.requestBytes)
                                put("messagesCount", t.messagesCount)
                                put("status", t.status)
                                put("latencyMs", t.latencyMs)
                                put("detail", t.detail)
                                put("createdAt", t.createdAt)
                            },
                        )
                    }
                },
            )
        }
    }

    private fun Server.writeTools(authoring: ScreenAuthoring) {
        fun ScreenAuthoring.writable(args: JsonObject): ScreenAuthoring {
            val target = forApp(args.stringOrNull("app"))
            require(target.canEdit()) { "Read-only access to this app." }
            return target
        }
        tool(
            "save_draft",
            "Validates and saves a screen JSON as the draft (a new id creates the screen). Apps keep " +
                "the published version until publish; open phone previews update at once.",
            schema(required = listOf("id", "json")) {
                id()
                screenJson()
                app()
            },
            ToolAnnotations(readOnlyHint = false, destructiveHint = false, idempotentHint = true),
        ) { args ->
            checkResult(authoring.writable(args).saveDraft(args.string("id"), args.screenJson()), "Draft saved.")
        }
        tool(
            "phone_preview_link",
            "A link that opens the screen's current draft in the compose-cast Preview app on a phone; " +
                "the phone follows every later save_draft.",
            schema(required = listOf("id")) {
                id()
                app()
            },
            ToolAnnotations(readOnlyHint = false, destructiveHint = false, idempotentHint = true),
        ) { args ->
            val link = authoring.writable(args).previewLink(args.string("id"))
            link.url?.let { text("Open on the phone (or show it as a QR code): $it") }
                ?: error(link.problems.joinToString("\n").ifBlank { "No preview." })
        }
        tool(
            "set_navigation",
            "Replaces the app's bottom navigation bar and makes it live at once (no draft). `json`: " +
                "{\"items\": [{\"id\", \"label\", \"icon\", \"screen\", \"params\"?}]}, 2 to 5 items or none; " +
                "icons from the catalog in get_format; every screen must be published. Only when the user asks.",
            schema(required = listOf("json")) {
                put("json", prop("string", "NavigationConfig JSON (an object, or that object as a string)"))
                app()
            },
            ToolAnnotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true),
        ) { args -> checkResult(authoring.writable(args).setNavigation(args.screenJson()), "Navigation published.") }
        tool(
            "publish",
            "Publishes the saved draft: every app gets it on its next load. Do it only when the user asks.",
            schema(required = listOf("id")) {
                id()
                app()
            },
            ToolAnnotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true),
        ) { args -> checkResult(authoring.writable(args).publish(args.string("id")), "Published.") }
        tool(
            "ai_probe",
            "Sends a diagnostic canary (a Polish phrase plus synthetic name/email/phone) through the " +
                "configured AI provider and reports whether the provider echoed it, altered/redacted it, " +
                "or failed, with latency. Records a `__probe__` trace row.",
            schema(required = emptyList()) {},
            ToolAnnotations(readOnlyHint = false, destructiveHint = false, idempotentHint = false),
        ) { _ ->
            val result = authoring.probeAi()
            json(
                buildJsonObject {
                    put("status", result.status)
                    put("provider", result.provider)
                    put("model", result.model)
                    put("latencyMs", result.latencyMs)
                    put("altered", result.altered)
                    put("detail", result.detail)
                    put("summary", result.summary)
                },
            )
        }
    }

    /** T-094: read custom component definitions and the app's media. */
    private fun Server.appReadTools(authoring: ScreenAuthoring) {
        tool(
            "get_brand",
            "The app's brand colors, light and dark; use {{brand.<field>}} in screens. `full`: the stored " +
                "BrandConfig instead (name + colors as set_brand takes them).",
            schema(required = emptyList()) {
                app()
                put("full", prop("boolean", "Return the stored BrandConfig (default false)"))
            },
        ) { args ->
            val target = authoring.forApp(args.stringOrNull("app"))
            text(if (args.bool("full")) target.building().brandConfig() else target.brand())
        }
        tool(
            "get_component",
            "Draft and live JSON of one custom component (the definition save_component takes).",
            schema(required = listOf("id")) {
                put("id", prop("string", "Component id, e.g. `status-tag`"))
                app()
            },
        ) { args ->
            val id = args.string("id")
            val c = authoring.forApp(args.stringOrNull("app")).building().component(id)
                ?: return@tool error("No component '$id'. list_components shows the ids.")
            json(
                buildJsonObject {
                    put("id", c.id)
                    put("status", c.status)
                    put("draft", c.draftJson?.let(Json::parseToJsonElement) ?: JsonPrimitive(null as String?))
                    put("live", c.liveJson?.let(Json::parseToJsonElement) ?: JsonPrimitive(null as String?))
                },
            )
        }
        tool(
            "list_media",
            "The app's images and 3D models: id, url to use in screens (`/media/<id>`), type, size, description.",
            schema(required = emptyList()) { app() },
        ) { args ->
            json(
                buildJsonArray {
                    authoring.forApp(args.stringOrNull("app")).building().media().forEach { m ->
                        add(
                            buildJsonObject {
                                put("id", m.id)
                                put("url", m.url)
                                put("contentType", m.contentType)
                                put("bytes", m.bytes)
                                put("description", m.description)
                            },
                        )
                    }
                },
            )
        }
    }

    /** T-094: the rest of an app besides screens: brand, home screen, custom components, media. */
    private fun Server.appWriteTools(authoring: ScreenAuthoring) {
        fun ScreenAuthoring.writable(args: JsonObject): ScreenAuthoring {
            val target = forApp(args.stringOrNull("app"))
            require(target.canEdit()) { "Read-only access to this app." }
            return target
        }
        val changes = ToolAnnotations(readOnlyHint = false, destructiveHint = false, idempotentHint = true)
        val live = ToolAnnotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true)
        tool(
            "set_brand",
            "Replaces the app's brand and makes it live at once: a BrandConfig JSON (get_brand with full=true " +
                "shows the current one) with name, primaryColor, secondaryColor, backgroundColor and optional " +
                "surface/text/outline and dark* colors (#RRGGBB). The name renames the app. App admins only.",
            schema(required = listOf("json")) {
                put("json", prop("string", "BrandConfig JSON (an object, or that object as a string)"))
                app()
            },
            live,
        ) { args ->
            val target = authoring.forApp(args.stringOrNull("app")).building()
            require(target.canAdmin()) { "Only admins of this app can change its brand." }
            checkResult(target.setBrand(args.screenJson()), "Brand published.")
        }
        tool(
            "set_home_screen",
            "Makes a published screen the app's home screen (what the app opens first).",
            schema(required = listOf("id")) {
                id()
                app()
            },
            live,
        ) { args -> checkResult(authoring.writable(args).building().setHome(args.string("id")), "Home screen set.") }
        tool(
            "delete_screen",
            "Deletes a screen of the app with its draft and history; apps stop getting it at once. Not the " +
                "home screen nor one a navigation item opens. Only when the user asks.",
            schema(required = listOf("id")) {
                id()
                app()
            },
            ToolAnnotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true),
        ) { args -> checkResult(authoring.writable(args).building().deleteScreen(args.string("id")), "Deleted.") }
        tool(
            "save_component",
            "Validates and saves a custom component definition as a draft (a new id creates it). Screens " +
                "use the published version: publish_component when it is right.",
            schema(required = listOf("id", "json")) {
                put("id", prop("string", "Component id: a–z, 0–9, '-', '_'"))
                put("json", prop("string", "The component definition (get_component shows the format)"))
                app()
            },
            changes,
        ) { args ->
            checkResult(
                authoring.writable(args).building().saveComponent(args.string("id"), args.screenJson()),
                "Draft saved.",
            )
        }
        tool(
            "publish_component",
            "Publishes a custom component's draft; screens of the app can use it at once.",
            schema(required = listOf("id")) {
                put("id", prop("string", "Component id"))
                app()
            },
            live,
        ) { args -> checkResult(authoring.writable(args).building().publishComponent(args.string("id")), "Published.") }
        tool(
            "add_media",
            "Stores an image (PNG, JPEG or WebP) or a 3D model (.glb), at most 5 MB, in the app's media; " +
                "returns the url to use in screens (`/media/<id>`).",
            schema(required = listOf("base64")) {
                put("base64", prop("string", "The file, base64-encoded"))
                put("description", prop("string", "What it shows (optional)"))
                app()
            },
            changes,
        ) { args ->
            val bytes = try {
                Base64.getMimeDecoder().decode(args.string("base64"))
            } catch (e: IllegalArgumentException) {
                return@tool error("Not base64: ${e.message}")
            }
            mediaResult(authoring.writable(args).building().addMedia(bytes, args.stringOrNull("description").orEmpty()))
        }
        tool(
            "copy_media",
            "Copies an image or 3D model from another app on this server into this app's media (same id and url).",
            schema(required = listOf("from_app", "id")) {
                put("from_app", prop("string", "Slug of the app that has it"))
                put("id", prop("string", "Media id, e.g. `img-1a2b3c.jpg` (list_media)"))
                app()
            },
            changes,
        ) { args ->
            mediaResult(authoring.writable(args).building().copyMedia(args.string("from_app"), args.string("id")))
        }
    }

    /** T-094: server-wide changes, offered only to an admin token of a server admin. */
    private fun Server.serverAdminTools(authoring: ScreenAuthoring) {
        val templates = authoring.building().templates()
        tool(
            "create_app",
            "Creates a new app on this server (its own screens, brand, components, media; served at " +
                "/<slug>). Empty, or from a bundled template" +
                (if (templates.isEmpty()) "" else " (${templates.joinToString()})") + ". The slug cannot change later.",
            schema(required = listOf("slug", "name")) {
                put("slug", prop("string", "URL path: 2–32 chars, a–z, 0–9, '-', starting with a letter"))
                put("name", prop("string", "Display name"))
                put("template", prop("string", "Bundled template id (optional)"))
            },
            ToolAnnotations(readOnlyHint = false, destructiveHint = false, idempotentHint = false),
        ) { args ->
            checkResult(
                authoring.building().createApp(args.string("slug"), args.string("name"), args.stringOrNull("template")),
                "App created: pass app=\"${args.string("slug")}\" to the other tools.",
            )
        }
        tool(
            "set_app_alias",
            "Points a live link (/<alias>) at an app, creating the link when it does not exist. Every phone " +
                "and browser connected to the link switches to that app at once.",
            schema(required = listOf("alias", "app")) {
                put("alias", prop("string", "Link name: 2–32 chars, a–z, 0–9, '-'; not an app's slug"))
                put("app", prop("string", "Slug of the app to show"))
                put("screen", prop("string", "Published screen to open first (optional: the app's home screen)"))
            },
            ToolAnnotations(readOnlyHint = false, destructiveHint = false, idempotentHint = true),
        ) { args ->
            checkResult(
                authoring.building().setAlias(args.string("alias"), args.string("app"), args.stringOrNull("screen")),
                "Live link set: connected apps switch now.",
            )
        }
    }

    private fun mediaResult(result: MediaResult): CallToolResult =
        result.url?.let { text("Stored. Use \"$it\" as the url in screens.") }
            ?: error(result.problems.joinToString("\n").ifBlank { "Not stored." })

    private fun Server.tool(
        name: String,
        description: String,
        schema: ToolSchema = ToolSchema(properties = JsonObject(emptyMap())),
        annotations: ToolAnnotations = ToolAnnotations(readOnlyHint = true),
        handler: suspend (JsonObject) -> CallToolResult,
    ) = addTool(name = name, description = description, inputSchema = schema, toolAnnotations = annotations) {
        call(it, handler)
    }

    private suspend fun call(
        request: CallToolRequest,
        handler: suspend (JsonObject) -> CallToolResult,
    ): CallToolResult = try {
        handler(request.params.arguments ?: JsonObject(emptyMap()))
    } catch (e: IllegalArgumentException) {
        error(e.message ?: "Invalid arguments")
    }

    private fun checkResult(result: CheckResult, success: String): CallToolResult {
        val lines = buildList {
            if (result.ok) add(success) else add("Not saved. Problems:")
            result.problems.forEach { add("- $it") }
            if (result.warnings.isNotEmpty()) add("Warnings:")
            result.warnings.forEach { add("- $it") }
            result.notes.forEach { add("Note: $it") }
        }
        return CallToolResult(listOf(TextContent(lines.joinToString("\n"))), isError = !result.ok)
    }

    private fun text(text: String) = CallToolResult(listOf(TextContent(text)))

    private fun json(element: JsonElement) = text(PrettyJson.encodeToString(JsonElement.serializer(), element))

    private fun error(message: String) = CallToolResult(listOf(TextContent(message)), isError = true)

    private val PrettyJson = Json { prettyPrint = true }

    private fun schema(required: List<String>, props: MutableMap<String, JsonElement>.() -> Unit) =
        ToolSchema(properties = JsonObject(buildMap(props)), required = required)

    private fun MutableMap<String, JsonElement>.id() = put("id", prop("string", "Screen id, e.g. `contacts`"))

    private fun MutableMap<String, JsonElement>.app() =
        put("app", prop("string", "App slug (optional: default = the server's default app; see list_apps)"))

    private fun MutableMap<String, JsonElement>.screenJson() = put(
        "json",
        prop("string", "The whole screen JSON (an object, or that object as a string); its id must equal `id`"),
    )

    private fun prop(type: String, description: String) = buildJsonObject {
        put("type", type)
        put("description", description)
    }

    private fun JsonObject.stringOrNull(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonObject.string(key: String): String =
        stringOrNull(key) ?: throw IllegalArgumentException("Missing argument '$key'")

    private fun JsonObject.bool(key: String): Boolean = (this[key] as? JsonPrimitive)?.booleanOrNull ?: false

    private const val DEFAULT_TRACE_LIMIT = 50

    /** Agents send the screen as a JSON string or, often, as the object itself: accept both. */
    private fun JsonObject.screenJsonOrNull(): String? = when (val value = this["json"]) {
        null -> null
        is JsonPrimitive -> value.contentOrNull?.takeIf { it.isNotBlank() }
        else -> value.toString()
    }

    private fun JsonObject.screenJson(): String =
        screenJsonOrNull() ?: throw IllegalArgumentException("Missing argument 'json'")
}
