package io.composecast.protocol

// Validation of host lists (T-085, ADR 0057), split from ScreenValidation.kt (detekt TooManyFunctions).

internal fun hostListProblems(key: String, spec: HostVariable, at: String): List<String> = buildList {
    if (spec.size !in 1..HostLists.MAX_SIZE) add("$at.size: must be 1..${HostLists.MAX_SIZE} rows, was ${spec.size}")
    if (spec.fields.isEmpty()) add("$at.fields: declare at least one field")
    spec.fields.forEachIndexed { i, field ->
        if (!BINDING_NAME.matches(field)) add("$at.fields[$i]: invalid field name '$field' (letters, digits, _ and -)")
    }
    spec.fields.groupBy { it }.filterValues { it.size > 1 }.keys.forEach { add("$at.fields: '$it' is declared twice") }
    if (spec.default.isNotEmpty()) add("$at.default: a host list has no default (its rows start empty)")
    if (key.contains("__")) add("$at: a host list name may not contain '__'")
}

/** `showIf.host` names a declared float host variable (incl. a list's `<list>__count`, T-085). */
internal fun showIfHostProblems(list: List<Component>, path: String, host: Map<String, HostVariable>): List<String> =
    buildList {
        list.forEachIndexed { i, component ->
            val at = "$path[$i]"
            component.modifier.showIf?.host?.let { name ->
                val spec = host[name]
                when {
                    spec == null ->
                        add("$at.modifier.showIf.host: unknown host variable '$name' (declare it in \"host\")")
                    spec.type != HostType.Float -> {
                        val type = spec.type.name.lowercase()
                        add("$at.modifier.showIf.host: '$name' must be a float host variable, was $type")
                    }
                }
            }
            if (component is Component.Repeat) {
                addAll(showIfHostProblems(component.template, "$at.template", host))
                addAll(showIfHostProblems(component.empty, "$at.empty", host))
            } else {
                component.childLists().forEach { (field, children) ->
                    addAll(showIfHostProblems(children, "$at.$field", host))
                }
            }
        }
    }

/**
 * A `repeat` over a host list (T-085): no `limit` (the list's `size` is the window), and the item
 * alias reads only declared fields. Row values are on the device, so actions identify a row by
 * `{{$index}}`, never by a field.
 */
internal fun ScreenDefinition.hostRepeatProblems(repeat: Component.Repeat, list: String, at: String): List<String> =
    buildList {
        if (repeat.limit != null) add("$at.limit: a host list repeat shows host.$list.size rows; remove limit")
        (repeat.template + repeat.empty).forEachIndexed { i, c ->
            if (c.modifier.showIf?.host != null) {
                add("$at: template/empty[$i].modifier.showIf.host: rows of a host list are shown by its count")
            }
        }
        val fields = host.getValue(list).fields.toSet()
        fun walk(components: List<Component>, path: String) {
            components.forEachIndexed { i, c ->
                val cat = "$path[$i]"
                c.strings().forEach { (field, value) ->
                    if (!Template.hasBindings(value)) return@forEach
                    val expressions = try {
                        Template.parse(value).expressions
                    } catch (_: IllegalArgumentException) {
                        return@forEach
                    }
                    expressions.filter { it.root == repeat.alias }.forEach { e ->
                        val name = (e.path.singleOrNull() as? PathStep.Key)?.name
                        val where = "$cat.$field: {{${e.text}}}"
                        when {
                            name == null || name !in fields ->
                                add("$where: host list '$list' has the fields ${fields.joinToString()}")
                            field.contains("action", ignoreCase = true) ->
                                add("$where: row values stay on the device; pass {{\$index}}")
                            e.filters.isNotEmpty() ->
                                add("$where: filters run on the server, row values are only on the device")
                        }
                    }
                }
                c.childLists().forEach { (field, children) -> walk(children, "$cat.$field") }
            }
        }
        walk(repeat.template, "$at.template")
    }
