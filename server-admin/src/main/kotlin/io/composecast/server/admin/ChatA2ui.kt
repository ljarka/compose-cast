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
 * Every agent turn of the phone authoring chat as one A2UI v0.9 surface (T-079, ADR 0047; format
 * verified in `docs/a2ui.md`): its text, problems, its own screen preview, suggestions and the
 * Undo/Publish card. Built by the server from a fixed set of components, never by the model, so it
 * is deterministic and testable.
 *
 * The surfaces use the compose-cast chat catalog [CHAT_CATALOG]: the A2UI basic catalog plus
 * [SCREEN_PREVIEW] (property `turn`), which the app renders by playing that turn's screen as a
 * Remote Compose document (`GET …/turns/{turn}/document`). Screens never travel as A2UI: the
 * component only says where the RC preview goes.
 *
 * The app answers taps with the event names below: [SUGGEST] (context `text`: send it as the next
 * message), [UNDO] (`POST …/undo`), [PUBLISH] (context `screenId`: `POST …/publish`).
 */
internal object ChatA2ui {
    const val VERSION = "v0.9"
    const val CHAT_CATALOG = "urn:composecast:a2ui:chat:v1"
    const val SCREEN_PREVIEW = "ScreenPreview"
    const val SUGGEST = "suggest"
    const val UNDO = "undo"
    const val PUBLISH = "publish"

    /** What one agent turn shows; [canUndo]/[canPublish] only on the turn whose change is the draft. */
    data class AgentTurn(
        val turnId: Int,
        val screenId: String,
        val text: String,
        val problems: List<String> = emptyList(),
        val undone: Boolean = false,
        val hasPreview: Boolean = false,
        val suggestions: List<String> = emptyList(),
        val canUndo: Boolean = false,
        val canPublish: Boolean = false,
    )

    /** The `createSurface` + `updateComponents` messages of [turn]'s surface `turn-<id>`. */
    fun surface(turn: AgentTurn): List<JsonObject> {
        val components = mutableListOf<JsonObject>()
        val root = mutableListOf("reply")
        components += text("reply", turn.text)
        turn.problems.forEachIndexed { i, problem ->
            root += "problem-$i"
            components += text("problem-$i", "• $problem", variant = "caption")
        }
        if (turn.undone) {
            root += "undone"
            components += text("undone", "Undone", variant = "caption")
        }
        if (turn.hasPreview) {
            root += "preview"
            components += component("preview", SCREEN_PREVIEW) { put("turn", turn.turnId.toString()) }
        }
        if (turn.suggestions.isNotEmpty()) {
            root += "suggestions"
            components += container("suggestions", "Column", turn.suggestions.indices.map { "suggestion-$it" })
            turn.suggestions.forEachIndexed { i, suggestion ->
                components.addAll(button("suggestion-$i", suggestion, "default", event(SUGGEST, "text" to suggestion)))
            }
        }
        if (turn.canUndo || turn.canPublish) {
            root += "draft"
            components.addAll(draftCard(turn))
        }
        components.add(0, container("root", "Column", root))
        val surfaceId = "turn-${turn.turnId}"
        return listOf(
            message("createSurface") {
                put("surfaceId", surfaceId)
                put("catalogId", CHAT_CATALOG)
            },
            message("updateComponents") {
                put("surfaceId", surfaceId)
                put("components", JsonArray(components))
            },
        )
    }

    /** The publish confirmation: the user's tap on Publish is the explicit act (ADR 0036). */
    private fun draftCard(turn: AgentTurn) = buildList {
        add(component("draft", "Card") { put("child", "draft-body") })
        add(container("draft-body", "Column", listOf("draft-text", "draft-actions")))
        add(
            text(
                "draft-text",
                if (turn.canPublish) "Draft saved. Publish “${turn.screenId}” to every app?" else "Draft saved.",
            ),
        )
        add(
            container(
                "draft-actions",
                "Row",
                listOfNotNull("undo".takeIf { turn.canUndo }, "publish".takeIf { turn.canPublish }),
            ),
        )
        if (turn.canUndo) addAll(button("undo", "Undo", "borderless", event(UNDO)))
        if (turn.canPublish) {
            addAll(
                button("publish", "Publish", "primary", event(PUBLISH, "screenId" to turn.screenId)),
            )
        }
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

    private fun text(id: String, text: String, variant: String? = null) = component(id, "Text") {
        put("text", text)
        variant?.let { put("variant", it) }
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
        text("$id-label", label),
    )

    private fun event(name: String, vararg context: Pair<String, String>) = buildJsonObject {
        putJsonObject("event") {
            put("name", name)
            if (context.isNotEmpty()) {
                putJsonObject("context") { context.forEach { (k, v) -> put(k, v) } }
            }
        }
    }

    /** The messages as one JSON array (the API's `a2ui` field). */
    fun array(messages: List<JsonObject>): JsonArray = buildJsonArray { messages.forEach { add(it) } }
}
