package io.composecast.server.sdk.render

import androidx.compose.remote.creation.dsl.RcFloat
import androidx.compose.remote.creation.dsl.RcScope
import androidx.compose.remote.creation.dsl.RcText
import io.composecast.protocol.HostLists
import io.composecast.protocol.HostType
import io.composecast.protocol.PathStep
import io.composecast.protocol.Roots
import io.composecast.protocol.ScreenDefinition
import io.composecast.protocol.Template

/**
 * Host-owned variables (`screen.host`, T-068, ADR 0042): one named `USER:` RC variable per entry,
 * declared at document level (behavior 18) so the app's `ComposeCastHostState` writes them in
 * place without a refetch (behavior 26). Defaults are literals; the app overrides on the device.
 * Types are float/text in v1: alpha25's DSL has no int→float text cast (separate variable maps).
 */
internal class HostStates private constructor(private val entries: Map<String, BoundHost>) {
    internal class BoundHost(val rcFloat: RcFloat?, val rcText: RcText?)

    operator fun get(name: String): BoundHost? = entries[name]

    companion object {
        val EMPTY = HostStates(emptyMap())

        fun allocate(scope: RcScope, screen: ScreenDefinition): HostStates {
            if (screen.host.isEmpty()) return EMPTY
            val entries = linkedMapOf<String, BoundHost>()
            scope.global {
                // Host lists (T-085) arrive as their cells + count: the same named variables.
                HostLists.expand(screen.host).forEach { (name, spec) ->
                    val full = "USER:$name"
                    entries[name] = when (spec.type) {
                        HostType.Float -> BoundHost(remoteNamedFloat(full, spec.default.toFloatOrNull() ?: 0f), null)
                        HostType.Text -> BoundHost(null, remoteNamedText(full, spec.default))
                        HostType.List -> error("host list '$name' must be expanded")
                    }
                }
            }
            return HostStates(entries)
        }
    }
}

/**
 * The RC value an [io.composecast.protocol.Action.Event] carries (`value` binding): a single
 * `{{values.x}}` / `{{host.x}}` expression, or null (the event travels without a value).
 */
internal fun resolveEventValue(env: RenderEnv, raw: String): Any? {
    if (!Template.hasBindings(raw)) return null
    val expr = Template.parse(raw).parts.singleOrNull() as? Template.Expression ?: return null
    val name = (expr.path.singleOrNull() as? PathStep.Key)?.name ?: return null
    return when (expr.root) {
        Roots.VALUES -> env.values[name]?.rcFloat
        Roots.HOST -> env.host[name]?.let { it.rcFloat ?: it.rcText }
        Roots.INPUTS -> env.inputs[name]
        else -> null
    }
}
