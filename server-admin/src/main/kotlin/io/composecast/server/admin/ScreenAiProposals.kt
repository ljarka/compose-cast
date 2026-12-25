package io.composecast.server.admin

import io.composecast.protocol.BrandConfig
import io.composecast.protocol.ComponentDefinition
import io.composecast.protocol.ComponentJson
import io.composecast.protocol.ScreenDefinition
import io.composecast.protocol.ScreenJson
import io.composecast.server.sdk.CustomComponents
import io.composecast.server.store.ComponentStore
import io.composecast.server.store.MediaStore
import io.composecast.server.store.ScreenStore
import io.composecast.server.store.SettingsStore
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

internal const val MAX_SCREEN_NEW_IMAGES = 4
internal val NEW_IMAGE_PLACEHOLDER = Regex("""\{\{newImage\.([a-z0-9][a-z0-9_-]{0,63})\}\}""")

internal data class NewImageSpec(val key: String, val prompt: String)

internal data class ScreenProposal(
    val screen: ScreenDefinition?,
    val candidateJson: String?,
    val newComponents: List<ComponentDefinition>,
    val newImages: List<NewImageSpec>,
    val problems: List<String>,
    /** T-082: empty screens to create as navigate targets. */
    val newScreens: List<NewScreenSpec> = emptyList(),
)

internal fun validateScreenProposal(
    reply: String,
    root: JsonObject,
    screenId: String,
    existingComponents: Map<String, ComponentDefinition>,
    componentStore: ComponentStore?,
    canGenerateImages: Boolean,
    settings: SettingsStore,
    existingScreens: Set<String> = emptySet(),
): ScreenProposal {
    val generated = ComponentAiClient.extractJsonObject(reply)
        ?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
    val proposedTitle = generated?.get("title") as? JsonPrimitive
    val proposedComponents = generated?.get("components") as? JsonArray
    val (newDefinitions, componentProblems) = parseNewComponents(
        generated?.get("newComponents"),
        componentStore,
        settings,
    )
    val (newImages, imageProblems) = parseNewImages(generated?.get("newImages"), canGenerateImages)
    val (newScreens, screenProblems) = parseNewScreens(generated?.get("newScreens"), existingScreens)
    val candidate = if (proposedTitle?.isString == true && proposedComponents != null) {
        JsonObject(root + mapOf("title" to proposedTitle, "components" to proposedComponents))
    } else {
        null
    }
    val candidateJson = candidate?.toString()
    val declaredKeys = newImages.map { it.key }.toSet()
    val checkableJson = candidateJson?.let { json ->
        declaredKeys.fold(json) { acc, key -> acc.replace("{{newImage.$key}}", "/media/__pending_$key") }
    }
    val checked = checkableJson?.let { ScreenJson.check(it) }
    val next = checked?.screen
    val problems = buildList {
        addAll(componentProblems)
        addAll(imageProblems)
        addAll(screenProblems)
        addAll(
            unknownNavigationProblems(
                proposedComponents,
                root["components"],
                existingScreens + newScreens.map { it.id } + screenId,
            ),
        )
        if (next == null || next.id != screenId) {
            val probs = checked?.problems?.takeIf { it.isNotEmpty() }?.map(::readableProblem)
                ?: listOf("AI response must contain a JSON object with a string title and a components array.")
            addAll(probs)
        } else {
            val available = existingComponents + newDefinitions.associateBy { it.id }
            addAll(customUseProblems(next, available))
            NEW_IMAGE_PLACEHOLDER.findAll(candidateJson.orEmpty()).map { it.groupValues[1] }.distinct().forEach { key ->
                if (key !in declaredKeys) {
                    add("components: references {{newImage.$key}} which is not declared in newImages")
                }
            }
        }
    }
    return ScreenProposal(next, candidateJson, newDefinitions, newImages, problems, newScreens)
}

private val JSON_TOKEN_OFFSET = Regex("""^Unexpected JSON token at offset \d+:\s*""")

/**
 * A decoder message the model and the user can act on: kotlinx's offset counts in the server's merged
 * JSON (which neither saw) and its "JSON input" tail repeats that JSON, so both go; "at path" stays.
 */
internal fun readableProblem(problem: String): String = problem
    .substringBefore("\nJSON input:")
    .replace(JSON_TOKEN_OFFSET, "")
    .trim()
    .ifEmpty { problem }

internal fun parseNewImages(
    raw: kotlinx.serialization.json.JsonElement?,
    canGenerateImages: Boolean,
): Pair<List<NewImageSpec>, List<String>> {
    if (raw == null || raw is kotlinx.serialization.json.JsonNull) return emptyList<NewImageSpec>() to emptyList()
    val array = raw as? JsonArray
        ?: return emptyList<NewImageSpec>() to listOf("newImages: must be a JSON array")
    if (array.isEmpty()) return emptyList<NewImageSpec>() to emptyList()
    if (!canGenerateImages) {
        return emptyList<NewImageSpec>() to listOf("newImages: AI image generation is not configured")
    }
    if (array.size > MAX_SCREEN_NEW_IMAGES) {
        return emptyList<NewImageSpec>() to listOf("newImages: at most $MAX_SCREEN_NEW_IMAGES images per request")
    }
    val specs = mutableListOf<NewImageSpec>()
    val problems = mutableListOf<String>()
    val seen = mutableSetOf<String>()
    array.forEachIndexed { index, element ->
        val obj = element as? JsonObject
        if (obj == null) {
            problems += "newImages[$index]: must be a JSON object"
            return@forEachIndexed
        }
        val key = (obj["key"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim().orEmpty()
        val prompt = (obj["prompt"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim().orEmpty()
        when {
            !COMPONENT_ID.matches(key) ->
                problems += "newImages[$index]: key '$key' must match [a-z0-9][a-z0-9_-]{0,63}"
            !seen.add(key) -> problems += "newImages[$index]: duplicate key '$key'"
            prompt.isBlank() -> problems += "newImages[$index] ($key): prompt must not be blank"
            else -> specs += NewImageSpec(key, prompt)
        }
    }
    return specs to problems
}

internal fun generateScreenImages(
    specs: List<NewImageSpec>,
    config: ImageAiConfig,
    media: MediaStore,
    client: ImageAiClient,
): List<Pair<String, SavedGeneratedImage>> {
    val generated = mutableListOf<Pair<String, SavedGeneratedImage>>()
    try {
        for (spec in specs) {
            generated += spec.key to client.generateAndStore(config, media, spec.prompt)
        }
    } catch (e: Exception) {
        generated.forEach { (_, img) -> runCatching { media.delete(img.id) } }
        throw e
    }
    return generated
}

internal fun hasInvalidImage(messages: List<AiChatMessage>): Boolean = messages.any { m ->
    !m.imageBase64.isNullOrBlank() && (
        m.imageBase64.length > ComponentAiClient.MAX_IMAGE_BASE64_CHARS ||
            (m.imageMime != null && m.imageMime !in ComponentAiClient.ALLOWED_IMAGE_MIMES)
        )
}

internal fun publishNewComponents(
    definitions: List<ComponentDefinition>,
    publishing: ScreenPublishing,
    by: String,
): Pair<List<String>, String?> {
    val createdIds = mutableListOf<String>()
    for (definition in definitions) {
        try {
            publishing.publishComponent(definition.id, ComponentJson.encode(definition), by)
            createdIds += definition.id
        } catch (e: PublishException) {
            createdIds.forEach { runCatching { publishing.deleteComponent(it) } }
            return emptyList<String>() to
                "newComponents (${definition.id}): ${e.message ?: "Could not publish component."}"
        }
    }
    return createdIds to null
}

internal fun sameScreenConfiguration(expected: ScreenDefinition, previous: ScreenDefinition, screenId: String) =
    expected.id == screenId && previous.id == screenId &&
        expected.params == previous.params &&
        expected.data == previous.data &&
        expected.live == previous.live &&
        expected.lookups == previous.lookups &&
        expected.plurals == previous.plurals &&
        expected.values == previous.values &&
        expected.error == previous.error

internal fun parseNewComponents(
    raw: kotlinx.serialization.json.JsonElement?,
    componentStore: ComponentStore?,
    settings: SettingsStore,
): Pair<List<ComponentDefinition>, List<String>> {
    if (raw == null ||
        raw is kotlinx.serialization.json.JsonNull
    ) {
        return emptyList<ComponentDefinition>() to emptyList()
    }
    val array = raw as? JsonArray
        ?: return emptyList<ComponentDefinition>() to listOf("newComponents: must be a JSON array")
    if (array.isEmpty()) return emptyList<ComponentDefinition>() to emptyList()
    if (componentStore == null) {
        return emptyList<ComponentDefinition>() to listOf("newComponents: custom components are not enabled")
    }
    val definitions = mutableListOf<ComponentDefinition>()
    val problems = mutableListOf<String>()
    val seenIds = mutableSetOf<String>()
    array.forEachIndexed { index, element ->
        val obj = element as? JsonObject
        if (obj == null) {
            problems += "newComponents[$index]: must be a JSON object"
            return@forEachIndexed
        }
        val id = (obj["id"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim().orEmpty()
        if (!COMPONENT_ID.matches(id)) {
            problems += "newComponents[$index]: id '$id' must match [a-z0-9][a-z0-9_-]{0,63}"
            return@forEachIndexed
        }
        if (!seenIds.add(id)) {
            problems += "newComponents[$index]: duplicate component id '$id'"
            return@forEachIndexed
        }
        if (componentStore.get(id) != null) {
            problems += "newComponents[$index]: component '$id' already exists; reuse it or choose a new id"
            return@forEachIndexed
        }
        val checked = checkComponent(id, obj.toString(), settings)
        val definition = checked.definition
        if (definition == null || checked.problems.isNotEmpty()) {
            checked.problems.forEach { p -> problems += "newComponents[$index] ($id): $p" }
        } else {
            definitions += definition
        }
    }
    return definitions to problems
}

internal fun customUseProblems(screen: ScreenDefinition, available: Map<String, ComponentDefinition>): List<String> =
    buildList {
        CustomComponents.uses(screen).forEach { (path, use) ->
            val def = available[use.component]
            if (def == null) {
                add("$path: unknown custom component '${use.component}'")
                return@forEach
            }
            use.args.keys.filter { it !in def.params }.forEach { key ->
                add("$path: unknown arg '$key' for custom component '${use.component}'")
            }
            def.params.filterValues { it.default == null }.keys.filter { it !in use.args }.forEach { key ->
                add("$path: missing required arg '$key' for custom component '${use.component}'")
            }
        }
    }

internal fun usedCustomComponents(screens: ScreenStore): Set<String> = buildSet {
    screens.list().forEach { stored ->
        listOfNotNull(stored.liveJson, stored.draftJson).forEach { json ->
            ScreenJson.check(json).screen?.let { screen ->
                CustomComponents.uses(screen).forEach { (_, use) -> add(use.component) }
            }
        }
    }
}
