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

    /** What is wrong with the includes of [screen], also inside the screens it includes; empty when valid. */
    fun problems(screen: ScreenDefinition): List<String> {
        if (uses(screen).isEmpty()) return emptyList()
        return useProblems(screen, listOf(screen.id)).ifEmpty {
            // Only together it shows that e.g. two screens name a text field alike or nest too deep.
            (declarationProblems(screen) + outline(screen).contentProblems()).map { "with its included screens: $it" }
        }
    }

    /** Throws [IllegalArgumentException] listing [problems], if any. */
    fun requireValid(screen: ScreenDefinition) {
        val problems = problems(screen)
        require(problems.isEmpty()) { "Screen '${screen.id}': ${problems.joinToString("; ")}" }
    }

    private fun useProblems(screen: ScreenDefinition, chain: List<String>): List<String> =
        uses(screen).flatMap { (at, use) ->
            val target = find(use.screen)
            when {
                use.screen in chain -> listOf("$at.screen: ${(chain + use.screen).joinToString(" includes ")}")
                target == null -> listOf("$at.screen: unknown screen '${use.screen}'")
                else -> paramProblems(target, use, at) +
                    useProblems(target, chain + target.id).map { "$at (screen '${target.id}'): $it" }
            }
        }

    private fun paramProblems(target: ScreenDefinition, use: Component.Include, at: String): List<String> =
        (use.params.keys - target.params.keys).map { "$at.params.$it: screen '${target.id}' has no such param" } +
            target.params.filter { (name, spec) -> spec.default == null && name !in use.params }
                .map { (name, _) -> "$at.params: screen '${target.id}' needs '$name'" }

    /** The document has one set of values, host variables and plurals, so a shared name must mean the same. */
    private fun declarationProblems(screen: ScreenDefinition): List<String> {
        val screens = withIncluded(screen).distinct()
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

    private fun withIncluded(screen: ScreenDefinition): List<ScreenDefinition> =
        listOf(screen) + included(screen).flatMap(::withIncluded)

    private fun included(screen: ScreenDefinition): List<ScreenDefinition> =
        uses(screen).map { it.second.screen }.distinct().map(::target)

    private fun target(id: String): ScreenDefinition = requireNotNull(find(id)) { "Unknown included screen '$id'" }

    /** Whether [screen] and everything it includes is the same for every request. */
    fun isStatic(screen: ScreenDefinition): Boolean = !screen.isBound && included(screen).all(::isStatic)

    /** [screen] with the included screens in it as they were written, bindings not filled in. */
    fun outline(screen: ScreenDefinition): ScreenDefinition = expand(screen) { outline(target(it.screen)) }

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
