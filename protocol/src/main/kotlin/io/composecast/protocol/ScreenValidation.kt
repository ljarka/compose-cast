package io.composecast.protocol

// Validation of a ScreenDefinition — the only validation of screen content (DSL, JSON loader,
// admin panel). Entry points are the ScreenDefinition members problems(), contentProblems(),
// warnings() and validate(); every message starts with a JSON-like path.

/** Structural problems (no template checks): id, values, components and error components. */
internal fun ScreenDefinition.screenContentProblems(): List<String> = buildList {
    if (id.isBlank()) add("id: must not be blank")
    toolbar?.let { addAll(it.problems(::actionProblem)) }
    padding?.let { p ->
        if (listOf(p.start, p.top, p.end, p.bottom).any { it < 0 }) add("padding: must be >= 0, was $p")
    }
    live?.let {
        if (it.everyMs !in Live.MIN_EVERY_MS..Live.MAX_EVERY_MS) {
            add("live.everyMs: must be ${Live.MIN_EVERY_MS}..${Live.MAX_EVERY_MS}, was ${it.everyMs}")
        }
    }
    values.forEach { (key, spec) ->
        val at = "values.$key"
        if (!spec.min.isFinite() || !spec.max.isFinite() || !(spec.max > spec.min)) {
            add("$at.max: must be greater than min (${spec.min}), was ${spec.max}")
        }
        if (!Template.hasBindings(spec.default) && NumberList.single(spec.default) == null) {
            add("$at.default: expected a number or a {{binding}}, was '${spec.default}'")
        }
        spec.animate?.let { anim ->
            if (anim.durationMs !in ValueAnimation.MIN_DURATION_MS..ValueAnimation.MAX_DURATION_MS) {
                add(
                    "$at.animate.durationMs: must be " +
                        "${ValueAnimation.MIN_DURATION_MS}..${ValueAnimation.MAX_DURATION_MS}, was ${anim.durationMs}",
                )
            }
        }
    }
    host.forEach { (key, spec) ->
        val at = "host.$key"
        if (!BINDING_NAME.matches(key)) add("$at: invalid host name '$key' (letters, digits, _ and -)")
        if (key in Roots.RESERVED) add("$at: '$key' is reserved")
        if (!Template.hasBindings(spec.default)) {
            when (spec.type) {
                HostType.Float ->
                    if (spec.default.toFloatOrNull() == null) {
                        add("$at.default: expected a number or a {{binding}}, was '${spec.default}'")
                    }
                HostType.Text, HostType.List -> Unit
            }
        }
        if (spec.type == HostType.List) {
            addAll(hostListProblems(key, spec, at))
        } else if (spec.fields.isNotEmpty() || spec.size != 0) {
            add("$at: fields and size are only for \"type\": \"list\"")
        }
    }
    val expandedHost = HostLists.expand(host)
    host.forEach { (key, spec) ->
        if (spec.type != HostType.List) {
            val owner = host.entries.firstOrNull { (list, s) ->
                s.type == HostType.List && key != list && HostLists.expand(mapOf(list to s)).containsKey(key)
            }
            owner?.let { add("host.$key: clashes with a variable of the host list '${it.key}'") }
        }
    }
    addAll(showIfHostProblems(components, "components", expandedHost))
    val slidersByValue = mutableSetOf<String>()
    val visibilityIds = collectVisibilityIds(components)
    addAll(
        componentProblems(
            components,
            "components",
            values = values,
            slidersByValue = slidersByValue,
            visibilityIds = visibilityIds,
        ),
    )
    addAll(
        componentProblems(
            error,
            "error",
            values = emptyMap(),
            slidersByValue = mutableSetOf(),
            visibilityIds = collectVisibilityIds(error),
        ),
    )
    addAll(nestedLayerProblems(components, "components"))
    addAll(nestedLayerProblems(error, "error"))
    addAll(duplicateInputProblems(components, "components"))
    addAll(duplicateInputProblems(error, "error"))
}

private fun collectVisibilityIds(components: List<Component>): Set<String> = buildSet {
    fun walk(list: List<Component>) {
        for (c in list) {
            c.modifier.visibility?.id?.takeIf { it.isNotBlank() }?.let(::add)
            c.childLists().forEach { (_, children) -> walk(children) }
        }
    }
    walk(components)
}

/** Non-fatal accessibility/authoring warnings (T-016). */
internal fun ScreenDefinition.screenWarnings(): List<String> =
    componentWarnings(components, "components", collectVisibilityIds(components)) +
        componentWarnings(error, "error", collectVisibilityIds(error))

private fun componentWarnings(list: List<Component>, path: String, visibilityIds: Set<String>): List<String> =
    buildList {
        list.forEachIndexed { i, component ->
            val at = "$path[$i]"
            val alt = when (component) {
                is Component.Image -> component.alt
                is Component.Icon -> component.alt
                is Component.Model3d -> component.alt
                else -> null
            }
            if (alt?.isBlank() == true &&
                component.modifier.hasGestureAction &&
                component.modifier.semantics?.hidden != true &&
                component.modifier.semantics?.description.isNullOrBlank()
            ) {
                val what = if (component is Component.Model3d) "3D model" else "image/icon"
                add("$at: clickable $what has no alt or semantics.description")
            }
            fun checkTarget(action: Action?, field: String) {
                val target = when (action) {
                    is Action.Toggle -> action.target
                    is Action.Show -> action.target
                    is Action.Hide -> action.target
                    else -> null
                } ?: return
                if (target.isNotBlank() && !Template.hasBindings(target) && target !in visibilityIds) {
                    add("$at.$field: unknown visibility target '$target' (set modifier.visibility.id on a component)")
                }
            }
            if (component is Component.Button) checkTarget(component.action, "action")
            checkTarget(component.modifier.action, "modifier.action")
            checkTarget(component.modifier.longPressAction, "modifier.longPressAction")
            checkTarget(component.modifier.doubleTapAction, "modifier.doubleTapAction")
            component.childLists().forEach { (field, children) ->
                addAll(componentWarnings(children, "$at.$field", visibilityIds))
            }
        }
    }

/** Where a component list sits: decides whether `weight` is allowed. */
private enum class Parent { Screen, Column, Row, Other }

private fun componentProblems(
    list: List<Component>,
    path: String,
    parent: Parent = Parent.Screen,
    depth: Int = 1,
    values: Map<String, ScreenValue> = emptyMap(),
    slidersByValue: MutableSet<String> = mutableSetOf(),
    visibilityIds: Set<String> = emptySet(),
): List<String> = buildList {
    if (depth > MAX_DEPTH) {
        add("$path: nested deeper than $MAX_DEPTH levels")
        return@buildList
    }
    list.forEachIndexed { i, component ->
        val at = "$path[$i]"
        if (component !is Component.Repeat) {
            addAll(modifierProblems(component.modifier, "$at.modifier", parent))
        }
        when (component) {
            is Component.Text -> {
                component.color?.let { screenColorProblem(it)?.let { problem -> add("$at.color: $problem") } }
                component.fontSize?.let { if (it <= 0) add("$at.fontSize: must be > 0, was $it") }
                component.maxLines?.let { if (it <= 0) add("$at.maxLines: must be > 0, was $it") }
            }
            is Component.Image -> {
                if (component.url.isBlank()) add("$at.url: must not be blank")
                component.alpha?.let { if (it.isNaN() || it !in 0f..1f) add("$at.alpha: must be 0..1, was $it") }
                component.aspectRatio?.let {
                    if (!(it > 0f) || it.isInfinite()) add("$at.aspectRatio: must be > 0, was $it")
                }
            }
            is Component.Icon -> {
                if (component.url.isBlank()) add("$at.url: must not be blank")
                if (component.size <= 0) add("$at.size: must be > 0, was ${component.size}")
            }
            is Component.Model3d -> {
                if (component.url.isBlank()) add("$at.url: must not be blank")
                if (!Template.hasBindings(component.rotation) && NumberList.single(component.rotation) == null) {
                    add("$at.rotation: expected degrees or a {{binding}}, was '${component.rotation}'")
                }
            }
            is Component.Divider -> {
                if (component.thickness <= 0) add("$at.thickness: must be > 0, was ${component.thickness}")
                component.color?.let { screenColorProblem(it)?.let { problem -> add("$at.color: $problem") } }
            }
            is Component.Button -> {
                actionProblem(component.action)?.let { add("$at.action: $it") }
                if (component.icon != null && component.icon.isBlank()) add("$at.icon: must not be blank")
            }
            is Component.Card -> {
                if (component.spacing < 0) add("$at.spacing: must be >= 0, was ${component.spacing}")
                addAll(
                    componentProblems(
                        component.children,
                        "$at.children",
                        Parent.Column,
                        depth + 1,
                        values,
                        slidersByValue,
                        visibilityIds,
                    ),
                )
            }
            is Component.Spacer ->
                if (component.height < 0) add("$at.height: must be >= 0, was ${component.height}")
            is Component.Custom -> {
                // The definition (params, types) is checked by the registry, which knows it (ADR 0033).
                if (!CUSTOM_ID.matches(component.component)) {
                    add(
                        "$at.component: expected a component id (letters, digits, '-', '_'), " +
                            "was '${component.component}'",
                    )
                }
            }
            is Component.Include ->
                // Whether it exists and takes these params is checked by the registry, which knows it (ADR 0074).
                if (!CUSTOM_ID.matches(component.screen)) {
                    add("$at.screen: expected a screen id (letters, digits, '-', '_'), was '${component.screen}'")
                }
            is Component.Gauge -> {
                if (!Template.hasBindings(component.value) && NumberList.single(component.value) == null) {
                    add("$at.value: expected a number or a {{binding}}, was '${component.value}'")
                }
                if (!(component.max > component.min)) {
                    add("$at.max: must be greater than min (${component.min}), was ${component.max}")
                }
                if (component.size <= 0) add("$at.size: must be > 0, was ${component.size}")
                if (component.thickness <= 0 || component.thickness * 2 >= component.size) {
                    add("$at.thickness: must be > 0 and less than half of size, was ${component.thickness}")
                }
                if (component.segments !in 1..MAX_SEGMENTS) {
                    add("$at.segments: must be between 1 and $MAX_SEGMENTS, was ${component.segments}")
                }
                component.color?.let { screenColorProblem(it)?.let { problem -> add("$at.color: $problem") } }
                component.trackColor?.let { screenColorProblem(it)?.let { problem -> add("$at.trackColor: $problem") } }
            }
            is Component.Donut -> {
                if (component.segments.size !in 1..MAX_DONUT_SEGMENTS) {
                    add("$at.segments: expected 1 to $MAX_DONUT_SEGMENTS segments, was ${component.segments.size}")
                }
                component.segments.forEachIndexed { i, seg ->
                    if (!Template.hasBindings(seg.value) && NumberList.single(seg.value) == null) {
                        add("$at.segments[$i].value: expected a number or a {{binding}}, was '${seg.value}'")
                    }
                    screenColorProblem(seg.color)?.let { add("$at.segments[$i].color: $it") }
                }
                component.total?.let { if (!(it > 0f)) add("$at.total: must be > 0, was $it") }
                if (component.size <= 0) add("$at.size: must be > 0, was ${component.size}")
                if (component.thickness <= 0 || component.thickness * 2 >= component.size) {
                    add("$at.thickness: must be > 0 and less than half of size, was ${component.thickness}")
                }
                component.labelColor?.let { screenColorProblem(it)?.let { problem -> add("$at.labelColor: $problem") } }
                component.trackColor?.let { screenColorProblem(it)?.let { problem -> add("$at.trackColor: $problem") } }
                component.frameColor?.let { screenColorProblem(it)?.let { problem -> add("$at.frameColor: $problem") } }
            }
            is Component.Progress -> {
                if (!Template.hasBindings(component.value) && NumberList.single(component.value) == null) {
                    add("$at.value: expected a number or a {{binding}}, was '${component.value}'")
                }
                if (!(component.max > component.min)) {
                    add("$at.max: must be greater than min (${component.min}), was ${component.max}")
                }
                if (component.height <= 0) add("$at.height: must be > 0, was ${component.height}")
                if (component.segments !in 1..MAX_SEGMENTS) {
                    add("$at.segments: must be between 1 and $MAX_SEGMENTS, was ${component.segments}")
                }
                component.color?.let { screenColorProblem(it)?.let { problem -> add("$at.color: $problem") } }
                component.trackColor?.let { screenColorProblem(it)?.let { problem -> add("$at.trackColor: $problem") } }
            }
            is Component.Chart -> {
                if (!Template.hasBindings(component.values) && NumberList.parse(component.values).size < 2) {
                    add("$at.values: expected at least 2 numbers or a {{binding}}, was '${component.values}'")
                }
                val max = component.max
                val min = component.min
                if (min != null && max != null && !(max > min)) {
                    add("$at.max: must be greater than min ($min), was $max")
                }
                if (component.height <= 0) add("$at.height: must be > 0, was ${component.height}")
                component.color?.let { screenColorProblem(it)?.let { problem -> add("$at.color: $problem") } }
            }
            is Component.Rating -> {
                if (!Template.hasBindings(component.value) && NumberList.single(component.value) == null) {
                    add("$at.value: expected a number or a {{binding}}, was '${component.value}'")
                }
                if (component.max !in 1..MAX_RATING_STARS) {
                    add("$at.max: must be between 1 and $MAX_RATING_STARS, was ${component.max}")
                }
                if (component.size <= 0) add("$at.size: must be > 0, was ${component.size}")
                component.color?.let { screenColorProblem(it)?.let { problem -> add("$at.color: $problem") } }
                component.trackColor?.let { screenColorProblem(it)?.let { problem -> add("$at.trackColor: $problem") } }
            }
            is Component.Sparkline -> {
                if (!Template.hasBindings(component.values) && NumberList.parse(component.values).size < 2) {
                    add("$at.values: expected at least 2 numbers or a {{binding}}, was '${component.values}'")
                }
                val max = component.max
                val min = component.min
                if (min != null && max != null && max <= min) add("$at.max: must be greater than min ($min), was $max")
                if (component.height <= 0) add("$at.height: must be > 0, was ${component.height}")
                if (component.thickness <= 0) add("$at.thickness: must be > 0, was ${component.thickness}")
                component.color?.let { screenColorProblem(it)?.let { problem -> add("$at.color: $problem") } }
            }
            is Component.Kpi ->
                component.color?.let { screenColorProblem(it)?.let { problem -> add("$at.color: $problem") } }
            is Component.Slider -> {
                val spec = values[component.controls]
                if (spec == null) {
                    add("$at.controls: unknown value '${component.controls}' (declare it in \"values\")")
                } else if (spec.animate != null) {
                    add(
                        "$at.controls: value '${component.controls}' is animated and cannot also be " +
                            "controlled by a slider",
                    )
                } else if (STEPPER_MARK + component.controls in slidersByValue) {
                    add(
                        "$at.controls: value '${component.controls}' is controlled by a stepper and " +
                            "cannot also be controlled by a slider",
                    )
                } else if (!slidersByValue.add(component.controls)) {
                    add("$at.controls: value '${component.controls}' is already controlled by another slider")
                }
                component.step?.let { step ->
                    if (!step.isFinite() || step <= 0f) {
                        add("$at.step: must be > 0, was $step")
                    } else if (spec != null && spec.max > spec.min && step > (spec.max - spec.min)) {
                        add("$at.step: must be <= range (${spec.max - spec.min}), was $step")
                    }
                }
                component.color?.let { screenColorProblem(it)?.let { problem -> add("$at.color: $problem") } }
                component.trackColor?.let { screenColorProblem(it)?.let { problem -> add("$at.trackColor: $problem") } }
            }
            is Component.Stepper -> {
                val spec = values[component.controls]
                when {
                    spec == null ->
                        add("$at.controls: unknown value '${component.controls}' (declare it in \"values\")")
                    spec.animate != null ->
                        add(
                            "$at.controls: value '${component.controls}' is animated and cannot also be " +
                                "controlled by a stepper",
                        )
                    component.controls in slidersByValue ->
                        add(
                            "$at.controls: value '${component.controls}' is controlled by a slider and " +
                                "cannot also be controlled by a stepper",
                        )
                    // Remembered so a slider found later reports the clash too.
                    else -> slidersByValue.add(STEPPER_MARK + component.controls)
                }
                if (!component.step.isFinite() || component.step <= 0f) {
                    add("$at.step: must be > 0, was ${component.step}")
                } else if (spec != null && spec.max > spec.min && component.step > (spec.max - spec.min)) {
                    add("$at.step: must be <= range (${spec.max - spec.min}), was ${component.step}")
                }
                component.color?.let { screenColorProblem(it)?.let { problem -> add("$at.color: $problem") } }
            }
            is Component.Repeat -> {
                if ((component.limit ?: 0) < 0) add("$at.limit: must be >= 0, was ${component.limit}")
                if (component.items is RepeatItems.Zip && component.items.arrays.isEmpty()) {
                    add("$at.items: must name at least one array")
                }
                // Expanded in place: its components are children of this repeat's parent.
                addAll(
                    componentProblems(
                        component.template,
                        "$at.template",
                        parent,
                        depth,
                        values,
                        slidersByValue,
                        visibilityIds,
                    ),
                )
                addAll(
                    componentProblems(
                        component.empty,
                        "$at.empty",
                        parent,
                        depth,
                        values,
                        slidersByValue,
                        visibilityIds,
                    ),
                )
            }
            is Component.Expandable -> {
                if (component.title.isBlank()) add("$at.title: must not be blank")
                if (component.content.isEmpty()) add("$at.content: must not be empty")
                addAll(
                    componentProblems(
                        component.content,
                        "$at.content",
                        Parent.Column,
                        depth + 1,
                        values,
                        slidersByValue,
                        visibilityIds,
                    ),
                )
            }
            is Component.Tabs -> {
                if (component.tabs.size !in MIN_TABS..MAX_TABS) {
                    add("$at.tabs: expected $MIN_TABS to $MAX_TABS tabs, was ${component.tabs.size}")
                }
                if (component.tabs.isNotEmpty() && component.selected !in component.tabs.indices) {
                    add("$at.selected: must be in 0..${component.tabs.lastIndex}, was ${component.selected}")
                }
                component.controls?.let { controlsProblem(it, "$at.controls", values)?.let(::add) }
                component.tabs.forEachIndexed { i, tab ->
                    if (tab.label.isBlank()) add("$at.tabs[$i].label: must not be blank")
                    addAll(
                        componentProblems(
                            tab.children,
                            "$at.tabs[$i].children",
                            Parent.Column,
                            depth + 1,
                            values,
                            slidersByValue,
                            visibilityIds,
                        ),
                    )
                }
            }
            is Component.Switch -> {
                if (component.label.isBlank()) add("$at.label: must not be blank")
                component.controls?.let { controlsProblem(it, "$at.controls", values)?.let(::add) }
                component.color?.let { screenColorProblem(it)?.let { problem -> add("$at.color: $problem") } }
            }
            is Component.Checkbox -> {
                if (component.label.isBlank()) add("$at.label: must not be blank")
                component.controls?.let { controlsProblem(it, "$at.controls", values)?.let(::add) }
                component.color?.let { screenColorProblem(it)?.let { problem -> add("$at.color: $problem") } }
            }
            is Component.RadioGroup -> {
                if (component.options.size !in MIN_TABS..MAX_TABS) {
                    add("$at.options: expected $MIN_TABS to $MAX_TABS options, was ${component.options.size}")
                }
                if (component.options.isNotEmpty() && component.selected !in component.options.indices) {
                    add("$at.selected: must be in 0..${component.options.lastIndex}, was ${component.selected}")
                }
                component.options.forEachIndexed { i, opt ->
                    if (opt.isBlank()) add("$at.options[$i]: must not be blank")
                }
                component.controls?.let { controlsProblem(it, "$at.controls", values)?.let(::add) }
                component.color?.let { screenColorProblem(it)?.let { problem -> add("$at.color: $problem") } }
            }
            is Component.Segmented -> {
                if (component.options.size !in MIN_TABS..MAX_TABS) {
                    add("$at.options: expected $MIN_TABS to $MAX_TABS options, was ${component.options.size}")
                }
                if (component.options.isNotEmpty() && component.selected !in component.options.indices) {
                    add("$at.selected: must be in 0..${component.options.lastIndex}, was ${component.selected}")
                }
                component.options.forEachIndexed { i, opt ->
                    if (opt.isBlank()) add("$at.options[$i]: must not be blank")
                }
                component.controls?.let { controlsProblem(it, "$at.controls", values)?.let(::add) }
                component.color?.let { screenColorProblem(it)?.let { problem -> add("$at.color: $problem") } }
            }
            is Component.Column -> {
                if (component.spacing < 0) add("$at.spacing: must be >= 0, was ${component.spacing}")
                addAll(
                    componentProblems(
                        component.children,
                        "$at.children",
                        Parent.Column,
                        depth + 1,
                        values,
                        slidersByValue,
                        visibilityIds,
                    ),
                )
            }
            is Component.ButtonGroup -> {
                if (component.spacing < 0) add("$at.spacing: must be >= 0, was ${component.spacing}")
                if (component.children.size !in BUTTON_GROUP_SIZES) {
                    add(
                        "$at.children: a button group holds $MIN_GROUP_BUTTONS to $MAX_GROUP_BUTTONS buttons, " +
                            "was ${component.children.size}",
                    )
                }
                component.children.forEachIndexed { i, child ->
                    if (child !is Component.Button) {
                        val type = child::class.simpleName?.replaceFirstChar(Char::lowercaseChar)
                        add("$at.children[$i]: only buttons go in a button group, was '$type'")
                    }
                }
                addAll(
                    componentProblems(
                        component.children,
                        "$at.children",
                        Parent.Other,
                        depth + 1,
                        values,
                        slidersByValue,
                        visibilityIds,
                    ),
                )
            }
            is Component.Row -> {
                if (component.spacing < 0) add("$at.spacing: must be >= 0, was ${component.spacing}")
                addAll(
                    componentProblems(
                        component.children,
                        "$at.children",
                        Parent.Row,
                        depth + 1,
                        values,
                        slidersByValue,
                        visibilityIds,
                    ),
                )
            }
            is Component.Box -> addAll(
                componentProblems(
                    component.children,
                    "$at.children",
                    Parent.Other,
                    depth + 1,
                    values,
                    slidersByValue,
                    visibilityIds,
                ),
            )
            is Component.FitBox -> addAll(
                componentProblems(
                    component.children,
                    "$at.children",
                    Parent.Other,
                    depth + 1,
                    values,
                    slidersByValue,
                    visibilityIds,
                ),
            )
            is Component.Flow -> {
                component.maxItemsInEachRow?.let {
                    if (it < 1) add("$at.maxItemsInEachRow: must be >= 1, was $it")
                }
                component.maxLines?.let { if (it < 1) add("$at.maxLines: must be >= 1, was $it") }
                addAll(
                    componentProblems(
                        component.children,
                        "$at.children",
                        Parent.Row,
                        depth + 1,
                        values,
                        slidersByValue,
                        visibilityIds,
                    ),
                )
            }
            is Component.Carousel -> {
                addAll(carouselProblems(component, at))
                addAll(
                    componentProblems(
                        component.children,
                        "$at.children",
                        Parent.Other,
                        depth + 1,
                        values,
                        slidersByValue,
                        visibilityIds,
                    ),
                )
            }
            is Component.TextField -> {
                if (!BINDING_NAME.matches(component.name) || component.name in Roots.RESERVED) {
                    add("$at.name: invalid textField name '${component.name}'")
                }
                component.maxLength?.let { if (it <= 0) add("$at.maxLength: must be > 0, was $it") }
            }
            is Component.Grid -> {
                if (component.columns !in 1..12) {
                    add("$at.columns: must be 1..12, was ${component.columns}")
                }
                if (component.spacing < 0) add("$at.spacing: must be >= 0, was ${component.spacing}")
                addAll(
                    componentProblems(
                        component.children,
                        "$at.children",
                        Parent.Other,
                        depth + 1,
                        values,
                        slidersByValue,
                        visibilityIds,
                    ),
                )
            }
        }
    }
}

private fun modifierProblems(m: Modifier, at: String, parent: Parent): List<String> = buildList {
    m.padding?.let { p ->
        if (listOf(p.start, p.top, p.end, p.bottom).any { it < 0 }) add("$at.padding: must be >= 0, was $p")
    }
    listOf("width" to m.width, "height" to m.height).forEach { (field, dimension) ->
        if (dimension is Dimension.Dp &&
            dimension.value < 0
        ) {
            add("$at.$field: must be >= 0, was ${dimension.value}")
        }
    }
    m.weight?.let { weight ->
        if (!(weight > 0f) || weight.isInfinite()) add("$at.weight: must be > 0, was $weight")
        if (parent != Parent.Column && parent != Parent.Row) {
            add("$at.weight: only allowed for direct children of a row or column")
        }
    }
    m.background?.let { screenColorProblem(it)?.let { problem -> add("$at.background: $problem") } }
    m.gradient?.let { g ->
        if (g.colors.size !in MIN_GRADIENT_COLORS..MAX_GRADIENT_COLORS) {
            add(
                "$at.gradient.colors: expected $MIN_GRADIENT_COLORS to $MAX_GRADIENT_COLORS colors, " +
                    "was ${g.colors.size}",
            )
        }
        g.colors.forEachIndexed { i, color ->
            screenColorProblem(color)?.let { add("$at.gradient.colors[$i]: $it") }
        }
        if (!g.angle.isFinite()) add("$at.gradient.angle: must be finite, was ${g.angle}")
    }
    m.cornerRadius?.let { if (it < 0) add("$at.cornerRadius: must be >= 0, was $it") }
    if (m.cornerRadius != null && m.shape != null) add("$at: set either cornerRadius or shape, not both")
    m.border?.let { border ->
        if (border.width <= 0) add("$at.border.width: must be > 0, was ${border.width}")
        screenColorProblem(border.color)?.let { add("$at.border.color: $it") }
    }
    m.action?.let { action -> actionProblem(action)?.let { add("$at.action: $it") } }
    m.longPressAction?.let { action -> actionProblem(action)?.let { add("$at.longPressAction: $it") } }
    m.doubleTapAction?.let { action -> actionProblem(action)?.let { add("$at.doubleTapAction: $it") } }
    addAll(effectProblems(m, at))
    m.showIf?.let { addAll(showIfProblems(it, "$at.showIf")) }
    m.minWidth?.let { if (it < 0) add("$at.minWidth: must be >= 0, was $it") }
    m.maxWidth?.let { if (it < 0) add("$at.maxWidth: must be >= 0, was $it") }
    if (m.minWidth != null && m.maxWidth != null && m.minWidth > m.maxWidth) {
        add("$at.minWidth: must be <= maxWidth (${m.maxWidth}), was ${m.minWidth}")
    }
    m.minHeight?.let { if (it < 0) add("$at.minHeight: must be >= 0, was $it") }
    m.maxHeight?.let { if (it < 0) add("$at.maxHeight: must be >= 0, was $it") }
    if (m.minHeight != null && m.maxHeight != null && m.minHeight > m.maxHeight) {
        add("$at.minHeight: must be <= maxHeight (${m.maxHeight}), was ${m.minHeight}")
    }
    m.fillFraction?.let {
        if (it.isNaN() || it <= 0f || it > 1f) add("$at.fillFraction: must be in (0, 1], was $it")
    }
    m.collapsePriority?.let {
        if (it.isNaN() || it.isInfinite()) add("$at.collapsePriority: must be finite, was $it")
    }
    m.visibility?.let { vis ->
        if (vis.id.isBlank()) add("$at.visibility.id: must not be blank")
        if (vis.durationMs !in Visibility.MIN_DURATION_MS..Visibility.MAX_DURATION_MS) {
            add(
                "$at.visibility.durationMs: must be " +
                    "${Visibility.MIN_DURATION_MS}..${Visibility.MAX_DURATION_MS}, was ${vis.durationMs}",
            )
        }
    }
}

internal fun colorProblem(color: String): String? =
    if (COLOR.matches(color)) null else "expected #RRGGBB or #AARRGGBB, was '$color'"

/**
 * Validates a screen component or modifier color: hex, a `{{brand.<field>}}` token (T-071) or a
 * light/dark pair (T-020, [ThemedColor]).
 */
internal fun screenColorProblem(color: String): String? {
    if (ThemedColor.isThemed(color)) {
        return if (ThemedColor.parse(color) != null) {
            null
        } else {
            "expected { \"light\": \"#RRGGBB\", \"dark\": \"#RRGGBB\" } (hex colors), was '$color'"
        }
    }
    val brandField = BrandConfig.tokenField(color)
    if (brandField != null) {
        return if (brandField in ComponentDefinition.BRAND_FIELDS) {
            null
        } else {
            "unknown brand color '$brandField' (use one of ${ComponentDefinition.BRAND_FIELDS.sorted()})"
        }
    }
    return if (COLOR.matches(color)) {
        null
    } else {
        "expected #RRGGBB, #AARRGGBB, {{brand.<field>}} or { \"light\": …, \"dark\": … }, was '$color'"
    }
}

private fun showIfProblems(showIf: ShowIf, at: String): List<String> = buildList {
    val windowBounds = listOf(
        "windowWidthAtLeast" to showIf.windowWidthAtLeast,
        "windowWidthBelow" to showIf.windowWidthBelow,
        "windowHeightAtLeast" to showIf.windowHeightAtLeast,
        "windowHeightBelow" to showIf.windowHeightBelow,
    )
    val all = windowBounds + ("apiLevelAtLeast" to showIf.apiLevelAtLeast) + ("host" to showIf.host)
    if (all.all { it.second == null }) add("$at: set at least one condition (${all.joinToString { it.first }})")
    val hostBounds = listOf("hostAtLeast" to showIf.hostAtLeast, "hostBelow" to showIf.hostBelow)
    if (showIf.host != null && hostBounds.all { it.second == null }) add("$at: host needs hostAtLeast or hostBelow")
    hostBounds.forEach { (name, value) ->
        if (value != null && showIf.host == null) add("$at.$name: set host (the float host variable to compare)")
        if (value != null && !value.isFinite()) add("$at.$name: must be finite, was $value")
    }
    if (showIf.hostAtLeast != null && showIf.hostBelow != null && showIf.hostAtLeast >= showIf.hostBelow) {
        add("$at: hostAtLeast (${showIf.hostAtLeast}) must be below hostBelow (${showIf.hostBelow})")
    }
    windowBounds.forEach { (name, value) ->
        if (value != null && value !in 1..ShowIf.MAX_DP) add("$at.$name: must be 1..${ShowIf.MAX_DP} dp, was $value")
    }
    showIf.apiLevelAtLeast?.let {
        if (it !in 1..ShowIf.MAX_API_LEVEL) add("$at.apiLevelAtLeast: must be 1..${ShowIf.MAX_API_LEVEL}, was $it")
    }
    val width = showIf.windowWidthAtLeast to showIf.windowWidthBelow
    if (width.first != null && width.second != null && width.first!! >= width.second!!) {
        add("$at: windowWidthAtLeast (${width.first}) must be below windowWidthBelow (${width.second})")
    }
    val height = showIf.windowHeightAtLeast to showIf.windowHeightBelow
    if (height.first != null && height.second != null && height.first!! >= height.second!!) {
        add("$at: windowHeightAtLeast (${height.first}) must be below windowHeightBelow (${height.second})")
    }
}

private fun actionProblem(action: Action): String? {
    val target = when (action) {
        is Action.Toggle -> action.target
        is Action.Show -> action.target
        is Action.Hide -> action.target
        else -> null
    }
    if (target != null) {
        return if (target.isBlank()) "target must not be blank" else null
    }
    val encoded = ActionCodec.encode(action)
    return when {
        encoded.length > ActionCodec.MAX_ENCODED_LENGTH ->
            "encoded action is ${encoded.length} characters, Remote Compose allows ${ActionCodec.MAX_ENCODED_LENGTH}"
        // Catches empty screen/event names, empty param keys, empty URLs: anything the app
        // could not decode back to the same action. An Event's `value` binding is runtime-only
        // (ADR 0042), so it is excluded from the round trip.
        ActionCodec.decode(encoded) != (if (action is Action.Event) action.copy(value = null) else action) ->
            "$action cannot be carried to the app (empty name, key or URL?)"
        else -> null
    }
}

/** Template syntax, names, scopes, filters, lookups, secrets and source URLs (T-006). */
internal fun ScreenDefinition.bindingProblems(): List<String> = buildList {
    fun name(kind: String, at: String, value: String) {
        if (!BINDING_NAME.matches(value)) add("$at: invalid $kind name '$value' (letters, digits, _ and -)")
        if (value in Roots.RESERVED) add("$at: '$value' is reserved")
    }
    params.keys.forEach { name("param", "params.$it", it) }
    lookups.keys.forEach { name("lookup", "lookups.$it", it) }
    plurals.forEach { (key, forms) ->
        name("plural", "plurals.$key", key)
        addAll(forms.problems("plurals.$key"))
    }
    values.keys.forEach { name("value", "values.$it", it) }
    host.keys.forEach { name("host variable", "host.$it", it) }
    data.forEach { (source, spec) ->
        val at = "data.$source"
        name("data source", at, source)
        if (spec.timeoutMs !in 1..60_000) add("$at.timeoutMs: must be 1..60000, was ${spec.timeoutMs}")
        if (spec.cacheSeconds < 0) add("$at.cacheSeconds: must be >= 0, was ${spec.cacheSeconds}")
        urlProblem(spec.url)?.let { add("$at.url: $it") }
        val sourceRoots = setOf(Roots.PARAMS, Roots.SECRET)
        addAll(templateProblems(spec.url, "$at.url", sourceRoots))
        spec.headers.forEach { (header, value) ->
            addAll(templateProblems(value, "$at.headers.$header", sourceRoots))
        }
    }
    val roots = setOf(Roots.PARAMS) + data.keys
    values.forEach { (key, spec) ->
        addAll(templateProblems(spec.default, "values.$key.default", roots))
    }
    host.forEach { (key, spec) ->
        addAll(templateProblems(spec.default, "host.$key.default", roots))
    }
    addAll(templateProblems(title, "title", roots))
    toolbar?.actions?.forEachIndexed { i, item ->
        item.action.strings().forEach { (field, value) ->
            addAll(templateProblems(value, "toolbar.actions[$i].action.$field", roots))
        }
    }
    var componentRoots = if (values.isNotEmpty()) roots + Roots.VALUES else roots
    if (host.isNotEmpty()) componentRoots = componentRoots + Roots.HOST
    val inputNames = collectInputNames(components)
    if (inputNames.isNotEmpty()) componentRoots = componentRoots + Roots.INPUTS
    componentRoots = componentRoots + Roots.DEVICE
    addAll(componentBindingProblems(components, "components", componentRoots, inputNames))
    val errorInputs = collectInputNames(error)
    val errorRoots = if (errorInputs.isNotEmpty()) setOf(Roots.PARAMS, Roots.INPUTS) else setOf(Roots.PARAMS)
    addAll(componentBindingProblems(error, "error", errorRoots, errorInputs))
}

private fun ScreenDefinition.componentBindingProblems(
    list: List<Component>,
    path: String,
    roots: Set<String>,
    inputNames: Set<String> = emptySet(),
): List<String> = buildList {
    list.forEachIndexed { i, component ->
        val at = "$path[$i]"
        component.strings().forEach { (field, value) ->
            addAll(templateProblems(value, "$at.$field", roots, inputNames))
        }
        if (component is Component.Repeat) {
            val hostList = HostLists.listOf(component.items, host)
            if (hostList != null) addAll(hostRepeatProblems(component, hostList, at))
            component.items.paths().forEach { (suffix, itemPath) ->
                try {
                    val expression = Template.parsePath(itemPath)
                    if (hostList != null) {
                        Unit
                    } else if (expression.root == Roots.HOST) {
                        add("$at.items$suffix: '$itemPath' is not a host list (declare it with \"type\": \"list\")")
                    } else if (expression.root !in roots) {
                        add("$at.items$suffix: ${unknownRoot(expression.root, roots)}")
                    }
                } catch (e: IllegalArgumentException) {
                    add("$at.items$suffix: ${e.message}")
                }
            }
            val alias = component.alias
            if (!BINDING_NAME.matches(alias) || alias in Roots.RESERVED) {
                add("$at.as: invalid name '$alias'")
            } else if (alias in roots) {
                add("$at.as: '$alias' hides a data source or an outer repeat")
            }
            addAll(
                componentBindingProblems(component.template, "$at.template", roots + alias + Roots.INDEX, inputNames),
            )
            addAll(componentBindingProblems(component.empty, "$at.empty", roots, inputNames))
        }
        if (component !is Component.Repeat) {
            component.childLists().forEach { (field, children) ->
                addAll(componentBindingProblems(children, "$at.$field", roots, inputNames))
            }
        }
    }
}

private fun ScreenDefinition.templateProblems(
    text: String,
    at: String,
    roots: Set<String>,
    inputNames: Set<String> = emptySet(),
): List<String> = buildList {
    if (!Template.hasBindings(text)) return@buildList
    val template = try {
        Template.parse(text)
    } catch (e: IllegalArgumentException) {
        add("$at: ${e.message}")
        return@buildList
    }
    template.expressions.forEach { e ->
        val where = "$at: {{${e.text}}}"
        if (e.root == Roots.DEVICE) {
            addAll(deviceProblems(e, where, roots))
            return@forEach
        }
        addAll(pathProblems(e, where, roots, inputNames))
        e.filters.forEach { f ->
            f.paths.filterNotNull().forEach { arg ->
                if (f.name !in Filters.PATH_ARGUMENTS) {
                    add("$where: filter '${f.name}' takes a literal argument, not the path '${arg.text}'")
                } else if (arg.root == Roots.SECRET) {
                    add("$where: secrets are not allowed in filter arguments")
                } else {
                    addAll(pathProblems(arg, "$where: argument '${arg.text}'", roots))
                }
            }
        }
        e.filters.forEach { f ->
            val arity = Filters.ARITY[f.name]
            when {
                arity == null ->
                    add("$where: unknown filter '${f.name}' (known: ${Filters.ARITY.keys.joinToString()})")
                f.args.size !in arity ->
                    add("$where: filter '${f.name}' takes ${arity.first}..${arity.last} arguments")
                e.root == Roots.VALUES && f.name !in ON_DEVICE_NUMBER_FILTERS ->
                    add("$where: on-device values only support $ON_DEVICE_FILTER_NAMES filters, not '${f.name}'")
                e.root == Roots.HOST && f.name !in ON_DEVICE_NUMBER_FILTERS ->
                    add("$where: host values only support $ON_DEVICE_FILTER_NAMES filters, not '${f.name}'")
                e.root == Roots.INPUTS ->
                    add("$where: input values do not support filters, got '${f.name}'")
                f.name == "countdown" ->
                    add("$where: 'countdown' only works on {{device.now}}")
                f.name == "lookup" && f.args.single() !in lookups ->
                    add("$where: unknown lookup '${f.args.single()}' (declare it in \"lookups\")")
                f.name == "round" && f.args.isNotEmpty() && f.args.single().toIntOrNull() !in 0..10 ->
                    add("$where: round digits must be 0..10")
                f.name == "number" -> numberFilterProblem(f, where)?.let(::add)
                f.name == "plural" -> pluralProblem(e, f)?.let { add("$where: $it") }
            }
        }
    }
}

/** `{{device.*}}` (T-020): allowed where on-device values are, with its own filters. */
private fun deviceProblems(e: Template.Expression, where: String, roots: Set<String>): List<String> = buildList {
    if (Roots.DEVICE !in roots) {
        add("$where: device values only work in component text")
        return@buildList
    }
    e.filters.forEach { f ->
        val arity = Filters.ARITY[f.name]
        when {
            arity == null -> add("$where: unknown filter '${f.name}' (known: ${Filters.ARITY.keys.joinToString()})")
            f.args.size !in arity -> add("$where: filter '${f.name}' takes ${arity.first}..${arity.last} arguments")
            f.paths.any { it != null } -> add("$where: filter '${f.name}' takes literal arguments, not paths")
            f.name == "round" && f.args.isNotEmpty() && f.args.single().toIntOrNull() !in 0..10 ->
                add("$where: round digits must be 0..10")
            f.name == "number" -> numberFilterProblem(f, where)?.let(::add)
        }
    }
    if (isEmpty()) addAll(DeviceValues.problems(e, where))
}

internal val ON_DEVICE_NUMBER_FILTERS = setOf("round", "number", "plural")
private const val ON_DEVICE_FILTER_NAMES = "'round', 'number' and 'plural'"

private fun numberFilterProblem(f: FilterCall, where: String): String? {
    val decimals = f.args.getOrNull(0)
    if (decimals != null && decimals.toIntOrNull() !in 0..4) {
        return "$where: number decimals must be 0..4, was '$decimals'"
    }
    val style = f.args.getOrNull(1)
    if (style != null && style !in Filters.NUMBER_STYLES) {
        return "$where: number style must be one of ${Filters.NUMBER_STYLES.joinToString()}, was '$style'"
    }
    return null
}

/** Root and `params`/`values` checks of one path: a template expression or a path filter argument (T-041). */
private fun ScreenDefinition.pathProblems(
    e: Template.Expression,
    where: String,
    roots: Set<String>,
    inputNames: Set<String> = emptySet(),
): List<String> = buildList {
    when {
        e.root == Roots.SECRET && Roots.SECRET !in roots ->
            add("$where: secrets are only allowed in data source urls and headers")
        e.root !in roots -> add("$where: ${unknownRoot(e.root, roots)}")
        e.root == Roots.PARAMS -> {
            val param = (e.path.singleOrNull() as? PathStep.Key)?.name
            if (param == null) {
                add("$where: use {{params.<name>}}")
            } else if (param !in params) {
                add("$where: unknown param '$param' (declare it in \"params\")")
            }
        }
        e.root == Roots.VALUES -> {
            val valueName = (e.path.singleOrNull() as? PathStep.Key)?.name
            if (valueName == null) {
                add("$where: use {{values.<name>}}")
            } else if (valueName !in values) {
                add("$where: unknown value '$valueName' (declare it in \"values\")")
            }
        }
        e.root == Roots.HOST -> {
            val hostName = (e.path.singleOrNull() as? PathStep.Key)?.name
            if (hostName == null) {
                add("$where: use {{host.<name>}}")
            } else if (host[hostName]?.type == HostType.List) {
                add("$where: '$hostName' is a host list: show it with a repeat (\"items\": \"host.$hostName\")")
            } else if (hostName !in HostLists.expand(host)) {
                add("$where: unknown host variable '$hostName' (declare it in \"host\")")
            }
        }
        e.root == Roots.INPUTS -> {
            val inputName = (e.path.singleOrNull() as? PathStep.Key)?.name
            if (inputName == null) {
                add("$where: use {{inputs.<name>}}")
            } else if (inputName !in inputNames) {
                add("$where: unknown input '$inputName' (add a textField with name '$inputName')")
            }
        }
        e.root == Roots.SECRET && (e.path.singleOrNull() !is PathStep.Key) ->
            add("$where: use {{secret.<NAME>}}")
    }
}

private fun unknownRoot(root: String, roots: Set<String>) =
    "unknown '$root' (available here: ${roots.sorted().joinToString()})"

/** Scheme and host must be literal: request values must not choose the server (SSRF). */
private fun urlProblem(url: String): String? {
    val scheme = listOf("https://", "http://").firstOrNull { url.startsWith(it) }
        ?: return "must start with http:// or https://"
    val hostEnd = url.indexOfAny(charArrayOf('/', '?', '#'), scheme.length).let { if (it < 0) url.length else it }
    val host = url.substring(scheme.length, hostEnd)
    val literal = host.isNotEmpty() && "{" !in host && "}" !in host
    return if (literal) null else "host must be literal (no {{ }} before the path)"
}

/** Deepest allowed nesting of component lists (containers, expandables) — keeps documents sane. */
private fun controlsProblem(name: String, at: String, values: Map<String, ScreenValue>): String? {
    val spec = values[name]
    return when {
        spec == null -> "$at: unknown value '$name' (declare it in \"values\")"
        spec.animate != null -> "$at: value '$name' is animated and cannot also be controlled"
        else -> null
    }
}

private const val MAX_DEPTH = 32
private const val MAX_RATING_STARS = 10
private const val MAX_DONUT_SEGMENTS = 12
private const val MAX_SEGMENTS = 24
private const val MIN_GROUP_BUTTONS = 2
private const val MAX_GROUP_BUTTONS = 5
private val BUTTON_GROUP_SIZES = MIN_GROUP_BUTTONS..MAX_GROUP_BUTTONS

/** Prefix of a value name in `slidersByValue` that a stepper controls (no value name has a `:`). */
private const val STEPPER_MARK = "stepper:"
private const val MIN_GRADIENT_COLORS = 2
private const val MAX_GRADIENT_COLORS = 4
private const val MIN_TABS = 2
private const val MAX_TABS = 8

private val CUSTOM_ID = Regex("[A-Za-z0-9_-]+")
private val COLOR = Regex("#([0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})")
