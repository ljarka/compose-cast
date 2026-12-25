package io.composecast.server.admin

/**
 * Converts [FormSchema.Field]s into a flat list of template rows for `admin/_form.ftl`.
 *
 * For components with a `modifier` group, the technical `Modifier` accordion is flattened into
 * functional top-level sections (Size & Constraints, Spacing & Padding, Appearance, Behavior &
 * Interaction, Visibility & Animation, Semantics), with rarely-used sizing constraints tucked under
 * an "Advanced sizing" progressive-disclosure sub-group. Every input keeps its original `modifier.*`
 * field name so [FormSchema.parse] and HTMX panel updates remain lossless and unchanged.
 */
internal fun formRows(
    fields: List<FormSchema.Field>,
    value: (String) -> String?,
    screenValues: List<String> = emptyList(),
    visibilityIds: List<String> = emptyList(),
    placeholders: Map<String, String> = emptyMap(),
): List<Map<String, Any>> {
    val ctx = RowContext(value, screenValues, visibilityIds, placeholders)
    val modifier = fields.firstOrNull { it.key == "modifier" && it.kind is FormSchema.Kind.Group }
    if (modifier == null) {
        return buildList { fields.forEach { emitField(it, ctx) } }
    }
    val modFields = (modifier.kind as FormSchema.Kind.Group).fields
    val hasCollapsible = fields.any { it.key == "collapsible" }
    val collapsePriority = modFields.firstOrNull { it.key == "collapsePriority" }
    val topLevel = buildList {
        for (field in fields) {
            if (field === modifier) continue
            if (field.key == "collapsible" && collapsePriority != null) {
                add(collapsePriority)
            }
            add(field)
        }
    }

    return buildList {
        emitTopLevelFields(topLevel, ctx)
        emitModifierSections(modFields, hasCollapsible, ctx)
    }
}

private fun MutableList<Map<String, Any>>.emitTopLevelFields(fields: List<FormSchema.Field>, ctx: RowContext) {
    var i = 0
    while (i < fields.size) {
        if (!isCompactField(fields[i])) {
            emitField(fields[i], ctx)
            i++
            continue
        }
        val start = i
        while (i < fields.size && isCompactField(fields[i])) i++
        if (i - start >= 2) {
            add(mapOf("input" to "row-start"))
            for (j in start until i) emitField(fields[j], ctx)
            add(mapOf("input" to "row-end"))
        } else {
            emitField(fields[start], ctx)
        }
    }
}

private fun isCompactField(field: FormSchema.Field): Boolean = when (field.kind) {
    is FormSchema.Kind.Choice,
    is FormSchema.Kind.Number,
    FormSchema.Kind.Dimension,
    FormSchema.Kind.Color,
    -> true
    FormSchema.Kind.Text ->
        field.input == "color" || field.key.contains("color", ignoreCase = true) || field.key == "background"
    else -> false
}

private class RowContext(
    val value: (String) -> String?,
    val screenValues: List<String>,
    val visibilityIds: List<String>,
    val placeholders: Map<String, String>,
)

private val PRIMARY_SIZE_KEYS = listOf("width", "height", "weight")
private val ADVANCED_SIZE_KEYS = listOf("minWidth", "maxWidth", "minHeight", "maxHeight", "fillFraction")
private val APPEARANCE_KEYS = listOf("background", "cornerRadius", "shape")
private val INTERACTION_KEYS =
    listOf("scroll", "action", "longPressAction", "doubleTapAction", "haptic", "sound", "particles", "ripple")
private val EFFECT_KEYS = listOf("alpha", "rotation", "scale", "zIndex")

private fun MutableList<Map<String, Any>>.emitModifierSections(
    modFields: List<FormSchema.Field>,
    hasCollapsible: Boolean,
    ctx: RowContext,
) {
    val byKey = modFields.associateBy { it.key }
    val consumed = mutableSetOf<String>()
    if (hasCollapsible) consumed += "collapsePriority"

    // 1. Size & Constraints (+ progressive-disclosure "Advanced sizing")
    emitSizeSection(byKey, hasCollapsible, consumed, ctx)

    // 2. Spacing & Padding (2x2 grid directly, no double-nesting)
    (byKey["padding"]?.kind as? FormSchema.Kind.Group)?.let { pad ->
        consumed += "padding"
        emitGroupStart(
            path = "modifier.padding",
            label = "Spacing & Padding",
            help = FIELD_HELP["padding"].orEmpty(),
            open = FormSchema.filledIn(pad.fields, ctx.value),
            grid = "grid-2",
        )
        pad.fields.forEach { emitField(it, ctx) }
        add(mapOf("input" to "end"))
    }

    // 3. Appearance (Background, Corner radius, Shape, Border width/color, Gradient)
    val appearance = APPEARANCE_KEYS.mapNotNull { byKey[it] }
    val borderFields = (byKey["border"]?.kind as? FormSchema.Kind.Group)?.fields.orEmpty().map { f ->
        f.copy(label = "Border ${f.label.lowercase()}")
    }
    val gradientFields = (byKey["gradient"]?.kind as? FormSchema.Kind.Group)?.fields.orEmpty().map { f ->
        f.copy(label = "Gradient ${f.label.lowercase()}")
    }
    consumed += appearance.map { it.key }
    if (borderFields.isNotEmpty()) consumed += "border"
    if (gradientFields.isNotEmpty()) consumed += "gradient"
    val allAppearance = appearance + borderFields + gradientFields
    if (allAppearance.isNotEmpty()) {
        emitGroupStart(
            path = "modifier.appearance",
            label = "Appearance",
            open = FormSchema.filledIn(allAppearance, ctx.value),
        )
        allAppearance.forEach { emitField(it, ctx) }
        add(mapOf("input" to "end"))
    }

    // 4. Behavior & Interaction (Scroll, inline Action / gesture variants, haptic, ripple)
    val interaction = INTERACTION_KEYS.mapNotNull { byKey[it] }
    consumed += interaction.map { it.key }
    if (interaction.isNotEmpty()) {
        emitGroupStart(
            path = "modifier.interaction",
            label = "Behavior & Interaction",
            open = FormSchema.filledIn(interaction, ctx.value),
        )
        for (field in interaction) {
            if (field.kind is FormSchema.Kind.Variant) {
                emitInlineVariant(field, field.kind, ctx)
            } else {
                emitField(field, ctx)
            }
        }
        add(mapOf("input" to "end"))
    }

    // 4b. Visual effects (alpha, rotation, scale, zIndex, translate, offset — T-019; tilt — T-107)
    emitEffectsSection(byKey, consumed, ctx)

    // 5. Visibility & Animation
    (byKey["visibility"]?.kind as? FormSchema.Kind.Group)?.let { vis ->
        consumed += "visibility"
        emitGroupStart(
            path = "modifier.visibility",
            label = "Visibility & Animation",
            help = FIELD_HELP["visibility"].orEmpty(),
            open = FormSchema.filledIn(vis.fields, ctx.value),
        )
        vis.fields.forEach { emitField(it, ctx) }
        add(mapOf("input" to "end"))
    }

    // 5b. Conditional display (showIf, T-020)
    (byKey["showIf"]?.kind as? FormSchema.Kind.Group)?.let { cond ->
        consumed += "showIf"
        emitGroupStart(
            path = "modifier.showIf",
            label = "Conditional display",
            help = FIELD_HELP["showIf"].orEmpty(),
            grid = "grid-2",
            open = FormSchema.filledIn(cond.fields, ctx.value),
        )
        cond.fields.forEach { emitField(it, ctx) }
        add(mapOf("input" to "end"))
    }

    // 6. Semantics
    (byKey["semantics"]?.kind as? FormSchema.Kind.Group)?.let { sem ->
        consumed += "semantics"
        emitGroupStart(
            path = "modifier.semantics",
            label = "Semantics",
            open = FormSchema.filledIn(sem.fields, ctx.value),
        )
        sem.fields.forEach { emitField(it, ctx) }
        add(mapOf("input" to "end"))
    }

    // Fallback: any future Modifier field appears automatically (ADR 0028).
    val remaining = modFields.filter { it.key !in consumed }
    if (remaining.isNotEmpty()) {
        emitGroupStart("modifier.other", "Other modifier", open = FormSchema.filledIn(remaining, ctx.value))
        remaining.forEach { emitField(it, ctx) }
        add(mapOf("input" to "end"))
    }
}

/** Effects (T-019): alpha, rotation, scale, zIndex, then translate and offset x/y and the tilt (T-107), one grid. */
private fun MutableList<Map<String, Any>>.emitEffectsSection(
    byKey: Map<String, FormSchema.Field>,
    consumed: MutableSet<String>,
    ctx: RowContext,
) {
    val scalarEffects = EFFECT_KEYS.mapNotNull { byKey[it] }
    val translateFields = (byKey["translate"]?.kind as? FormSchema.Kind.Group)?.fields.orEmpty().map { f ->
        f.copy(label = "Translate ${f.label.lowercase()}")
    }
    val offsetFields = (byKey["offset"]?.kind as? FormSchema.Kind.Group)?.fields.orEmpty().map { f ->
        f.copy(label = "Offset ${f.label.lowercase()}")
    }
    val tiltFields = (byKey["tilt"]?.kind as? FormSchema.Kind.Group)?.fields.orEmpty().map { f ->
        f.copy(label = "Tilt ${f.label.lowercase()}", help = FIELD_HELP["tilt.${f.key.substringAfterLast('.')}"])
    }
    consumed += scalarEffects.map { it.key }
    if (translateFields.isNotEmpty()) consumed += "translate"
    if (offsetFields.isNotEmpty()) consumed += "offset"
    if (tiltFields.isNotEmpty()) consumed += "tilt"
    val allEffects = scalarEffects + translateFields + offsetFields + tiltFields
    if (allEffects.isNotEmpty()) {
        emitGroupStart(
            path = "modifier.effects",
            label = "Effects",
            grid = "grid-2",
            open = FormSchema.filledIn(allEffects, ctx.value),
        )
        allEffects.forEach { emitField(it, ctx) }
        add(mapOf("input" to "end"))
    }
}

private fun MutableList<Map<String, Any>>.emitSizeSection(
    byKey: Map<String, FormSchema.Field>,
    hasCollapsible: Boolean,
    consumed: MutableSet<String>,
    ctx: RowContext,
) {
    val primarySize = PRIMARY_SIZE_KEYS.mapNotNull { byKey[it] }
    val advancedSizeKeys = if (hasCollapsible) ADVANCED_SIZE_KEYS else ADVANCED_SIZE_KEYS + "collapsePriority"
    val advancedSize = advancedSizeKeys.mapNotNull { byKey[it] }
    consumed += primarySize.map { it.key } + advancedSize.map { it.key }
    if (primarySize.isEmpty() && advancedSize.isEmpty()) return
    val advancedOpen = FormSchema.filledIn(advancedSize, ctx.value)
    val sizeOpen = FormSchema.filledIn(primarySize, ctx.value) || advancedOpen
    emitGroupStart("modifier.size", "Size & Constraints", open = sizeOpen)
    primarySize.forEach { emitField(it, ctx) }
    if (advancedSize.isNotEmpty()) {
        emitGroupStart(
            path = "modifier.size.advanced",
            label = "Advanced sizing",
            help = "min/max bounds & fill fraction",
            open = advancedOpen,
            sub = true,
            grid = "grid-2",
        )
        advancedSize.forEach { emitField(it, ctx) }
        add(mapOf("input" to "end"))
    }
    add(mapOf("input" to "end"))
}

private fun MutableList<Map<String, Any>>.emitGroupStart(
    path: String,
    label: String,
    help: String = "",
    open: Boolean = false,
    sub: Boolean = false,
    grid: String = "",
) {
    add(
        mapOf(
            "path" to path,
            "label" to label,
            "help" to help,
            "optional" to true,
            "input" to "group",
            "open" to open,
            "sub" to sub,
            "grid" to grid,
        ),
    )
}

private fun MutableList<Map<String, Any>>.emitInlineVariant(
    field: FormSchema.Field,
    kind: FormSchema.Kind.Variant,
    ctx: RowContext,
) {
    val type = ctx.value("${field.path}.type").orEmpty()
    add(
        mapOf(
            "path" to field.path,
            "label" to field.label,
            "help" to (field.help ?: FIELD_HELP[field.key] ?: ""),
            "optional" to field.optional,
            "input" to "inline-variant",
            "value" to type,
            "options" to kind.variants.keys.toList(),
        ),
    )
    kind.variants[type]?.forEach { emitField(it, ctx) }
}

private fun MutableList<Map<String, Any>>.emitField(field: FormSchema.Field, ctx: RowContext) {
    val base = mapOf(
        "path" to field.path,
        "label" to field.label,
        "help" to (field.help ?: FIELD_HELP[field.key] ?: ""),
        "optional" to field.optional,
    )
    when (val kind = field.kind) {
        is FormSchema.Kind.Group -> {
            add(
                base + mapOf(
                    "input" to "group",
                    "open" to FormSchema.filledIn(kind.fields, ctx.value),
                    "sub" to false,
                    "grid" to "",
                ),
            )
            kind.fields.forEach { emitField(it, ctx) }
            add(mapOf("input" to "end"))
        }
        is FormSchema.Kind.Variant -> {
            val type = ctx.value("${field.path}.type").orEmpty()
            add(
                base + mapOf(
                    "input" to "variant",
                    "value" to type,
                    "options" to kind.variants.keys.toList(),
                    "open" to (type.isNotEmpty() || !field.optional),
                ),
            )
            kind.variants[type]?.forEach { emitField(it, ctx) }
            add(mapOf("input" to "end"))
        }
        else -> {
            val current = ctx.value(field.path).orEmpty()
            val dynamicChoices = when {
                field.path == "controls" && ctx.screenValues.isNotEmpty() -> ctx.screenValues
                field.key == "target" && ctx.visibilityIds.isNotEmpty() -> ctx.visibilityIds
                else -> null
            }?.let { choices ->
                if (current.isNotEmpty() && current !in choices) listOf(current) + choices else choices
            }
            add(
                base + mapOf(
                    "input" to when {
                        dynamicChoices != null -> "choice"
                        // A repeat's Items: a path picked from the data's lists (a zip object stays JSON).
                        field.path == "items" && kind == FormSchema.Kind.JsonValue &&
                            !current.trimStart().startsWith("{") -> "path-list"
                        field.input != null -> field.input
                        kind == FormSchema.Kind.Color -> "color"
                        kind == FormSchema.Kind.Text -> if (field.key.contains("color", ignoreCase = true) ||
                            field.key == "background"
                        ) {
                            "color"
                        } else {
                            "text"
                        }
                        kind is FormSchema.Kind.Number -> "number"
                        kind == FormSchema.Kind.Toggle -> "toggle"
                        kind is FormSchema.Kind.Choice -> "choice"
                        kind == FormSchema.Kind.Dimension -> "dimension"
                        else -> "json"
                    },
                    "value" to current,
                    "placeholder" to (ctx.placeholders[field.path] ?: ""),
                    "lines" to current.lines().size.coerceIn(2, 12),
                    "options" to (
                        dynamicChoices ?: (kind as? FormSchema.Kind.Choice)?.options ?: emptyList<String>()
                        ),
                    "step" to if ((kind as? FormSchema.Kind.Number)?.integer == false) "any" else "1",
                ),
            )
        }
    }
}
