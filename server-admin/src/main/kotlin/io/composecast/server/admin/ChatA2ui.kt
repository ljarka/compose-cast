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
 * message), [UNDO] (`POST …/undo`), [PUBLISH] (context `screenId`: `POST …/publish`). "Fix errors" on a
 * failed turn is a [SUGGEST] too: its text is [fixMessage], so the app needs no extra event.
 */
internal object ChatA2ui {
    const val VERSION = "v0.9"
    const val CHAT_CATALOG = "urn:composecast:a2ui:chat:v1"
    const val SCREEN_PREVIEW = "ScreenPreview"
    const val SUGGEST = "suggest"
    const val ANSWER = "answer"
    const val UNDO = "undo"
    const val PUBLISH = "publish"
    const val LESSON_APPROVE = "lesson_approve"
    const val LESSON_DISMISS = "lesson_dismiss"

    /** T-080: a lesson the AI learnt in this turn; pending ones ask the person to approve them. */
    data class Lesson(val id: Int, val text: String, val protocolSuggestion: String?, val approved: Boolean)

    /** What one agent turn shows; [canUndo]/[canPublish] only on the turn whose change is the draft. */
    data class AgentTurn(
        val turnId: Int,
        val screenId: String,
        val text: String,
        val problems: List<String> = emptyList(),
        val undone: Boolean = false,
        val hasPreview: Boolean = false,
        val suggestions: List<String> = emptyList(),
        val questions: List<ClarifyingQuestion> = emptyList(),
        val canUndo: Boolean = false,
        val canPublish: Boolean = false,
        val canFix: Boolean = false,
        val lesson: Lesson? = null,
    )

    /**
     * The message the "Fix errors" button sends: the problems, so the model (which also gets its
     * failed answer, see `modelHistory`) knows what to repair. Fits [MAX_CHAT_MESSAGE].
     */
    fun fixMessage(problems: List<String>): String {
        val head = "Fix these errors in your last answer and send the whole screen JSON again:"
        val out = StringBuilder(head)
        for (problem in problems) {
            val line = "\n- " + problem.take(MAX_FIX_PROBLEM)
            if (out.length + line.length > MAX_CHAT_MESSAGE) break
            out.append(line)
        }
        return out.toString()
    }

    private const val MAX_FIX_PROBLEM = 400

    /** The `createSurface` (+ optional `updateDataModel`) + `updateComponents` messages of [turn]'s surface. */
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
        if (turn.questions.isNotEmpty()) {
            root += "questions"
            components.addAll(questionsCard(turn.questions))
        }
        if (turn.suggestions.isNotEmpty()) {
            root += "suggestions"
            components += container("suggestions", "Column", turn.suggestions.indices.map { "suggestion-$it" })
            turn.suggestions.forEachIndexed { i, suggestion ->
                components.addAll(button("suggestion-$i", suggestion, "default", event(SUGGEST, "text" to suggestion)))
            }
        }
        turn.lesson?.let { lesson ->
            root += "lesson"
            components.addAll(lessonCard(lesson))
        }
        if (turn.canUndo || turn.canPublish || turn.canFix) {
            root += "draft"
            components.addAll(draftCard(turn))
        }
        components.add(0, container("root", "Column", root))
        val surfaceId = "turn-${turn.turnId}"
        return buildList {
            add(
                message("createSurface") {
                    put("surfaceId", surfaceId)
                    put("catalogId", CHAT_CATALOG)
                },
            )
            if (turn.questions.isNotEmpty()) {
                add(
                    message("updateDataModel") {
                        put("surfaceId", surfaceId)
                        put("path", "/")
                        putJsonObject("value") {
                            turn.questions.forEach { q ->
                                if (q.isChoice) putJsonArray(questionKey(q)) {} else put(questionKey(q), "")
                            }
                        }
                    },
                )
            }
            add(
                message("updateComponents") {
                    put("surfaceId", surfaceId)
                    put("components", JsonArray(components))
                },
            )
        }
    }

    /** Interactive clarifying questions: `ChoicePicker` (chips) / `TextField` bound to the surface data model. */
    private fun questionsCard(questions: List<ClarifyingQuestion>) = buildList {
        add(component("questions", "Card") { put("child", "questions-body") })
        val children = questions.map { "question-${it.id}" } + "questions-submit"
        add(container("questions-body", "Column", children))
        questions.forEach { q ->
            val path = "/${questionKey(q)}"
            if (q.isChoice) {
                add(
                    component("question-${q.id}", "ChoicePicker") {
                        put("label", q.label)
                        putJsonArray("options") {
                            q.options.forEach { opt ->
                                add(
                                    buildJsonObject {
                                        put("label", opt)
                                        put("value", opt)
                                    },
                                )
                            }
                        }
                        putJsonObject("value") { put("path", path) }
                        put("variant", if (q.multiple) "multipleSelection" else "mutuallyExclusive")
                        put("displayStyle", "chips")
                    },
                )
            } else {
                add(
                    component("question-${q.id}", "TextField") {
                        put("label", q.label)
                        putJsonObject("value") { put("path", path) }
                        put("variant", "shortText")
                    },
                )
            }
        }
        val submitAction = buildJsonObject {
            putJsonObject("event") {
                put("name", ANSWER)
                putJsonObject("context") {
                    questions.forEach { q ->
                        putJsonObject(q.label) { put("path", "/${questionKey(q)}") }
                    }
                }
            }
        }
        addAll(button("questions-submit", "Continue", "primary", submitAction))
    }

    private fun questionKey(question: ClarifyingQuestion): String = "q_${question.id}"

    /**
     * T-080: the lesson card. Pending: the rule, the suggested protocol change (if any), Remember
     * ([LESSON_APPROVE]) and Dismiss ([LESSON_DISMISS]), context `lessonId`. Approved: one caption.
     */
    private fun lessonCard(lesson: Lesson) = buildList {
        if (lesson.approved) {
            add(text("lesson", "Lesson saved: ${lesson.text}", variant = "caption"))
            return@buildList
        }
        add(component("lesson", "Card") { put("child", "lesson-body") })
        val body = listOfNotNull(
            "lesson-title",
            "lesson-text",
            "lesson-protocol".takeIf { lesson.protocolSuggestion != null },
            "lesson-actions",
        )
        add(container("lesson-body", "Column", body))
        add(text("lesson-title", "The AI learnt a lesson. Remember it for future screens?"))
        add(text("lesson-text", lesson.text))
        lesson.protocolSuggestion?.let {
            add(text("lesson-protocol", "Suggested protocol change for the developers: $it", variant = "caption"))
        }
        add(container("lesson-actions", "Row", listOf("lesson-dismiss", "lesson-approve")))
        val context = "lessonId" to lesson.id.toString()
        addAll(button("lesson-dismiss", "Dismiss", "borderless", event(LESSON_DISMISS, context)))
        addAll(button("lesson-approve", "Remember", "primary", event(LESSON_APPROVE, context)))
    }

    /** The publish confirmation (or failed-turn undo): the user's tap on Publish is the explicit act (ADR 0036). */
    private fun draftCard(turn: AgentTurn) = buildList {
        add(component("draft", "Card") { put("child", "draft-body") })
        add(container("draft-body", "Column", listOf("draft-text", "draft-actions")))
        val message = when {
            turn.problems.isNotEmpty() && turn.canFix ->
                "Nothing was saved. Let the AI fix these errors, or undo this failed turn."
            turn.problems.isNotEmpty() -> "Nothing was saved. Undo this failed turn to keep editing cleanly."
            turn.canPublish -> "Draft saved. Publish “${turn.screenId}” to every app?"
            else -> "Draft saved."
        }
        add(text("draft-text", message))
        add(
            container(
                "draft-actions",
                "Row",
                listOfNotNull(
                    "undo".takeIf { turn.canUndo },
                    "fix".takeIf { turn.canFix },
                    "publish".takeIf { turn.canPublish },
                ),
            ),
        )
        if (turn.canUndo) addAll(button("undo", "Undo", "borderless", event(UNDO)))
        if (turn.canFix) {
            addAll(button("fix", "Fix errors", "primary", event(SUGGEST, "text" to fixMessage(turn.problems))))
        }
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
