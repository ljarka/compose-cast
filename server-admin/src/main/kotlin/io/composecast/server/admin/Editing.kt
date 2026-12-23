package io.composecast.server.admin

import io.composecast.protocol.BrandConfig
import io.composecast.protocol.Component
import io.composecast.protocol.ComponentDefinition
import io.composecast.protocol.ScreenJson
import io.composecast.server.sdk.CustomComponents
import io.composecast.server.store.ScreenStore
import io.composecast.server.store.SettingsStore
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.freemarker.respondTemplate
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URLEncoder

/** The screen being edited: the draft if there is one, else the live version. */
internal class Editing(
    val stored: ScreenStore.StoredScreen,
    val json: String = stored.draftJson ?: stored.liveJson.orEmpty(),
    /** Live custom components (T-049): a `custom` node gets a form from its definition's params. */
    private val custom: Map<String, ComponentDefinition> = emptyMap(),
) {
    val root: JsonObject = Json.parseToJsonElement(json) as JsonObject

    fun node(path: String): JsonObject? = ScreenTree.get(root, path) as? JsonObject

    private fun type(path: String) = (node(path)?.get("type") as? JsonPrimitive)?.content

    /** A data source node `data.<name>` (T-031 W3). */
    fun isSource(path: String) = path != NEW_SOURCE && path.startsWith("data.") && path.count { it == '.' } == 1

    /** An on-device screen value node `values.<name>`. */
    fun isValue(path: String) = path != NEW_VALUE && path.startsWith("values.") && path.count { it == '.' } == 1

    /** A component list path (`components`, `components.2.empty`): its last segment is a name. */
    fun isList(path: String) = path != "data" && path != NEW_SOURCE && !isSource(path) &&
        path != "values" && path != NEW_VALUE && !isValue(path) &&
        path.isNotEmpty() && path.substringAfterLast('.').toIntOrNull() == null

    /** The selection exists: the screen, a component, or a component list of the screen or a component. */
    fun exists(path: String): Boolean = when {
        path.isEmpty() || path == "data" || path == "values" || path == NEW_SOURCE || path == NEW_VALUE -> true
        isSource(path) -> (root["data"] as? JsonObject)?.containsKey(path.removePrefix("data.")) == true
        isValue(path) -> (root["values"] as? JsonObject)?.containsKey(path.removePrefix("values.")) == true
        isList(path) -> {
            val owner = if ('.' in path) path.substringBeforeLast('.') else ""
            val name = path.substringAfterLast('.')
            if (owner.isEmpty()) {
                name in setOf("components", "error")
            } else {
                Palette.containers.contains(type(owner)) &&
                    name in FormSchema.componentLists(FormSchema.componentTypes.getValue(type(owner)!!))
            }
        }
        else -> node(path) != null
    }

    /** Form fields of the node at [path] (the screen for `""`); null for a list or nothing. */
    fun fields(path: String): List<FormSchema.Field>? = when {
        path.isEmpty() -> FormSchema.screenFields
        path == "data" || path == "values" -> null
        path == NEW_SOURCE -> FormSchema.sourceFields
        path == NEW_VALUE -> FormSchema.valueFields
        isSource(path) -> FormSchema.sourceFields.takeIf { node(path) != null }
        isValue(path) -> FormSchema.valueFields.takeIf { node(path) != null }
        isList(path) || node(path) == null -> null
        type(path) == "custom" -> customDefinition(path)
            ?.let { FormSchema.customFields(it, custom.keys.sorted()) }
            ?: FormSchema.componentFields("custom") // unknown component: args as JSON
        else -> type(path)?.let(FormSchema::componentFields)
    }

    private fun customDefinition(path: String): ComponentDefinition? =
        (node(path)?.get("component") as? JsonPrimitive)?.content?.let(custom::get)

    /** Current values, defaults written out (components) so the form shows what is really used. */
    fun values(path: String): Map<String, String> {
        val fields = fields(path) ?: return emptyMap()
        if (path.isEmpty()) return FormSchema.values(fields, root)
        if (path == NEW_SOURCE) {
            return FormSchema.values(
                fields,
                FormSchema.sourceWithDefaults(JsonObject(mapOf("url" to JsonPrimitive("")))),
            )
        }
        if (path == NEW_VALUE) {
            return FormSchema.values(fields, FormSchema.valueWithDefaults(JsonObject(emptyMap())))
        }
        if (isSource(path)) return FormSchema.values(fields, FormSchema.sourceWithDefaults(node(path)!!))
        if (isValue(path)) return FormSchema.values(fields, FormSchema.valueWithDefaults(node(path)!!))
        val component = Json.decodeFromJsonElement(Component.serializer(), node(path)!!)
        return FormSchema.values(fields, FormSchema.withDefaults(component))
    }

    /**
     * The node with the form's values; its id/type and component lists are kept from the stored JSON.
     * Renaming a repeat's alias (`as`) renames its uses in the repeat's own lists, like an IDE rename.
     */
    fun rebuild(path: String, parsed: JsonObject): JsonObject {
        val node = node(path)!!
        if (isSource(path) || isValue(path)) return parsed
        val keep = if (path.isEmpty()) {
            // Not in the screen form: id, component lists, data sources and screen values (own nodes).
            listOf("id", "data", "values", "components", "error")
        } else {
            listOf("type") + FormSchema.componentLists(FormSchema.componentTypes.getValue(type(path)!!))
        }
        var kept = keep.mapNotNull { key -> node[key]?.let { key to it } }.toMap()
        if (type(path) == "custom") {
            // Another component picked: its own params, required ones filled with samples (T-049).
            val picked = (parsed["component"] as? JsonPrimitive)?.content
            val next = custom[picked]
            if (picked != (node["component"] as? JsonPrimitive)?.content && next != null) {
                val starter = Palette.customStarter(next.id, CustomComponents.requiredSampleArgs(next))
                return JsonObject(kept + (parsed - "args") + starter.filterKeys { it == "args" })
            }
        }
        if (type(path) == "repeat") {
            val old = (node["as"] as? JsonPrimitive)?.content ?: "item"
            val new = (parsed["as"] as? JsonPrimitive)?.content ?: "item"
            if (old !=
                new
            ) {
                kept =
                    kept.mapValues { (key, value) -> if (key == "type") value else Bindings.rename(value, old, new) }
            }
        }
        return JsonObject(kept + parsed)
    }

    /** What the panel offers for [path]. */
    fun mode(path: String) = when {
        path.isEmpty() -> "screen"
        path == "data" -> "sources"
        path == NEW_SOURCE -> "new-source"
        isSource(path) -> "source"
        path == "values" -> "values"
        path == NEW_VALUE -> "new-value"
        isValue(path) -> "value"
        isList(path) -> "list"
        else -> "component"
    }

    fun isContainer(path: String) = type(path) in Palette.containers

    /**
     * Effective default placeholders for `modifier.width` and `modifier.height` at [path], matching
     * `boxModel` / `defaultWidth` in `sdk-server/.../render/` (ADR 0020).
     */
    fun dimensionPlaceholders(path: String): Map<String, String> {
        val type = type(path) ?: return emptyMap()
        val obj = node(path) ?: return emptyMap()
        val inHorizontal = enclosingContainerType(path) in setOf("row", "flow")
        val slotWidth = if (inHorizontal) "wrap" else "fill"
        fun intProp(key: String, default: Int) = (obj[key] as? JsonPrimitive)?.content?.toIntOrNull() ?: default
        val (defaultWidth, defaultHeight) = when (type) {
            "divider" -> "fill" to "${intProp("thickness", 1)} dp"
            "spacer" -> if (inHorizontal) {
                "${intProp("height", 8)} dp" to "wrap"
            } else {
                "wrap" to "${intProp("height", 8)} dp"
            }
            "icon" -> "${intProp("size", 24)} dp" to "${intProp("size", 24)} dp"
            "model3d" -> "fill" to "240 dp"
            "gauge" -> "${intProp("size", 120)} dp" to "${intProp("size", 120)} dp"
            "donut" -> "${intProp("size", 160)} dp" to "${intProp("size", 160)} dp"
            "sparkline" -> "fill" to "${intProp("height", 64)} dp"
            "progress" -> "fill" to "${intProp("height", 8)} dp"
            "chart" -> "fill" to "${intProp("height", 160)} dp"
            "rating" -> {
                val max = intProp("max", 5)
                val size = intProp("size", 20)
                val w = ((max + (max - 1) * 0.2f) * size).toInt().coerceAtLeast(size)
                "$w dp" to "$size dp"
            }
            "kpi" -> "fill" to "wrap"
            "slider" -> "fill" to "44 dp"
            "stepper" -> "wrap" to "40 dp"
            "textField" -> "fill" to "wrap"
            else -> slotWidth to "wrap"
        }
        return mapOf(
            "modifier.width" to "default: $defaultWidth",
            "modifier.height" to "default: $defaultHeight",
        )
    }

    /** Nearest enclosing layout container's type, skipping `repeat` (expands in place); null for screen root. */
    private fun enclosingContainerType(path: String): String? {
        var current = path
        while ('.' in current) {
            val list = current.substringBeforeLast('.')
            if ('.' !in list) return null
            val parent = list.substringBeforeLast('.')
            val parentType = type(parent)
            if (parentType != "repeat") return parentType
            current = parent
        }
        return null
    }

    fun label(path: String) = when (mode(path)) {
        "screen" -> "Screen"
        "sources" -> "Data sources"
        "new-source" -> "Add data source"
        "source" -> "Data source: ${path.removePrefix("data.")}"
        "values" -> "Screen values"
        "new-value" -> "Add screen value"
        "value" -> "Screen value: ${path.removePrefix("values.")}"
        "list" -> "List: ${path.substringAfterLast('.')}"
        else -> node(path)?.let(ScreenTree::displayType).orEmpty()
    }

    /**
     * Where a `custom` node's component is edited: its designer when it was drawn there, else its
     * JSON editor; null for other nodes and for components that are not live.
     */
    fun componentLink(path: String, appBase: String = "/admin"): String? {
        if (mode(path) != "component" || type(path) != "custom") return null
        val definition = customDefinition(path) ?: return null
        val base = "$appBase/components/${definition.id.urlEncoded()}"
        return if (definition.design != null) "$base/design" else base
    }

    companion object {
        const val NEW_SOURCE = "data.__new__"
        const val NEW_VALUE = "values.__new__"
    }
}
