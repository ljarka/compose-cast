package io.composecast.server.admin

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Navigation in the screen AI (T-082, owner 2026-12-17): the AI knows the app's screens, asks which
 * one a tap should open when the user did not say, and may create a new **empty** screen as a
 * target (`"newScreens"`): one chat designs one screen; the new one is designed later in its own chat.
 */
internal const val MAX_NEW_SCREENS = 3
private const val MAX_NEW_SCREEN_TITLE = 80

/** The answer option the AI offers for "a new screen" (the prompt asks for exactly this text). */
internal const val NEW_SCREEN_OPTION = "New empty screen"

internal data class NewScreenSpec(val id: String, val title: String)

/** `"newScreens"`: at most [MAX_NEW_SCREENS] `{id, title}` with free, valid ids. */
internal fun parseNewScreens(raw: JsonElement?, existing: Set<String>): Pair<List<NewScreenSpec>, List<String>> {
    if (raw == null || raw is JsonNull) return emptyList<NewScreenSpec>() to emptyList()
    val array = raw as? JsonArray ?: return emptyList<NewScreenSpec>() to listOf("newScreens: must be a JSON array")
    if (array.size > MAX_NEW_SCREENS) {
        return emptyList<NewScreenSpec>() to listOf("newScreens: at most $MAX_NEW_SCREENS screens per answer")
    }
    val specs = mutableListOf<NewScreenSpec>()
    val problems = mutableListOf<String>()
    array.forEachIndexed { index, element ->
        val obj = element as? JsonObject
        val id = (obj?.get("id") as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim().orEmpty()
        val title = (obj?.get("title") as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
            ?.take(MAX_NEW_SCREEN_TITLE)?.ifEmpty { null } ?: id
        when {
            obj == null -> problems += "newScreens[$index]: must be a JSON object {id, title}"
            !SCREEN_ID.matches(id) -> problems += "newScreens[$index]: id '$id' must match [a-z0-9][a-z0-9_-]{0,63}"
            id in existing -> problems += "newScreens[$index]: screen '$id' already exists; navigate to it instead"
            specs.any { it.id == id } -> problems += "newScreens[$index]: duplicate id '$id'"
            else -> specs += NewScreenSpec(id, title)
        }
    }
    return specs to problems
}

/** Every navigate target in [element]: `{"type":"navigate","screen":…}` and `"navigate:<id>"` strings. */
internal fun navigateTargets(element: JsonElement?): Set<String> = buildSet {
    fun walk(e: JsonElement?) {
        when (e) {
            is JsonObject -> {
                val screen = e["screen"] as? JsonPrimitive
                if ((e["type"] as? JsonPrimitive)?.content == "navigate" &&
                    screen?.isString == true
                ) {
                    add(screen.content)
                }
                e.values.forEach(::walk)
            }
            is JsonArray -> e.forEach(::walk)
            is JsonPrimitive -> if (e.isString && e.content.startsWith("navigate:")) {
                add(e.content.removePrefix("navigate:").substringBefore('?'))
            }
            else -> Unit
        }
    }
    walk(element)
}

/**
 * Navigate targets the AI added that point nowhere: not an existing screen, not one it declares in
 * `newScreens`, not already in the current screen (old links are the user's business), not a binding.
 */
internal fun unknownNavigationProblems(
    proposed: JsonElement?,
    current: JsonElement?,
    known: Set<String>,
): List<String> {
    val allowed = known + navigateTargets(current) + "main"
    return navigateTargets(proposed)
        .filter { it !in allowed && "{{" !in it }
        .map {
            "navigate: unknown screen '$it'; use an id from \"Screens of this app\" or declare it in \"newScreens\""
        }
}

/** The prompt section: the app's screens as navigate targets, and how to ask for or create one. */
internal fun screensPromptSection(screens: Map<String, String>, currentId: String, canAskQuestions: Boolean): String =
    buildString {
        val others = screens.filterKeys { it != currentId }
        append("\n\nScreens of this app (navigate targets; \"screen\" in a navigate action is the id):\n")
        if (others.isEmpty()) {
            append("(none besides this one)\n")
        } else {
            others.forEach { (id, title) -> append("- $id (\"$title\")\n") }
        }
        append(
            "The current screen is \"$currentId\". Navigate only to the ids above or to new ones in \"newScreens\".\n",
        )
        if (canAskQuestions) {
            append(
                """
                When the user wants a tap to open another screen but did not say which one, do NOT guess: ask
                one choice question {"id":"target","label":"Which screen should it open?","options":[the ids
                above (the most relevant ones if there are many), "$NEW_SCREEN_OPTION"]} and one text question
                {"id":"new_screen","label":"Name of the new screen (only for a new one)","kind":"text"}.
                """.trimIndent(),
            )
            append("\n")
        }
        append(
            """
            To navigate to a screen that does not exist yet, add "newScreens": [{"id":"offers","title":"Offers"}]
            (id: [a-z0-9][a-z0-9_-]{0,63}, at most $MAX_NEW_SCREENS) and navigate to its id: the server creates
            each as an EMPTY draft, which the user designs later in its own chat. Never design the other screen here.
            """.trimIndent(),
        )
    }
