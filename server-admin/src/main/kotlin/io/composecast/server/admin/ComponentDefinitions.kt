package io.composecast.server.admin

import io.composecast.protocol.BrandConfig
import io.composecast.protocol.ComponentDefinition
import io.composecast.protocol.ComponentDesign
import io.composecast.protocol.ComponentJson
import io.composecast.protocol.ComponentParam
import io.composecast.server.sdk.CustomComponents
import io.composecast.server.store.ComponentStore
import io.composecast.server.store.ScreenStore
import io.composecast.server.store.SettingsStore
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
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
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.net.URLEncoder

/** New component ids: safe in URLs and file names (`components/<id>.json`). */
internal val COMPONENT_ID = Regex("[a-z0-9][a-z0-9_-]{0,63}")

internal val COMPONENT_NOTICES = mapOf(
    "saved" to "Draft saved (as formatted JSON). Screens still use the published version.",
    "published" to "Published: screens use this version from their next render.",
    "rolledback" to "Rolled back: screens use the chosen version. A pending draft was kept.",
    "draftReverted" to "Draft reverted: showing the last published version.",
    "revisionRemoved" to "Removed the revision from history.",
)

/** A valid first draft: a rounded box with a text param, to be replaced (by hand or by an LLM). */
internal fun starter(id: String) = ComponentDefinition(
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
 * A canvas size of the designer's Size buttons ([width] × [height] dp; the height is also the
 * height on the phone). [use] says what it suits. How wide the component is on screen is up to the
 * screen (it fills its place: the screen width, a grid cell, a row weight), not the component
 * (owner 2026-12-05: no "Width on screen").
 */
internal data class SizePreset(val label: String, val icon: String, val width: Int, val height: Int, val use: String) {
    val model: Map<String, Any>
        get() = mapOf(
            "label" to label,
            "icon" to icon,
            "width" to width,
            "height" to height,
            "hint" to "$width×$height dp · $use",
        )
}

/** The designer's Size row, in this order; new components start on the first (owner 2026-12-05). */
internal val SIZE_PRESETS = listOf(
    SizePreset("Full", "▬", 360, 120, "a banner across the screen"),
    SizePreset("Tall", "▭", 360, 220, "a large card across the screen"),
    SizePreset("Half", "◧", 172, 120, "a tile, two side by side (grid of 2)"),
    SizePreset("Square", "▢", 172, 172, "a square tile, two side by side"),
    SizePreset("Vertical", "▮", 172, 260, "a tall tile, two side by side"),
)

/** A blank canvas of the first size preset, ready to draw on or fill with AI (T-057). */
internal fun starterDesign(id: String) = ComponentDefinition(
    id = id,
    rcVersion = CustomComponents.RC_VERSION,
    design = SIZE_PRESETS.first().let {
        ComponentDesign(width = it.width.toFloat(), height = it.height.toFloat())
    },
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
internal fun String.scriptSafe() = replace("</", "<\\/")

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

/**
 * The screens that use each component: a `{"type": "custom", "component": id}` node anywhere in a
 * screen's draft or live JSON. Read from the raw JSON, so a screen that does not validate still counts.
 */
internal fun componentUses(screens: ScreenStore): Map<String, List<String>> {
    val uses = sortedMapOf<String, MutableSet<String>>()
    fun walk(e: JsonElement, screen: String) {
        when (e) {
            is JsonObject -> {
                val type = (e["type"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                val component = (e["component"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                if (type == "custom" && component != null) uses.getOrPut(component) { sortedSetOf() } += screen
                e.values.forEach { walk(it, screen) }
            }
            is JsonArray -> e.forEach { walk(it, screen) }
            else -> Unit
        }
    }
    screens.list().forEach { stored ->
        listOfNotNull(stored.draftJson, stored.liveJson).forEach { json ->
            runCatching { Json.parseToJsonElement(json) }.getOrNull()?.let { walk(it, stored.id) }
        }
    }
    return uses.mapValues { it.value.toList() }
}
