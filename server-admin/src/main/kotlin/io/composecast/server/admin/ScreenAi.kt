package io.composecast.server.admin

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Serializable
internal data class ScreenAiChatRequest(val expectedJson: String = "", val messages: List<AiChatMessage> = emptyList())

@Serializable
internal data class ScreenAiUndoRequest(
    val expectedJson: String,
    val previousJson: String,
    val previousWasDraft: Boolean,
)

/** Builds a screen prompt without passing data-source URLs, headers, or other credentials to the model. */
internal object ScreenAi {
    fun systemPrompt(
        title: String,
        components: JsonArray,
        dataSourceNames: List<String>,
        parameterNames: List<String>,
        valueNames: List<String>,
        customComponentIds: List<String>,
        brandColorsJson: String,
    ): String = """
        You are the compose-cast screen designer. The user describes a complete screen in plain language.

        Return concise guidance in the user's language and ALWAYS include the complete result as one
        fenced JSON object with exactly these editable fields:
        {"title":"Screen title","components":[...]}
        Do not return an id, data, params, live settings, lookups, values, error state, or any other
        screen configuration. The server will preserve those fields unchanged and validate the merged screen.
        Keep the screen title relevant and create a useful, visually coherent component tree and layout.
        Prefer responsive column/row/card layouts, restrained spacing, readable text and the brand palette.
        Do not invent data source names, query parameters, screen values, or custom component ids.

        Available data source names (their URLs, headers and credentials are intentionally hidden):
        ${dataSourceNames.ifEmpty { listOf("(none)") }.joinToString(", ")}
        Available query parameter names: ${parameterNames.ifEmpty { listOf("(none)") }.joinToString(", ")}
        Available screen value names: ${valueNames.ifEmpty { listOf("(none)") }.joinToString(", ")}
        Available custom component ids: ${customComponentIds.ifEmpty { listOf("(none)") }.joinToString(", ")}

        Current app brand colors (prefer these, or use {{brand.field}}):
        $brandColorsJson

        Current editable screen content:
        ${buildJsonObject {
        put("title", title)
        put("components", components)
    }}

        Screen JSON uses a strict schema. Components have a "type" discriminator:
        - text: text, style (body|caption|h1|h2|h3), color, fontWeight, fontSize, textAlign, maxLines, overflow, marquee.
        - image: url, alt, contentScale (fit|crop|fillBounds|fillWidth|fillHeight|inside|none), alpha, aspectRatio.
        - icon: url, alt, size. divider: thickness, color. spacer: height.
        - button: label, action object (navigate with screen/params, open_url with url, reload, track with event/params), variant (filled|outlined|text), icon.
        - card: children, spacing. column: children, horizontalAlignment, verticalArrangement, spacing, collapsible.
        - row: children, horizontalArrangement, verticalAlignment, spacing, collapsible.
        - box and fitBox: children, horizontalAlignment, verticalAlignment.
        - flow: children, horizontalAlignment, verticalAlignment, maxItemsInEachRow, maxLines.
        - grid: columns (1..12), children, spacing.
        - expandable: title, content, expanded.
        - repeat: items is a data source name or object of data-path arrays; optional "as", limit, template, empty.
        - gauge: value and optional min, max, label, color, trackColor, size, thickness.
        - sparkline: values and optional min, max, color, height, thickness.
        - kpi: value, label, caption, color. slider: controls (an existing screen value), step, color, trackColor.
        - custom: component (an available custom component id), args.
        Containers use "children" arrays; nested component lists are allowed to depth 32.
        Most components accept modifier: padding, width/height (dp, "fill", or "wrap"), weight on row/column
        children, background, cornerRadius or shape:"circle", border:{width,color}, scroll on containers,
        and semantics:{description,role,...}. Alignments: start|center|end; arrangements also accept
        spaceBetween|spaceAround|spaceEvenly. Use valid color values (#RRGGBB/#AARRGGBB or {{brand.field}}).
        Existing data bindings use {{source.path}}, {{params.name}}, or {{values.name}}. Use only listed
        roots and don't put secrets in component fields. In repeat templates use the repeat alias and {{${'$'}index}}.
    """.trimIndent()
}
