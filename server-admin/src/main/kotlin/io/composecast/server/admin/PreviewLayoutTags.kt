package io.composecast.server.admin

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Stamps every component in a screen's JSON with its [ScreenTree] path in
 * `modifier.semantics.description` (for preview rendering only, never saved). After the
 * `preview-renderer` lays out the document, `ScreenDocument.layoutNodes()` reads those descriptions
 * back with exact pixel bounds so the visual editor's phone preview supports hover & click-to-select
 * (T-069).
 */
internal object PreviewLayoutTags {
    const val PREFIX = "__cc_node:"

    private val SCREEN_LISTS = listOf("components", "error")

    /** Returns [json] with every taggable component stamped, or [json] unchanged if not valid JSON. */
    fun apply(json: String): String {
        val root = runCatching { Json.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return json
        return tagScreen(root).toString()
    }

    /** Strips [PREFIX] from a layout node's content description, or null if it is not a preview tag. */
    fun pathFromDescription(description: String): String? =
        description.removePrefix(PREFIX).takeIf { description.startsWith(PREFIX) && it.isNotEmpty() }

    private fun tagScreen(root: JsonObject): JsonObject {
        val updated = root.toMutableMap()
        for (listName in SCREEN_LISTS) {
            val items = root[listName] as? JsonArray ?: continue
            updated[listName] = tagList(items, listName)
        }
        return JsonObject(updated)
    }

    private fun tagList(items: JsonArray, listPath: String): JsonArray =
        JsonArray(items.mapIndexed { index, element -> tagNode(element, "$listPath.$index") })

    private fun tagNode(element: JsonElement, path: String): JsonElement {
        val obj = element as? JsonObject ?: return element
        val type = (obj["type"] as? JsonPrimitive)?.content ?: return element
        val updated = obj.toMutableMap()
        val lists = FormSchema.componentTypes[type]?.let(FormSchema::componentLists).orEmpty()
        for (listName in lists) {
            val children = obj[listName] as? JsonArray ?: continue
            updated[listName] = tagList(children, "$path.$listName")
        }
        // `repeat` expands in place and has no modifier; its template items are tagged above.
        if (type != "repeat") {
            val modifier = (obj["modifier"] as? JsonObject)?.toMutableMap() ?: mutableMapOf()
            val semantics = (modifier["semantics"] as? JsonObject)?.toMutableMap() ?: mutableMapOf()
            semantics.remove("hidden")
            semantics["description"] = JsonPrimitive("$PREFIX$path")
            modifier["semantics"] = JsonObject(semantics)
            updated["modifier"] = JsonObject(modifier)
        }
        return JsonObject(updated)
    }
}
