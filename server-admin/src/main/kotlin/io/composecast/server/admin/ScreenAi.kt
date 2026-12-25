package io.composecast.server.admin

import io.composecast.protocol.ComponentDefinition
import io.composecast.server.sdk.CustomComponents
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Serializable
internal data class ScreenAiChatRequest(val expectedJson: String = "", val messages: List<AiChatMessage> = emptyList())

@Serializable
internal data class ScreenAiUndoRequest(
    val expectedJson: String,
    val previousJson: String,
    val previousWasDraft: Boolean,
    val createdComponents: List<String> = emptyList(),
    val createdImages: List<String> = emptyList(),
    /** T-082: empty screens this change created (id → their JSON), removed by undo while untouched. */
    val createdScreens: Map<String, String> = emptyMap(),
)

/** Builds a screen prompt without passing data-source URLs, headers, or other credentials to the model. */
internal object ScreenAi {
    fun systemPrompt(
        title: String,
        components: JsonArray,
        dataSourceNames: List<String>,
        parameterNames: List<String>,
        valueNames: List<String>,
        customComponents: Map<String, ComponentDefinition>,
        canCreateCustomComponents: Boolean,
        canGenerateImages: Boolean = false,
        canAskQuestions: Boolean = false,
        brandColorsJson: String,
        pluralNames: List<String> = emptyList(),
    ): String {
        val existingComponentsSummary = formatExistingComponents(customComponents)
        val newComponentsSection = if (canCreateCustomComponents) newComponentsGuide() else ""
        val newImagesSection = if (canGenerateImages) newImagesGuide() else ""
        val questionsSection = if (canAskQuestions) questionsGuide() else ""
        val extraFields = buildList {
            if (canCreateCustomComponents) add(""""newComponents":[...optional...]""")
            if (canGenerateImages) add(""""newImages":[...optional...]""")
        }
        val responseShape = if (extraFields.isEmpty()) {
            """{"title":"Screen title","components":[...]}"""
        } else {
            """{"title":"Screen title",${extraFields.joinToString(",")},"components":[...]}"""
        }
        val customIdRule = if (canCreateCustomComponents) {
            "Do not invent data source names, query parameters, or screen values. " +
                "For custom components, use only existing ids listed below or ids you define in \"newComponents\"."
        } else {
            "Do not invent data source names, query parameters, screen values, or custom component ids."
        }
        return """
        You are the compose-cast screen designer. The user describes a complete screen in plain language
        (and may attach an inspiration image).

        Return concise guidance in the user's language and ALWAYS include the complete result as one
        fenced JSON object with these fields:
        $responseShape
        You may add "suggestions": up to 3 short follow-up requests (each under 40 characters, in the
        user's language) the user could send next, e.g. ["Darker header","Add a search field"].
        Do not return an id, data, params, live settings, lookups, values, error state, or any other
        screen configuration. The server will preserve those fields unchanged and validate the merged screen.
        Keep the screen title relevant and create a useful, visually coherent component tree and layout.
        Prefer responsive column/row/card layouts, restrained spacing, readable text and the brand palette.
        $customIdRule

        Available data source names (their URLs, headers and credentials are intentionally hidden):
        ${dataSourceNames.ifEmpty { listOf("(none)") }.joinToString(", ")}
        Available query parameter names: ${parameterNames.ifEmpty { listOf("(none)") }.joinToString(", ")}
        Available screen value names: ${valueNames.ifEmpty { listOf("(none)") }.joinToString(", ")}
        Available plural words, for a noun after a bound number, e.g. "{{values.qty | round}} {{values.qty | plural:NAME}}":
        ${pluralNames.ifEmpty { listOf("(none)") }.joinToString(", ")}
        Available custom components (reuse these when suitable):
        $existingComponentsSummary

        Current app brand colors (prefer {{brand.<field>}} tokens so they adapt to Light/Dark, or their #hex values):
        $brandColorsJson

        Current editable screen content:
        ${buildJsonObject {
            put("title", title)
            put("components", components)
        }}

        ${schemaGuide()}
        $newComponentsSection
        $newImagesSection
        $questionsSection
        """.trimIndent()
    }

    private fun schemaGuide(): String = """
        Screen JSON uses a strict schema. Components have a "type" discriminator:
        - text: text, style (body|caption|h1|h2|h3), color, fontWeight, fontSize, textAlign, maxLines, overflow, marquee.
        - image: url, alt, contentScale (fit|crop|fillBounds|fillWidth|fillHeight|inside|none), alpha, aspectRatio.
        - icon: url, alt, size. divider: thickness, color. spacer: height.
        - model3d: a 3D model the user can turn with a finger; url of a .glb file (only one the user gave or the screen already has, never an invented one), alt, optional rotation (degrees, or "{{values.name}}" of a slider), dragToRotate (default true).
        - button: label, action object (navigate with screen/params, open_url with url, reload, track with event/params), variant (filled|outlined|text|expressive: a pill that morphs while pressed), icon.
        - card: children, spacing. column: children, horizontalAlignment, verticalArrangement, spacing, collapsible.
        - row: children, horizontalArrangement, verticalAlignment, spacing, collapsible.
        - box and fitBox: children, horizontalAlignment, verticalAlignment.
        - flow: children, horizontalAlignment, verticalAlignment, maxItemsInEachRow, maxLines.
        - grid: columns (1..12), children, spacing.
        - carousel: pages swiped sideways that snap into place, with dots below; children (each child is one page, or one repeat), optional pageFraction (0.7..1, default 1; 0.85 lets the next page peek in), spacing (dp, default 8), indicator (default true), color. A page cannot use showIf or visibility. Use a row with "scroll": "horizontal" for a free-scrolling list.
        - expandable: title, content, expanded.
        - tabs: tabs (2..8 objects of {label, children}), optional selected (0-based index), controls (screen value name).
        - switch and checkbox: label, optional checked (boolean), controls (screen value name), color.
        - radioGroup and segmented: options (2..8 strings), optional selected (0-based index), controls (screen value name), color.
        - repeat: items is a data source name or object of data-path arrays; optional "as", limit, template, empty.
        - gauge: value (a number or "{{binding}}") and optional min, max, label, color, trackColor, size, thickness, segments (2..24 splits the ring into steps, e.g. "3 of 5").
        - progress: a horizontal bar; value (as gauge) and optional min, max (default 0..100), color, trackColor, height, segments (as gauge). Use gauge for a ring.
        - chart: bar or area chart; kind (bar|area), values (comma-separated string like "120, 150, 180" or "{{binding}}"), optional labels (string array, at most 6 shown), min, max, color, height. Use sparkline for a line chart.
        - rating: star rating; value (number or binding, supports half stars like 4.5), optional max (1..10, default 5), size (dp, default 20), color, trackColor.
        - sparkline: values (comma-separated string like "3, 5, 2, 8" or "{{binding}}") and optional min, max, color, height, thickness.
        - kpi: value (a number, text like "1,284" or "{{binding}}"), label, caption, color. slider: controls (an existing screen value), step, color, trackColor.
        - buttonGroup: children (2..5 button components only), optional spacing (dp, default 8); the buttons share the width and the pressed one grows (use variant "expressive" for the Material 3 Expressive look).
        - stepper: minus and plus buttons around a number; controls (an existing screen value, not one a slider controls), optional step (default 1), text (replaces the number, e.g. "{{values.qty}} pcs"), color.
        - textField: editable text input (RC alpha25+); name (unique identifier on the screen), optional value, placeholder, keyboard (text/number/decimal/email/phone/uri/password), imeAction (done/search/go/send/next/default), multiLine, maxLength, filter (none/digits/decimal/alphanumeric), capitalization, autoCorrect. Reference the typed text in sibling text or submit action params with "{{inputs.<name>}}".
        - include: the components of another existing screen of the app, for a part that several screens share; screen (its id, never this screen itself), optional params (object of string values for that screen's params).
        - custom: component (an available or newly created custom component id), args (object of string values for its params).
        Containers use "children" arrays; nested component lists are allowed to depth 32.
        Every component, custom included, accepts an optional "modifier" object with exactly these fields:
        - padding: number (dp, all sides) or {"start","top","end","bottom"} numbers.
        - width, height: number (dp), "fill" or "wrap". minWidth, maxWidth, minHeight, maxHeight: numbers.
        - weight: number > 0, only on direct children of a row or column.
        - background: color. gradient: {"colors": [2..4 colors], "angle": 90, "kind": "linear"|"radial"}. cornerRadius: number. shape: "circle". border: {"width": number, "color": color}.
        - scroll: the STRING "vertical" or "horizontal" (never true/false), on containers only.
        - action: same action object as a button. semantics: {"description", "role", ...}.
        Alignments: start|center|end; arrangements also accept spaceBetween|spaceAround|spaceEvenly.
        Colors in the screen: #RRGGBB, #AARRGGBB, or {{brand.<field>}} (primaryColor, secondaryColor,
        backgroundColor, surfaceColor, textColor, outlineColor). Numbers are JSON numbers, not strings
        (except custom "args", whose values are always strings; {{brand.<field>}} works in args of color params only).

        Text and bindings: "{{...}}" is a data binding and is validated. Allowed roots are only
        {{source.path}} for the data sources listed above, {{params.name}} and {{values.name}}.
        Never invent placeholders such as {{user.name}} or {{product.price}} and
        never write template syntax for sample content: write realistic literal text instead
        (for example "Hello Anna!", "129,99 zł"). Don't put secrets in component fields.
        In repeat templates use the repeat alias and {{${'$'}index}}.

        Common mistakes to avoid: "scroll": true (use "vertical"/"horizontal"); "spacing" or "padding"
        as strings; "weight" on a component whose parent is not a row/column; a "spacer" with "width"
        (it only has "height"; use the parent's "spacing" for gaps); fields that are not listed above.
        Do not wrap a custom component in a box just to size it: put width/height/weight in its own
        modifier.
    """.trimIndent()

    private fun newImagesGuide(): String = """

        ### Generating bespoke images (`newImages`)
        An AI image generator is configured on this server. When the screen needs illustrations, hero banners,
        artwork, photos, or icons (and no data-source image URL fits), you may include an optional `"newImages"`
        array (at most 4 items) and reference them in `image` or `icon` components via `"{{newImage.<key>}}"`:
        ```json
        "newImages": [
          { "key": "hero", "prompt": "Warm minimalist vector illustration of a sunny skyline, clean composition" }
        ]
        ```
        Then use `"url": "{{newImage.hero}}"` in an `image` or `icon` component. Each `key` must match
        `[a-z0-9][a-z0-9_-]{0,63}` and be unique. The server generates each image, stores it locally, and
        replaces `"{{newImage.<key>}}"` with its `/media/<id>` URL before saving the draft.
        Omit `"newImages"` (or pass `[]`) when no generated images are needed.
    """.trimIndent()

    private fun newComponentsGuide(): String = """

        ### Creating new custom components (`newComponents`)
        First check the available custom components above: if one already fits, reuse it with
        `{"type":"custom","component":"<id>","args":{...}}` instead of creating a duplicate.
        When the screen benefits from bespoke visual blocks, illustrated/gradient cards, custom badges,
        icons, meters, or reusable widgets that built-in components cannot express cleanly (and no
        existing custom component fits), create them in the optional `"newComponents"` array and compose
        the screen from them using `{"type":"custom","component":"<new-id>","args":{...}}`.
        - Each item in `"newComponents"` must be a valid `ComponentDefinition` JSON object using the `design` format.
        - Choose a unique lowercase id matching `[a-z0-9][a-z0-9_-]{0,63}` not already in available custom components.
        - Set `"version": 1`, `"rcVersion": "${CustomComponents.RC_VERSION}"`, `"minApiLevel": 8`.
        - Every `{{params.NAME}}` used in `design` MUST be declared in that component's `params`.
        - Every `{"type":"custom","component":"...","args":{...}}` in `components` MUST pass all required params
          (and only declared param names) of that component.
        - Omit `"newComponents"` (or pass `[]`) when built-in and existing custom components are enough.

        Example item in `"newComponents"`:
        ```json
        {
          "id": "weather-hero",
          "title": "Weather Hero Card",
          "description": "Gradient card with city and temperature",
          "version": 1,
          "rcVersion": "${CustomComponents.RC_VERSION}",
          "minApiLevel": 8,
          "params": {
            "city": { "type": "text", "default": "Warsaw" },
            "temp": { "type": "text", "default": "21°" }
          },
          "design": {
            "width": 360,
            "height": 140,
            "elements": [
              { "id": "bg", "type": "rect", "x": 0, "y": 0, "w": 360, "h": 140, "anchor": "stretch", "fill": "{{brand.primaryColor}}", "fill2": "{{brand.secondaryColor}}", "gradientAngle": 135, "radius": 16 },
              { "id": "city", "type": "text", "x": 20, "y": 24, "w": 220, "h": 28, "anchor": "stretch", "text": "{{params.city}}", "fontSize": 18, "bold": true, "fill": "#FFFFFF" },
              { "id": "temp", "type": "text", "x": 20, "y": 60, "w": 220, "h": 56, "anchor": "stretch", "text": "{{params.temp}}", "fontSize": 44, "bold": true, "fill": "#FFFFFF" }
            ]
          }
        }
        ```

        ${ComponentAiClient.DESIGN_SCHEMA_GUIDE}
    """.trimIndent()

    private fun questionsGuide(): String = """
        Clarifying questions (optional):
        If the user's request is too vague and 1–3 quick choices would avoid guessing, you MAY reply
        with short prose plus a fenced JSON object with "questions" INSTEAD of "title"/"components":
        {"questions":[{"id":"layout","label":"Layout style","options":["Cards","Compact list"],"multiple":false},{"id":"notes","label":"Key details","kind":"text"}]}
        Rules: at most $MAX_QUESTIONS questions; each "id" matches [a-z0-9_-]; each "label" is short
        and in the user's language; choice questions have 2–$MAX_QUESTION_OPTIONS short "options"
        (optional "multiple": true); free-text questions use "kind": "text". Ask only when genuinely
        needed — once the user answers, return the complete screen JSON.
    """.trimIndent()

    private fun formatExistingComponents(customComponents: Map<String, ComponentDefinition>): String {
        if (customComponents.isEmpty()) return "(none)"
        return customComponents.toSortedMap().values.joinToString("\n") { def ->
            val params = if (def.params.isEmpty()) {
                "no params"
            } else {
                def.params.toSortedMap().entries.joinToString(", ") { (name, spec) ->
                    val req = if (spec.default == null) "required" else "default=${spec.default}"
                    "$name:${spec.type.name.lowercase()}($req)"
                }
            }
            val desc = def.description.takeIf { it.isNotBlank() }?.let { " — $it" }.orEmpty()
            "- ${def.id} (\"${def.title}\"$desc): $params"
        }
    }
}

/** At most this many suggestion chips per turn (T-079). */
internal const val MAX_SUGGESTIONS = 3
private const val MAX_SUGGESTION_LENGTH = 60

/** Limits for clarifying questions rendered as A2UI `ChoicePicker` / `TextField` (T-079). */
internal const val MAX_QUESTIONS = 3
internal const val MAX_QUESTION_OPTIONS = 10 // T-082: the screens to navigate to + "New empty screen"
private const val MAX_QUESTION_LABEL = 80
private const val MAX_QUESTION_OPTION_LENGTH = 40
private val QUESTION_ID = Regex("^[a-z0-9][a-z0-9_-]{0,31}$")

/** One clarifying question the phone authoring AI can ask via A2UI (`ChoicePicker` or `TextField`). */
internal data class ClarifyingQuestion(
    val id: String,
    val label: String,
    val options: List<String> = emptyList(),
    val multiple: Boolean = false,
) {
    val isChoice: Boolean get() = options.isNotEmpty()
}

/**
 * Clarifying questions from a screen AI reply (T-079): returned only when the reply's fenced JSON
 * carries `"questions"` and no `"components"` array. Malformed entries are dropped.
 */
internal fun clarifyingQuestions(reply: String): List<ClarifyingQuestion> {
    val json = ComponentAiClient.extractJsonObject(reply) ?: return emptyList()
    val obj = runCatching { Json.parseToJsonElement(json) }.getOrNull() as? JsonObject ?: return emptyList()
    if (obj["components"] != null) return emptyList()
    val list = obj["questions"] as? JsonArray ?: return emptyList()
    val seenIds = mutableSetOf<String>()
    return list.mapNotNull { item ->
        val q = item as? JsonObject ?: return@mapNotNull null
        val id = (q["id"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim().orEmpty()
        val label = (q["label"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim().orEmpty()
        if (!QUESTION_ID.matches(id) || label.isEmpty() || label.length > MAX_QUESTION_LABEL) return@mapNotNull null
        if (!seenIds.add(id)) return@mapNotNull null
        val options = (q["options"] as? JsonArray)?.mapNotNull { opt ->
            (opt as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
                ?.takeIf { it.isNotEmpty() && it.length <= MAX_QUESTION_OPTION_LENGTH }
        }?.distinct()?.take(MAX_QUESTION_OPTIONS).orEmpty()
        val multiple = (q["multiple"] as? JsonPrimitive)?.takeIf { !it.isString }?.content == "true"
        val kind = (q["kind"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
        when {
            options.size >= 2 -> ClarifyingQuestion(id = id, label = label, options = options, multiple = multiple)
            kind == "text" -> ClarifyingQuestion(id = id, label = label)
            else -> null
        }
    }.take(MAX_QUESTIONS)
}

/**
 * The optional `suggestions` of a screen AI reply (T-079): trimmed, non-blank, short, distinct,
 * at most [MAX_SUGGESTIONS]. Anything else in the reply is ignored; a malformed list is empty.
 */
internal fun screenSuggestions(reply: String): List<String> {
    val json = ComponentAiClient.extractJsonObject(reply) ?: return emptyList()
    val obj = runCatching { Json.parseToJsonElement(json) }.getOrNull() as? JsonObject ?: return emptyList()
    val list = obj["suggestions"] as? JsonArray ?: return emptyList()
    return list.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.trim() }
        .filter { it.isNotEmpty() && it.length <= MAX_SUGGESTION_LENGTH }
        .distinct()
        .take(MAX_SUGGESTIONS)
}
