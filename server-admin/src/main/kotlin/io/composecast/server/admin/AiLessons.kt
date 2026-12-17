package io.composecast.server.admin

import io.composecast.server.store.AiLessonStore
import io.ktor.util.AttributeKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Lessons of the screen AI (T-080, ADR 0050): after the AI fixed one of its own refused answers it
 * writes one short rule; the person who chatted approves it (phone chat or Settings); approved
 * lessons go into every screen prompt. At most [MAX_AI_LESSONS] approved: approving one more
 * replaces the least used. When the refused answer followed our own rules (prompt and protocol
 * disagree) the AI also proposes a protocol change for the developers.
 *
 * Every lesson belongs to an error **signature** `<component type>.<field>` read from the
 * validator's path, so the server (not the model) decides that a lesson is about the protocol, which
 * lesson a turn concerned, and whether the error came back.
 */
internal const val MAX_AI_LESSONS = 20
internal const val MAX_LESSON_TEXT = 240
internal const val MAX_PROTOCOL_SUGGESTION = 400

internal val AiLessonStoreKey = AttributeKey<AiLessonStore>("composecast.aiLessons")

/** Where a validation problem points: component [type] (`custom` for custom components) and its [field]. */
internal data class ProblemSignature(val type: String, val field: String, val component: JsonObject) {
    override fun toString() = "$type.$field"
}

// kotlinx: "... at path: $.components[1].children[7].values"; ours: "components[0].children[1].args.bg: ..."
private val DECODER_PATH = Regex("""at path: \$\.(\S+)""")
private val OWN_PATH = Regex("""^((?:components|newComponents)(?:\[\d+]|\.[A-Za-z_$][\w$]*)*)\s*:""")
private val UNKNOWN_KEY = Regex("""unknown key '([^']+)'""")
private val SEGMENT = Regex("""([A-Za-z_$][\w$]*)(?:\[(\d+)])?""")

/**
 * The signatures of [problems] in [generated] (the model's own JSON object), distinct, in order.
 * Problems that point at no component (a missing title, broken JSON) have none.
 */
internal fun problemSignatures(problems: List<String>, generated: JsonObject?): List<ProblemSignature> {
    if (generated == null) return emptyList()
    return problems.mapNotNull { signatureOf(it, generated) }.distinctBy { it.toString() }
}

private fun signatureOf(problem: String, generated: JsonObject): ProblemSignature? {
    val path = DECODER_PATH.find(problem)?.groupValues?.get(1)
        ?: OWN_PATH.find(problem)?.groupValues?.get(1)
        ?: return null
    val segments = path.split('.').filter(String::isNotEmpty).mapNotNull { SEGMENT.matchEntire(it) }
    var node: JsonElement? = generated
    var component: JsonObject? = null
    var fieldIndex = -1
    segments.forEachIndexed { i, segment ->
        node = (node as? JsonObject)?.get(segment.groupValues[1])
        segment.groupValues[2].takeIf(String::isNotEmpty)?.let { node = (node as? JsonArray)?.getOrNull(it.toInt()) }
        val obj = node as? JsonObject
        if (obj?.get("type") is JsonPrimitive) {
            component = obj
            fieldIndex = i + 1
        }
    }
    val found = component ?: return null
    val type = (found["type"] as JsonPrimitive).content
    val names = segments.map { it.groupValues[1] }
    val field = when {
        fieldIndex < names.size && names[fieldIndex] == "modifier" && fieldIndex + 1 < names.size ->
            "modifier.${names[fieldIndex + 1]}"
        fieldIndex < names.size -> names[fieldIndex]
        else -> UNKNOWN_KEY.find(problem)?.groupValues?.get(1) ?: return null
    }
    return ProblemSignature(type, field, found)
}

/** The model's JSON object in [reply], or null. */
internal fun generatedObject(reply: String): JsonObject? = ComponentAiClient.extractJsonObject(reply)
    ?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() }

/** Whether [screen] (the model's JSON) uses a component of [type] anywhere. */
internal fun usesComponentType(screen: JsonElement?, type: String): Boolean = when (screen) {
    is JsonObject -> (screen["type"] as? JsonPrimitive)?.content == type ||
        screen.values.any { usesComponentType(it, type) }
    is JsonArray -> screen.any { usesComponentType(it, type) }
    else -> false
}

/** The prompt section with the approved lessons; empty without any. */
internal fun lessonsPromptSection(lessons: List<AiLessonStore.Lesson>): String {
    if (lessons.isEmpty()) return ""
    return "\n\nLessons learned on this server (approved by its editors; follow them):\n" +
        lessons.joinToString("\n") { "- ${it.text}" }
}

/**
 * Counts one turn for every approved lesson in its prompt that the turn concerned (its JSON uses the
 * lesson's component type): the error came back when [problems] have the lesson's signature.
 */
internal fun recordLessonUses(
    store: AiLessonStore,
    lessons: List<AiLessonStore.Lesson>,
    reply: String,
    problems: List<String>,
) {
    if (lessons.isEmpty()) return
    val generated = generatedObject(reply) ?: return
    val repeated = problemSignatures(problems, generated).map { it.toString() }.toSet()
    lessons.forEach { lesson ->
        val type = lesson.signature.substringBefore('.')
        if (usesComponentType(generated["components"], type)) {
            store.recordUse(lesson.id, repeated = lesson.signature in repeated)
        }
    }
}

/**
 * After the AI fixed its refused answer [failedReply] (with [problems]) by saving [fixedJson]: a
 * pending lesson for the first error signature without one (asking the model to word it); a known
 * one counts an occurrence, and a still pending one moves its card to this turn. Null when there
 * is nothing to approve; never throws (a lesson
 * is a by-product of a turn that already succeeded).
 */
internal suspend fun learnFromFix(
    store: AiLessonStore,
    aiClient: ComponentAiClient,
    config: AiConfig,
    designerPrompt: String,
    failedReply: String,
    problems: List<String>,
    fixedJson: String,
    screenId: String,
    turnId: Int,
    userId: Int,
): AiLessonStore.Lesson? = runCatching {
    val failed = generatedObject(failedReply) ?: return@runCatching null
    val found = problems.mapNotNull { p -> signatureOf(p, failed)?.let { it to p } }.distinctBy { it.first.toString() }
    val (known, unknown) = found.partition { store.find(it.first.toString()) != null }
    // Seen again: counted; still waiting for approval: its card moves here, where the person is now.
    val waiting = known.mapNotNull { (signature, _) ->
        store.find(signature.toString())?.also { store.countOccurrence(it.id) }?.takeIf { !it.approved }
    }.firstOrNull()?.also { store.moveTo(it.id, screenId, turnId, userId) }
    if (waiting != null) return@runCatching store.get(waiting.id) // one card per turn
    // One new lesson per fix (one card to approve): the first signature the model words well.
    val fixed = runCatching { Json.parseToJsonElement(fixedJson) }.getOrNull()
    unknown.firstNotNullOfOrNull { (signature, problem) ->
        val prompt = lessonPrompt(signature, problem, fixedComponent(fixed, signature.type), designerPrompt)
        val answer = withContext(Dispatchers.IO) {
            aiClient.chat(config, LESSON_SYSTEM_PROMPT, listOf(AiChatMessage("user", prompt)))
        }
        wordedLesson(answer, signature)?.let { (text, protocol) ->
            store.add(
                signature = signature.toString(),
                text = text,
                protocolSuggestion = protocol,
                problem = problem,
                screenId = screenId,
                turnId = turnId,
                userId = userId,
                maxPending = MAX_AI_LESSONS,
            )
        }
    }
}.getOrNull()

/** The model's lesson and protocol suggestion, trimmed; the text always names the component type. */
private fun wordedLesson(answer: String, signature: ProblemSignature): Pair<String, String?>? {
    val parsed = generatedObject(answer) ?: return null
    val text = (parsed["lesson"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
        ?.takeIf(String::isNotEmpty) ?: return null
    val protocol = (parsed["protocolChange"] as? JsonPrimitive)
        ?.takeIf { it !is JsonNull && it.isString }?.content?.trim()?.takeIf(String::isNotEmpty)
        ?.take(MAX_PROTOCOL_SUGGESTION)
    // The server's signature, not the model's wording, decides what a lesson is about.
    val worded = if (signature.type in text) text else "${signature.type}: $text"
    return worded.take(MAX_LESSON_TEXT) to protocol
}

private fun fixedComponent(screen: JsonElement?, type: String): JsonObject? = when (screen) {
    is JsonObject -> if ((screen["type"] as? JsonPrimitive)?.content == type) {
        screen
    } else {
        screen.values.firstNotNullOfOrNull { fixedComponent(it, type) }
    }
    is JsonArray -> screen.firstNotNullOfOrNull { fixedComponent(it, type) }
    else -> null
}

private fun lessonPrompt(
    signature: ProblemSignature,
    problem: String,
    fixed: JsonObject?,
    designerPrompt: String,
): String {
    // The designer's own rules about this component and field, so the model can tell a mistake from
    // a rule that contradicts the validator.
    val rules = designerPrompt.lines().filter { line ->
        line.contains("- ${signature.type}") || line.contains(" ${signature.type} ") ||
            line.contains("Numbers are JSON numbers") || line.contains("Colors in the screen")
    }.joinToString("\n").take(3000)
    return """
        Error signature: $signature
        Validator problem: $problem
        Refused component: ${signature.component.toString().take(1500)}
        Accepted component after the fix: ${fixed?.toString()?.take(1500) ?: "(not found)"}
        The designer's rules that mention it:
        $rules
    """.trimIndent()
}

private val LESSON_SYSTEM_PROMPT = """
    You keep short lessons for the compose-cast screen designer AI. It wrote a screen component that
    the server's validator refused, then fixed it. Write ONE rule, at most 200 characters, in English,
    imperative, that names the component type and field and says what to write, so the mistake never
    happens again. Generic advice ("follow the schema") is useless.
    If the refused form is what the designer's rules told it to write, or a natural form the protocol
    could simply accept (for example a JSON number where only a string is accepted), also propose a
    protocol change for the compose-cast developers in one sentence; otherwise null.
    Answer only with a JSON object: {"lesson": "...", "protocolChange": "..." or null}
""".trimIndent()
