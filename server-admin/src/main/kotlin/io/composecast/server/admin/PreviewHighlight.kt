package io.composecast.server.admin

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/**
 * The visual editor's selection frame on the phone preview: the selected component gets a
 * [COLOR] border in the screen JSON that is rendered for the preview image only (never saved).
 *
 * A border is a paint-only modifier in Remote Compose, but it is painted before the component's
 * content (`LayoutComponent.internalPaintingComponent`, alpha23): an image or a child with a
 * background covered it completely. So the component's padding also grows by [WIDTH] on every side:
 * the content moves inside the frame. Sizes include the padding, so a component with a fixed or
 * fill size keeps its place; one that wraps its content grows by 2 × [WIDTH] dp in the preview.
 * Buttons and cards without an explicit padding keep their built-in one instead (it already insets
 * the content; an explicit padding would replace it).
 */
internal object PreviewHighlight {
    /** Loud on light and dark screens and unlike typical brand colors. */
    const val COLOR = "#FF2D9B"

    /** dp: visible on the scaled-down phone image. */
    const val WIDTH = 3

    /** Types the renderer pads when the modifier has no padding (`defaultPadding`, sdk-server `Style.kt`). */
    private val BUILT_IN_PADDING = setOf("button", "card")

    /**
     * [json] with the component at [path] framed, or null when [path] is not a component (the
     * screen, a list heading, a data source) or the JSON cannot be read: the caller then renders
     * the screen unchanged.
     */
    fun apply(json: String, path: String): String? {
        if (path.isEmpty()) return null
        val root = runCatching { Json.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return null
        val node = ScreenTree.get(root, path) as? JsonObject ?: return null
        if (node["type"] !is JsonPrimitive) return null
        if ((node["type"] as JsonPrimitive).content == "repeat") return repeat(root, path, node)?.toString()
        return ScreenTree.set(root, path, framed(node)).toString()
    }

    /**
     * A repeat has no modifier (it expands in place into its parent): its items are wrapped in a
     * container of the parent's direction (same spacing and alignment) that gets the frame. In a
     * grid, flow or carousel a wrapper would become one cell or page, so each item of the template is framed
     * instead.
     * Inside another repeat's template (or an unknown parent) nothing is framed.
     */
    private fun repeat(root: JsonObject, path: String, node: JsonObject): JsonObject? {
        val segments = path.split('.')
        val parentPath = segments.dropLast(2).joinToString(".")
        val parent = if (parentPath.isEmpty()) null else ScreenTree.get(root, parentPath) as? JsonObject
        val parentType = (parent?.get("type") as? JsonPrimitive)?.content ?: "column"
        fun copied(vararg keys: String) = keys.mapNotNull { key -> parent?.get(key)?.let { key to it } }.toMap()
        val wrapper = when (parentType) {
            "column", "card", "expandable" -> mapOf("type" to JsonPrimitive("column")) +
                copied("spacing", "horizontalAlignment") +
                ("modifier" to buildJsonObject { put("width", "fill") })
            "row" -> mapOf("type" to JsonPrimitive("row")) + copied("spacing", "verticalAlignment")
            "box", "fitBox" -> mapOf("type" to JsonPrimitive("box")) +
                copied("horizontalAlignment", "verticalAlignment")
            "grid", "flow", "carousel" -> {
                val template = node["template"] as? JsonArray ?: return null
                val items = template.map { item ->
                    (item as? JsonObject)?.takeIf { it.hasModifier() }?.let(::framed)
                        ?: item
                }
                return ScreenTree.set(root, path, JsonObject(node + ("template" to JsonArray(items))))
            }
            else -> return null
        }
        val framedWrapper = framed(JsonObject(wrapper + ("children" to JsonArray(listOf(node)))))
        return ScreenTree.set(root, path, framedWrapper)
    }

    /** Every component type has a modifier except `repeat`. */
    private fun JsonObject.hasModifier() = (this["type"] as? JsonPrimitive)?.content.let {
        it != null && it != "repeat"
    }

    /** [node] with the frame: a border, and the padding grown by [WIDTH] (see the class comment). */
    private fun framed(node: JsonObject): JsonObject {
        val modifier = node["modifier"] as? JsonObject ?: JsonObject(emptyMap())
        val border = buildJsonObject {
            put("width", WIDTH)
            put("color", COLOR)
        }
        val type = (node["type"] as JsonPrimitive).content
        // A component with built-in padding keeps it (an explicit padding would replace it and shrink
        // the component); that padding already keeps the content off the frame.
        val keepPadding = modifier["padding"] == null && type in BUILT_IN_PADDING
        val framing = if (keepPadding) {
            mapOf("border" to border)
        } else {
            mapOf("border" to border, "padding" to inset(modifier["padding"]))
        }
        return JsonObject(node + ("modifier" to JsonObject(modifier + framing)))
    }

    /** [padding] (a number or `{start, top, end, bottom}`) plus [WIDTH] on every side. */
    private fun inset(padding: JsonElement?): JsonElement {
        if (padding is JsonPrimitive) return JsonPrimitive((padding.intOrNull ?: 0) + WIDTH)
        val sides = padding as? JsonObject ?: JsonObject(emptyMap())
        return buildJsonObject {
            for (side in listOf("start", "top", "end", "bottom")) {
                put(side, ((sides[side] as? JsonPrimitive)?.intOrNull ?: 0) + WIDTH)
            }
        }
    }
}
