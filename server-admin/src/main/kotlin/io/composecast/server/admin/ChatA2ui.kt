package io.composecast.server.admin

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * The phone authoring chat's controls as A2UI v0.9 messages (T-079, ADR 0047; format verified in
 * `docs/a2ui.md`). Built by the server from a fixed set of components, never by the model, so they
 * are deterministic and testable. Screens never travel as A2UI: the draft is a Remote Compose preview.
 *
 * The app answers taps with the event names below: [SUGGEST] (context `text`: send it as the next
 * message), [UNDO] (`POST …/undo`), [PUBLISH] (context `screenId`: `POST …/publish`).
 */
internal object ChatA2ui {
    const val VERSION = "v0.9"
    const val BASIC_CATALOG = "https://a2ui.org/specification/v0_9/catalogs/basic/catalog.json"
    const val SUGGEST = "suggest"
    const val UNDO = "undo"
    const val PUBLISH = "publish"

    /**
     * The messages of one agent turn's surface (`turn-<id>`): suggestion buttons, and a card with
     * Undo and Publish while this turn's change is the current draft. Empty when there is nothing to show.
     */
    fun controls(
        turnId: Int,
        screenId: String,
        suggestions: List<String>,
        canUndo: Boolean,
        canPublish: Boolean,
    ): List<JsonObject> {
        if (suggestions.isEmpty() && !canUndo && !canPublish) return emptyList()
        val surfaceId = "turn-$turnId"
        val components = buildList {
            val rootChildren = mutableListOf<String>()
            if (suggestions.isNotEmpty()) {
                rootChildren += "suggestions"
                add(container("suggestions", "Column", suggestions.indices.map { "suggestion-$it" }))
                suggestions.forEachIndexed { i, text ->
                    addAll(button("suggestion-$i", text, "default", event(SUGGEST, "text" to text)))
                }
            }
            if (canUndo || canPublish) {
                rootChildren += "draft"
                add(component("draft", "Card") { put("child", "draft-body") })
                add(container("draft-body", "Column", listOf("draft-text", "draft-actions")))
                add(
                    component("draft-text", "Text") {
                        put(
                            "text",
                            if (canPublish) "Draft saved. Publish “$screenId” to every app?" else "Draft saved.",
                        )
                    },
                )
                add(
                    container(
                        "draft-actions",
                        "Row",
                        listOfNotNull("undo".takeIf { canUndo }, "publish".takeIf { canPublish }),
                    ),
                )
                if (canUndo) addAll(button("undo", "Undo", "borderless", event(UNDO)))
                if (canPublish) addAll(button("publish", "Publish", "primary", event(PUBLISH, "screenId" to screenId)))
            }
            add(0, container("root", "Column", rootChildren))
        }
        return listOf(
            message("createSurface") {
                put("surfaceId", surfaceId)
                put("catalogId", BASIC_CATALOG)
            },
            message("updateComponents") {
                put("surfaceId", surfaceId)
                put("components", JsonArray(components))
            },
        )
    }

    private fun message(kind: String, body: JsonObjectBuilder.() -> Unit) = buildJsonObject {
        put("version", VERSION)
        putJsonObject(kind, body)
    }

    private fun component(id: String, type: String, props: JsonObjectBuilder.() -> Unit) = buildJsonObject {
        put("id", id)
        put("component", type)
        props()
    }

    private fun container(id: String, type: String, children: List<String>) = component(id, type) {
        putJsonArray("children") { children.forEach { add(JsonPrimitive(it)) } }
    }

    /** A button and its label: in the basic catalog a Button's `child` is another component. */
    private fun button(id: String, label: String, variant: String, action: JsonObject) = listOf(
        component(id, "Button") {
            put("child", "$id-label")
            put("variant", variant)
            put("action", action)
        },
        component("$id-label", "Text") { put("text", label) },
    )

    private fun event(name: String, vararg context: Pair<String, String>) = buildJsonObject {
        putJsonObject("event") {
            put("name", name)
            if (context.isNotEmpty()) {
                putJsonObject("context") { context.forEach { (k, v) -> put(k, v) } }
            }
        }
    }

    /** For tests and the API: the messages as one JSON array. */
    fun array(messages: List<JsonObject>): JsonArray = buildJsonArray { messages.forEach { add(it) } }
}
