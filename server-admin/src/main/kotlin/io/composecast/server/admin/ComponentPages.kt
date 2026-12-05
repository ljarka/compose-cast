package io.composecast.server.admin

import io.composecast.protocol.BrandConfig
import io.composecast.protocol.ComponentDefinition
import io.composecast.protocol.ComponentDesign
import io.composecast.protocol.ComponentJson
import io.composecast.protocol.ComponentParam
import io.composecast.server.sdk.CustomComponents
import io.composecast.server.store.ComponentStore
import io.composecast.server.store.SettingsStore
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.server.application.ApplicationCall
import io.ktor.server.freemarker.respondTemplate
import io.ktor.server.request.receiveParameters
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.util.AttributeKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.net.URLEncoder

/**
 * Custom components in the admin panel (T-049, ADR 0033): list, JSON editor with the full check
 * (definition, whitelist, trial parse with the live brand) while typing, drafts, publish, history,
 * rollback, remove, and a phone image of the component alone with its sample arguments.
 */
internal fun Route.componentPages(
    components: ComponentStore,
    settings: SettingsStore,
    publishing: ScreenPublishing,
    phoneRenderer: PhoneRenderer?,
    aiClient: ComponentAiClient = ComponentAiClient(),
) {
    route("/components") {
        get { call.list(components) }
        post {
            val form = call.receiveParameters()
            val id = form["id"].orEmpty().trim()
            val size = canvasSize(form)
            val error = when {
                !COMPONENT_ID.matches(
                    id,
                ) -> "The id may use a–z, 0–9, '-' and '_' (at most 64, starting with a letter or digit)."
                components.get(id) != null -> "A component '$id' already exists."
                size == null ->
                    "Pick a size: canvas width 40–2000 dp, height 8–2000 dp, " +
                        "width on screen 10–100%."
                else -> null
            }
            if (error != null) {
                call.response.status(HttpStatusCode.UnprocessableEntity)
                return@post call.list(components, error, id, form)
            }
            // New components start as a drawing (T-057; the designer shows the JSON too) on the
            // canvas picked in the form (owner 2026-12-05: space first, then draw). Only
            // `start=json` (API, tests) creates a hand-written RC JSON starter.
            if (form["start"] != "json") {
                components.saveDraft(id, ComponentJson.encode(starterDesign(id, size!!)))
                return@post call.seeOther("/admin/components/${id.urlEncoded()}/design")
            }
            components.saveDraft(id, ComponentJson.encode(starter(id)))
            call.seeOther("/admin/components/${id.urlEncoded()}")
        }
        // T-057: the designer's script (a vanilla JS island, ADR 0034); ids cannot contain '.'.
        get("/designer.js") {
            val js = checkNotNull(ComponentStore::class.java.getResource("/admin-assets/designer.js")) {
                "missing resource admin-assets/designer.js"
            }.readBytes()
            call.respondBytes(js, ContentType.Application.JavaScript)
        }
        get("/component-ai.js") {
            val js = checkNotNull(ComponentStore::class.java.getResource("/admin-assets/component-ai.js")) {
                "missing resource admin-assets/component-ai.js"
            }.readBytes()
            call.respondBytes(js, ContentType.Application.JavaScript)
        }
        route("/{id}") {
            get {
                val stored = components.get(call.screenId) ?: return@get call.notFound()
                val notice = NOTICES.entries.firstOrNull { it.key in call.request.queryParameters }?.value
                val json = stored.draftJson ?: stored.liveJson.orEmpty()
                call.editor(
                    components,
                    stored,
                    json,
                    check(stored.id, json, settings),
                    notice,
                    phoneRenderer != null,
                    hasAi = AiConfig.from(settings) != null,
                )
            }
            post {
                val stored = components.get(call.screenId) ?: return@post call.notFound()
                val json = call.receiveParameters()["json"].orEmpty()
                val checked = check(stored.id, json, settings)
                if (checked.problems.isNotEmpty()) {
                    call.response.status(HttpStatusCode.UnprocessableEntity)
                    return@post call.editor(components, stored, json, checked, null, phoneRenderer != null)
                }
                components.saveDraft(stored.id, ComponentJson.encode(checked.definition!!))
                call.seeOther("/admin/components/${stored.id.urlEncoded()}?saved")
            }
            get("/design") {
                val stored = components.get(call.screenId) ?: return@get call.notFound()
                val notice = NOTICES.entries.firstOrNull { it.key in call.request.queryParameters }?.value.orEmpty()
                val json = stored.draftJson ?: stored.liveJson.orEmpty()
                val brand = settings[SettingsStore.BRAND]?.let { Json.decodeFromString(BrandConfig.serializer(), it) }
                call.respondTemplate(
                    "admin/designer.ftl",
                    call.page(stored.id) + mapOf(
                        "id" to stored.id,
                        "json" to json.scriptSafe(),
                        "brand" to brandColors(brand).scriptSafe(),
                        "sizePresets" to SIZE_PRESETS.map { it.model },
                        "status" to screenStatus(stored),
                        "notice" to notice,
                        "hasDraft" to (stored.draftJson != null && stored.liveJson != null),
                        *timeFields("draftUpdatedAt", stored.updatedAt).toTypedArray(),
                        "history" to historyRows(components, stored.id),
                        "phoneImage" to (phoneRenderer != null),
                        "hasAi" to (AiConfig.from(settings) != null),
                    ),
                )
            }
            post("/ai/chat") {
                val stored = components.get(call.screenId) ?: return@post call.notFound()
                val config = AiConfig.from(settings)
                if (config == null) {
                    val err = buildJsonObject {
                        put(
                            "error",
                            "AI provider is not configured. Configure Ollama or OpenAI-compatible API in Settings.",
                        )
                    }
                    return@post call.respondText(
                        err.toString(),
                        ContentType.Application.Json,
                        HttpStatusCode.BadRequest,
                    )
                }
                val req = try {
                    Json { ignoreUnknownKeys = true }.decodeFromString(AiChatRequest.serializer(), call.receiveText())
                } catch (e: Exception) {
                    val err = buildJsonObject { put("error", "Invalid chat request: ${e.message}") }
                    return@post call.respondText(
                        err.toString(),
                        ContentType.Application.Json,
                        HttpStatusCode.BadRequest,
                    )
                }
                if (req.messages.isEmpty()) {
                    val err = buildJsonObject { put("error", "Message cannot be empty.") }
                    return@post call.respondText(
                        err.toString(),
                        ContentType.Application.Json,
                        HttpStatusCode.BadRequest,
                    )
                }
                val invalidImage = req.messages.firstOrNull { m ->
                    !m.imageBase64.isNullOrBlank() && (
                        m.imageBase64.length > ComponentAiClient.MAX_IMAGE_BASE64_CHARS ||
                            (m.imageMime != null && m.imageMime !in ComponentAiClient.ALLOWED_IMAGE_MIMES)
                        )
                }
                if (invalidImage != null) {
                    val err = buildJsonObject { put("error", "Image must be PNG, JPEG, or WebP and at most 5 MB.") }
                    return@post call.respondText(
                        err.toString(),
                        ContentType.Application.Json,
                        HttpStatusCode.BadRequest,
                    )
                }
                val currentJson = req.currentJson.ifBlank { stored.draftJson ?: stored.liveJson.orEmpty() }
                val brand = settings[SettingsStore.BRAND]?.let { Json.decodeFromString(BrandConfig.serializer(), it) }
                val reply = try {
                    withContext(Dispatchers.IO) {
                        aiClient.chat(config, stored.id, currentJson, brandColors(brand), req.messages)
                    }
                } catch (e: Exception) {
                    val err = buildJsonObject { put("error", e.message ?: "AI provider request failed.") }
                    return@post call.respondText(
                        err.toString(),
                        ContentType.Application.Json,
                        HttpStatusCode.BadGateway,
                    )
                }
                val extracted = ComponentAiClient.extractJsonObject(reply)
                val answer = if (extracted != null) {
                    val checked = check(stored.id, extracted, settings)
                    buildJsonObject {
                        put("reply", reply)
                        put(
                            "json",
                            checked.definition?.let(ComponentJson::encode) ?: extracted,
                        )
                        putJsonArray("problems") { checked.problems.forEach { add(JsonPrimitive(it)) } }
                    }
                } else {
                    buildJsonObject {
                        put("reply", reply)
                        putJsonArray("problems") {}
                    }
                }
                call.respondText(answer.toString(), ContentType.Application.Json, HttpStatusCode.OK)
            }
            // The designer saves the whole definition as JSON on every change (debounced) and gets
            // the problems back; a valid one becomes the draft.
            post("/design") {
                val stored = components.get(call.screenId) ?: return@post call.notFound()
                val checked = check(stored.id, call.receiveText(), settings)
                if (checked.problems.isEmpty()) {
                    components.saveDraft(stored.id, ComponentJson.encode(checked.definition!!))
                }
                val answer = buildJsonObject {
                    put("saved", checked.problems.isEmpty())
                    // The compiled RC JSON for the designer's "Remote Compose" tab.
                    checked.definition?.let { put("body", it.body) }
                    putJsonArray("problems") { checked.problems.forEach { add(JsonPrimitive(it)) } }
                }
                call.respondText(
                    answer.toString(),
                    ContentType.Application.Json,
                    if (checked.problems.isEmpty()) HttpStatusCode.OK else HttpStatusCode.UnprocessableEntity,
                )
            }
            post("/validate") {
                val json = call.receiveParameters()["json"].orEmpty()
                val checked = check(call.screenId, json, settings)
                call.respondTemplate(
                    "admin/_problems.ftl",
                    mapOf(
                        "problems" to checked.problems,
                        "warnings" to emptyList<String>(),
                    ),
                )
            }
            post("/publish") {
                val stored = components.get(call.screenId) ?: return@post call.notFound()
                val params = call.receiveParameters()
                val json = params["json"] ?: stored.draftJson ?: stored.liveJson.orEmpty()
                val checked = check(stored.id, json, settings)
                val failure = checked.definition?.let { definition ->
                    publishOrProblem {
                        publishing.publishComponent(stored.id, ComponentJson.encode(definition), call.adminUser.email)
                    }
                }
                val problems = failure?.let { listOf(it) } ?: checked.problems
                if (problems.isNotEmpty()) {
                    call.response.status(HttpStatusCode.UnprocessableEntity)
                    return@post call.editor(
                        components,
                        stored,
                        json,
                        ComponentJson.Checked(null, problems),
                        null,
                        phoneRenderer != null,
                    )
                }
                val target = if (params["from"] == "design") "/design" else ""
                call.seeOther("/admin/components/${stored.id.urlEncoded()}$target?published")
            }
            post("/rollback") {
                val stored = components.get(call.screenId) ?: return@post call.notFound()
                val params = call.receiveParameters()
                val revision = params["revision"]?.toIntOrNull()
                    ?.let { components.revision(stored.id, it) } ?: return@post call.notFound()
                val failure = publishOrProblem {
                    publishing.rollbackComponent(stored.id, revision.id, call.adminUser.email)
                }
                if (failure != null) {
                    call.response.status(HttpStatusCode.UnprocessableEntity)
                    val json = stored.draftJson ?: stored.liveJson.orEmpty()
                    return@post call.editor(
                        components,
                        stored,
                        json,
                        ComponentJson.Checked(null, listOf(failure)),
                        null,
                        phoneRenderer != null,
                    )
                }
                val target = if (params["from"] == "design") "/design" else ""
                call.seeOther("/admin/components/${stored.id.urlEncoded()}$target?rolledback")
            }
            post("/draft/revert") {
                val stored = components.get(call.screenId) ?: return@post call.notFound()
                val params = call.receiveParameters()
                if (stored.liveJson == null || stored.draftJson == null) {
                    call.response.status(HttpStatusCode.UnprocessableEntity)
                    val json = stored.draftJson ?: stored.liveJson.orEmpty()
                    return@post call.editor(
                        components,
                        stored,
                        json,
                        ComponentJson.Checked(null, listOf("There is no pending draft to revert.")),
                        null,
                        phoneRenderer != null,
                    )
                }
                components.discardDraft(stored.id)
                val target = if (params["from"] == "design") "/design" else ""
                call.seeOther("/admin/components/${stored.id.urlEncoded()}$target?draftReverted")
            }
            get("/revisions/{revision}") {
                val revision =
                    call.parameters["revision"]?.toIntOrNull()?.let { components.revision(call.screenId, it) }
                        ?: return@get call.notFound()
                call.respondTemplate(
                    "admin/revision.ftl",
                    call.page("${revision.screenId} #${revision.id}") + mapOf(
                        "id" to revision.screenId,
                        "revision" to revision.id,
                        "json" to revision.json,
                        "backUrl" to "/admin/components/${revision.screenId.urlEncoded()}",
                        *timeFields("publishedAt", revision.publishedAt).toTypedArray(),
                        "publishedBy" to revision.publishedBy,
                    ),
                )
            }
            post("/revisions/{revision}/delete") {
                val stored = components.get(call.screenId) ?: return@post call.notFound()
                val params = call.receiveParameters()
                val revId = call.parameters["revision"]?.toIntOrNull()
                    ?.takeIf { components.revision(stored.id, it) != null } ?: return@post call.notFound()
                if (components.history(stored.id).firstOrNull()?.id == revId) {
                    call.response.status(HttpStatusCode.UnprocessableEntity)
                    val json = stored.draftJson ?: stored.liveJson.orEmpty()
                    return@post call.editor(
                        components,
                        stored,
                        json,
                        ComponentJson.Checked(null, listOf("Cannot remove the currently live revision #$revId.")),
                        null,
                        phoneRenderer != null,
                    )
                }
                components.deleteRevision(stored.id, revId)
                val target = if (params["from"] == "design") "/design" else ""
                call.seeOther("/admin/components/${stored.id.urlEncoded()}$target?revisionRemoved")
            }
            post("/delete") {
                val stored = components.get(call.screenId) ?: return@post call.notFound()
                val failure = if (stored.liveJson == null) {
                    components.delete(stored.id)
                    null
                } else {
                    publishOrProblem { publishing.deleteComponent(stored.id) }
                        ?.replace("Not published", "Not removed")
                }
                if (failure != null) {
                    call.response.status(HttpStatusCode.UnprocessableEntity)
                    return@post call.list(components, error = failure)
                }
                call.seeOther("/admin/components")
            }
            if (phoneRenderer != null) {
                get("/phone.png") {
                    val stored = components.get(call.screenId)
                        ?: return@get call.respondBytes(ByteArray(0), ContentType.Text.Plain, HttpStatusCode.NotFound)
                    val json = stored.draftJson ?: stored.liveJson.orEmpty()
                    val dark = call.request.queryParameters["theme"] == "dark"
                    val png = try {
                        phoneRenderer.png(publishing.componentDocument(json), dark)
                    } catch (e: Exception) {
                        return@get call.respondBytes(
                            placeholderSvg("No preview of this component", e.message.orEmpty(), dark).toByteArray(),
                            ContentType.Image.SVG,
                        )
                    }
                    call.respondBytes(png, ContentType.Image.PNG)
                }
                // The Components list: the component alone, cut from the phone image and scaled down.
                get("/thumb.png") {
                    val stored = components.get(call.screenId)
                        ?: return@get call.respondBytes(ByteArray(0), ContentType.Text.Plain, HttpStatusCode.NotFound)
                    val json = stored.draftJson ?: stored.liveJson.orEmpty()
                    val dark = call.request.queryParameters["theme"] == "dark"
                    val png = try {
                        withContext(Dispatchers.IO) {
                            componentThumbnail(phoneRenderer.png(publishing.componentDocument(json), dark))
                        }
                    } catch (e: Exception) {
                        return@get call.respondBytes(
                            placeholderSvg("No preview of this component", e.message.orEmpty(), dark).toByteArray(),
                            ContentType.Image.SVG,
                        )
                    }
                    call.respondBytes(png, ContentType.Image.PNG)
                }
            }
        }
    }
}

/** The live custom components for the visual editor's palette (T-049); absent = feature off. */
internal val ComponentStoreKey = AttributeKey<ComponentStore>("composecast.components")

/** Live custom component definitions by id (empty when components are off). */
internal fun ApplicationCall.customComponents(): Map<String, ComponentDefinition> =
    application.attributes.getOrNull(ComponentStoreKey)?.live().orEmpty()
        .mapNotNull { (id, json) -> ComponentJson.check(json).definition?.let { id to it } }.toMap()

/** New component ids: safe in URLs and file names (`components/<id>.json`). */
internal val COMPONENT_ID = Regex("[a-z0-9][a-z0-9_-]{0,63}")

private val NOTICES = mapOf(
    "saved" to "Draft saved (as formatted JSON). Screens still use the published version.",
    "published" to "Published: screens use this version from their next render.",
    "rolledback" to "Rolled back: screens use the chosen version. A pending draft was kept.",
    "draftReverted" to "Draft reverted: showing the last published version.",
    "revisionRemoved" to "Removed the revision from history.",
)

/** A valid first draft: a rounded box with a text param, to be replaced (by hand or by an LLM). */
private fun starter(id: String) = ComponentDefinition(
    id = id,
    rcVersion = CustomComponents.RC_VERSION,
    params = mapOf("title" to ComponentParam(default = "Hello", description = "the text in the box")),
    body = Json.parseToJsonElement(
        """{ "type": "box", "horizontalAlignment": "center", "verticalAlignment": "center",
             "modifiers": [ { "fillMaxWidth": 1 }, { "height": 96 }, { "clip": 16 },
                            { "background": "{{brand.primaryColor}}" } ],
             "children": [ { "type": "text", "text": "{{params.title}}", "color": "#FFFFFF", "fontSize": 20 } ] }""",
    ).jsonObject,
)

/**
 * A canvas size for new components and the designer's Size buttons: the artboard ([width] ×
 * [height] dp, the height is also the height on the phone) and [fill], the share of the parent's
 * width the component takes on screen.
 */
internal data class SizePreset(
    val key: String,
    val label: String,
    val icon: String,
    val width: Int,
    val height: Int,
    val fill: Double,
) {
    val hint: String
        get() = "$width×$height dp · ${if (fill == 1.0) "full width" else "${(fill * 100).toInt()}% of the width"}"

    val model: Map<String, Any>
        get() = mapOf(
            "key" to key,
            "label" to label,
            "icon" to icon,
            "width" to width,
            "height" to height,
            "fill" to fill.toString().removeSuffix(".0"),
            "hint" to hint,
        )
}

/** Shared by the New component form and the designer's Size row, in this order; the first is the default. */
internal val SIZE_PRESETS = listOf(
    SizePreset("full", "Full", "▬", 360, 120, 1.0),
    SizePreset("tall", "Tall", "▭", 360, 220, 1.0),
    SizePreset("half", "Half", "◧", 172, 120, 0.5),
    SizePreset("square", "Square", "▢", 172, 172, 0.5),
    SizePreset("vertical", "Vertical", "▮", 172, 260, 0.5),
)

/**
 * The canvas from the New component form: a preset's `size` key, or `custom` with `width`, `height`
 * (dp) and `fill` (0.1..1); no `size` = the first preset. Null when the numbers are out of range.
 */
internal fun canvasSize(form: Parameters): ComponentDesign? {
    val key = form["size"]?.takeIf { it.isNotBlank() } ?: SIZE_PRESETS.first().key
    val design = if (key == "custom") {
        val width = form["width"]?.trim()?.toFloatOrNull() ?: return null
        val height = form["height"]?.trim()?.toFloatOrNull() ?: return null
        val fill = form["fill"]?.trim()?.toFloatOrNull() ?: return null
        ComponentDesign(width = width, height = height, fillWidth = fill)
    } else {
        val preset = SIZE_PRESETS.firstOrNull { it.key == key } ?: return null
        ComponentDesign(
            width = preset.width.toFloat(),
            height = preset.height.toFloat(),
            fillWidth = preset.fill.toFloat(),
        )
    }
    return design.takeIf { it.problems().isEmpty() }
}

/** A blank canvas of [size] ready to draw on or fill with AI (T-057). */
private fun starterDesign(id: String, size: ComponentDesign) = ComponentDefinition(
    id = id,
    rcVersion = CustomComponents.RC_VERSION,
    design = size.copy(elements = emptyList()),
)

/** `{{brand.<field>}}` values for the designer's preview (light + dark): the set brand, else the renderer's look. */
internal fun brandColors(brand: BrandConfig?): String = buildJsonObject {
    put("primaryColor", brand?.primaryColor ?: "#FF3B5BDB")
    put("secondaryColor", brand?.secondaryColor ?: brand?.primaryColor ?: "#FF3B5BDB")
    put("backgroundColor", brand?.backgroundColor ?: "#FFFFFFFF")
    put("surfaceColor", brand?.surfaceColor ?: "#FFF4F4F6")
    put("textColor", brand?.textColor ?: "#FF1D1D1F")
    put("outlineColor", brand?.outlineColor ?: "#FFDCDCE0")
    put(
        "dark",
        buildJsonObject {
            val darkPrimary = brand?.darkPrimaryColor ?: brand?.primaryColor ?: "#FFD0BCFF"
            put("primaryColor", darkPrimary)
            put("secondaryColor", brand?.darkSecondaryColor ?: brand?.secondaryColor ?: darkPrimary)
            put("backgroundColor", brand?.darkBackgroundColor ?: "#FF141218")
            put("surfaceColor", brand?.darkSurfaceColor ?: "#FF211F26")
            put("textColor", brand?.darkTextColor ?: "#FFE6E0E9")
            put("outlineColor", brand?.darkOutlineColor ?: "#FF49454F")
        },
    )
}.toString()

/** JSON for a `<script type="application/json">`: `</` cannot end the script element early. */
private fun String.scriptSafe() = replace("</", "<\\/")

/**
 * [ComponentJson.check] + the id rule + [CustomComponents.check] (whitelist, trial parse) with the
 * live brand: what publishing would find, while typing.
 */
internal fun checkComponent(id: String, json: String, settings: SettingsStore): ComponentJson.Checked =
    check(id, json, settings)

private fun check(id: String, json: String, settings: SettingsStore): ComponentJson.Checked {
    val checked = ComponentJson.check(json)
    val definition = checked.definition ?: return checked
    if (definition.id != id) {
        return ComponentJson.Checked(null, listOf("id: must be '$id' (to use another id, create a new component)"))
    }
    val brand = settings[SettingsStore.BRAND]?.let { Json.decodeFromString(BrandConfig.serializer(), it) }
    val problems = CustomComponents.check(definition, brand)
    return ComponentJson.Checked(definition.takeIf { problems.isEmpty() }, problems)
}

private suspend fun ApplicationCall.list(
    components: ComponentStore,
    error: String? = null,
    newId: String = "",
    form: Parameters? = null,
) {
    val rows = components.list().map { stored ->
        val definition = (stored.draftJson ?: stored.liveJson)?.let { ComponentJson.check(it).definition }
        mapOf(
            "id" to stored.id,
            "title" to (definition?.title ?: stored.id),
            "description" to definition?.description.orEmpty(),
            "version" to (definition?.version ?: 0),
            "rcVersion" to definition?.rcVersion.orEmpty(),
            "status" to screenStatus(stored),
            *timeFields("publishedAt", stored.publishedAt).toTypedArray(),
            "publishedBy" to stored.publishedBy.orEmpty(),
            "designed" to (definition?.design != null),
        )
    }
    respondTemplate(
        "admin/components.ftl",
        page("Components") + mapOf(
            "components" to rows,
            "error" to error.orEmpty(),
            "newId" to newId,
            "sizePresets" to SIZE_PRESETS.map { it.model },
            // The form keeps what was picked when it comes back with an error.
            "newSize" to (form?.get("size") ?: SIZE_PRESETS.first().key),
            "newWidth" to (form?.get("width") ?: SIZE_PRESETS.first().width.toString()),
            "newHeight" to (form?.get("height") ?: SIZE_PRESETS.first().height.toString()),
            "newFill" to (form?.get("fill") ?: "1"),
            "rcVersion" to CustomComponents.RC_VERSION,
        ),
    )
}

private suspend fun ApplicationCall.editor(
    components: ComponentStore,
    stored: io.composecast.server.store.ScreenStore.StoredScreen,
    json: String,
    checked: ComponentJson.Checked,
    notice: String?,
    phone: Boolean,
    hasAi: Boolean = false,
) {
    val definition = checked.definition ?: ComponentJson.check(json).definition
    respondTemplate(
        "admin/component.ftl",
        page(stored.id) + mapOf(
            "id" to stored.id,
            "json" to json,
            "problems" to checked.problems,
            "warnings" to emptyList<String>(),
            "status" to screenStatus(stored),
            *timeFields("publishedAt", stored.publishedAt).toTypedArray(),
            "publishedBy" to stored.publishedBy.orEmpty(),
            "notice" to notice.orEmpty(),
            "hasDraft" to (stored.draftJson != null && stored.liveJson != null),
            *timeFields("draftUpdatedAt", stored.updatedAt).toTypedArray(),
            "history" to historyRows(components, stored.id),
            "usage" to (definition?.let(::usage) ?: ""),
            "designed" to (definition?.design != null || "\"design\"" in json),
            "phoneImage" to phone,
            "hasAi" to hasAi,
            "rcVersion" to CustomComponents.RC_VERSION,
        ),
    )
}

/** The screen JSON that uses [definition], with its required params filled with samples. */
private fun usage(definition: ComponentDefinition): String {
    val use = Palette.customStarter(definition.id, CustomComponents.requiredSampleArgs(definition))
    return Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), use)
}

private suspend fun ApplicationCall.notFound() =
    respondText("No component '$screenId'", status = HttpStatusCode.NotFound)

private fun String.urlEncoded() = URLEncoder.encode(this, Charsets.UTF_8).replace("+", "%20")
