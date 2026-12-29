package io.composecast.server.sdk

import io.composecast.protocol.Component
import io.composecast.protocol.Modifier
import io.composecast.protocol.ScreenDefinition
import java.util.concurrent.ConcurrentHashMap

/**
 * Puts screens into the screens that `include` them (T-109, ADR 0074). It happens on the screen model, before
 * rendering: the app gets one document and does not know that it was made of several screens.
 */
internal class Includes(private val fetcher: DataFetcher, private val find: (String) -> ScreenDefinition?) {
    private val bound = ConcurrentHashMap<String, BoundScreen>()

    private class Budget(var includes: Int = 0, var nodes: Int = 0) {
        fun record(at: String, target: ScreenDefinition): String? {
            if (++includes > MAX_INCLUDE_EXPANSIONS) {
                return "$at: too many included screens (max $MAX_INCLUDE_EXPANSIONS)"
            }
            nodes += countComponents(target)
            if (nodes > MAX_EXPANDED_NODES) return "$at: expanded screen exceeds $MAX_EXPANDED_NODES components"
            return null
        }
    }

    /** What is wrong with the includes of [screen], also inside the screens it includes; empty when valid. */
    fun problems(screen: ScreenDefinition): List<String> {
        if (uses(screen).isEmpty()) return emptyList()
        val budget = Budget(nodes = countComponents(screen))
        return useProblems(screen, listOf(screen.id), budget).ifEmpty {
            // Only together it shows that e.g. two screens name a text field alike or nest too deep.
            (declarationProblems(screen) + outline(screen).contentProblems()).map { "with its included screens: $it" }
        }
    }

    /** Throws [IllegalArgumentException] listing [problems], if any. */
    fun requireValid(screen: ScreenDefinition) {
        val problems = problems(screen)
        require(problems.isEmpty()) { "Screen '${screen.id}': ${problems.joinToString("; ")}" }
    }

    private fun useProblems(screen: ScreenDefinition, chain: List<String>, budget: Budget): List<String> = buildList {
        for ((at, use) in uses(screen)) {
            val target = find(use.screen)
            when {
                use.screen in chain -> add("$at.screen: ${(chain + use.screen).joinToString(" includes ")}")
                target == null -> add("$at.screen: unknown screen '${use.screen}'")
                chain.size > MAX_INCLUDE_DEPTH ->
                    add("$at.screen: includes nested deeper than $MAX_INCLUDE_DEPTH levels")
                else -> {
                    val overBudget = budget.record(at, target)
                    if (overBudget != null) {
                        add(overBudget)
                        return@buildList
                    }
                    addAll(paramProblems(target, use, at))
                    addAll(useProblems(target, chain + target.id, budget).map { "$at (screen '${target.id}'): $it" })
                }
            }
        }
    }

    private fun paramProblems(target: ScreenDefinition, use: Component.Include, at: String): List<String> =
        (use.params.keys - target.params.keys).map { "$at.params.$it: screen '${target.id}' has no such param" } +
            target.params.filter { (name, spec) -> spec.default == null && name !in use.params }
                .map { (name, _) -> "$at.params: screen '${target.id}' needs '$name'" }

    /** The document has one set of values, host variables and plurals, so a shared name must mean the same. */
    private fun declarationProblems(screen: ScreenDefinition): List<String> {
        val screens = withIncluded(screen)
        fun <T> check(field: String, declared: (ScreenDefinition) -> Map<String, T>): List<String> =
            screens.flatMap { owner -> declared(owner).map { (name, spec) -> Triple(name, spec, owner.id) } }
                .groupBy { it.first }.values.flatMap { uses ->
                    val (name, spec, owner) = uses.first()
                    uses.filter { it.second != spec }.map { (_, _, other) ->
                        "$field.$name: declared differently in screens '$owner' and '$other'"
                    }
                }
        return check("values") { it.values } + check("host") { it.host } + check("plurals") { it.plurals }
    }

    private fun withIncluded(screen: ScreenDefinition): List<ScreenDefinition> = buildList {
        val visited = mutableSetOf<String>()
        fun visit(current: ScreenDefinition) {
            if (!visited.add(current.id)) return
            add(current)
            included(current).forEach(::visit)
        }
        visit(screen)
    }

    private fun included(screen: ScreenDefinition): List<ScreenDefinition> =
        uses(screen).map { it.second.screen }.distinct().map(::target)

    private fun target(id: String): ScreenDefinition = requireNotNull(find(id)) { "Unknown included screen '$id'" }

    /** Whether [screen] and everything it includes is the same for every request. */
    fun isStatic(screen: ScreenDefinition): Boolean = withIncluded(screen).none { it.isBound }

    /** [screen] with the included screens in it as they were written, bindings not filled in. */
    fun outline(screen: ScreenDefinition): ScreenDefinition =
        outline(screen, depth = 0, budget = Budget(nodes = countComponents(screen)))

    private fun outline(screen: ScreenDefinition, depth: Int, budget: Budget): ScreenDefinition =
        expand(screen) { use ->
            require(depth < MAX_INCLUDE_DEPTH) {
                "Screen '${screen.id}': includes nested deeper than $MAX_INCLUDE_DEPTH levels"
            }
            val next = target(use.screen)
            budget.record("Screen '${screen.id}'", next)?.let { throw IllegalArgumentException(it) }
            outline(next, depth + 1, budget)
        }

    /**
     * [screen], already bound, with its included screens bound in turn, at the same time.
     * @throws DataSourceException when a data source of an included screen without `error` components fails
     */
    fun bind(screen: ScreenDefinition, context: RenderContext): ScreenDefinition {
        val uses = uses(screen).map { it.second.copy(modifier = Modifier.NONE) }.distinct()
        val ready = uses.zip(
            fetcher.parallel(uses) { use ->
                bound.computeIfAbsent(use.screen) { BoundScreen(target(it), fetcher, this) }
                    .bind(context.copy(params = use.params))
            },
        ).associate { (use, definition) -> (use.screen to use.params) to definition }
        return expand(screen) { ready.getValue(it.screen to it.params) }
    }

    private fun expand(screen: ScreenDefinition, with: (Component.Include) -> ScreenDefinition): ScreenDefinition {
        if (uses(screen).isEmpty()) return screen
        val values = screen.values.toMutableMap()
        val host = screen.host.toMutableMap()
        val plurals = screen.plurals.toMutableMap()
        fun walk(list: List<Component>): List<Component> = list.map { component ->
            if (component is Component.Include) {
                val target = with(component)
                target.values.forEach(values::putIfAbsent)
                target.host.forEach(host::putIfAbsent)
                target.plurals.forEach(plurals::putIfAbsent)
                Component.Column(target.components, modifier = component.modifier)
            } else {
                component.mapChildLists(::walk)
            }
        }
        val components = walk(screen.components)
        val error = walk(screen.error)
        return screen.copy(
            components = components,
            error = error,
            values = values,
            host = host,
            plurals = plurals,
        )
    }

    companion object {
        const val MAX_INCLUDE_DEPTH = 8
        const val MAX_INCLUDE_EXPANSIONS = 128
        const val MAX_EXPANDED_NODES = 2_000

        /** `(path, component)` of every [Component.Include] in [screen] (components and error, nested). */
        fun uses(screen: ScreenDefinition): List<Pair<String, Component.Include>> = buildList {
            fun walk(list: List<Component>, path: String) {
                list.forEachIndexed { i, c ->
                    val at = "$path[$i]"
                    if (c is Component.Include) add(at to c)
                    c.childLists().forEach { (field, children) -> walk(children, "$at.$field") }
                }
            }
            walk(screen.components, "components")
            walk(screen.error, "error")
        }

        private fun countComponents(screen: ScreenDefinition): Int {
            fun count(list: List<Component>): Int =
                list.sumOf { 1 + it.childLists().sumOf { (_, children) -> count(children) } }
            return count(screen.components) + count(screen.error)
        }
    }
}

/** The same component with every list of nested components replaced by [change] of it. */
private fun Component.mapChildLists(change: (List<Component>) -> List<Component>): Component = when (this) {
    is Component.Column -> copy(children = change(children))
    is Component.Row -> copy(children = change(children))
    is Component.ButtonGroup -> copy(children = change(children))
    is Component.Box -> copy(children = change(children))
    is Component.FitBox -> copy(children = change(children))
    is Component.Card -> copy(children = change(children))
    is Component.Flow -> copy(children = change(children))
    is Component.Grid -> copy(children = change(children))
    is Component.Carousel -> copy(children = change(children))
    is Component.Expandable -> copy(content = change(content))
    is Component.Tabs -> copy(tabs = tabs.map { it.copy(children = change(it.children)) })
    is Component.Repeat -> copy(template = change(template), empty = change(empty))
    else -> this
}
