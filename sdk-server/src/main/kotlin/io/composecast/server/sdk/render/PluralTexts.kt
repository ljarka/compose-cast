package io.composecast.server.sdk.render

import androidx.compose.remote.creation.dsl.RcFloat
import androidx.compose.remote.creation.dsl.RcScope
import androidx.compose.remote.creation.dsl.RcText
import androidx.compose.remote.creation.dsl.floor
import androidx.compose.remote.creation.dsl.ifElse
import io.composecast.protocol.FilterCall
import io.composecast.protocol.Plurals

private const val HALF = 0.5f

/**
 * The form of a `plural` [filter] that fits [value], picked by the player (T-103, ADR 0075): a text list
 * and a `TextLookup` whose index is the language's [Plurals.Rule] as float expressions. A new value from
 * the app or a slider picks the form again without a request.
 *
 * In `global { }`, so the index is known before the first layout. Every step is flushed: an RC expression
 * holds at most 32 entries (`Limits.MAX_EXPRESSION_SIZE`).
 */
internal fun RcScope.pluralText(value: RcFloat, filter: FilterCall): RcText {
    val rule = checkNotNull(Plurals.rule(filter.args.first())) { "unknown plural language '${filter.args.first()}'" }
    val forms = filter.args.drop(1)
    if (forms.size == 1) return remoteText(forms.single())
    return global {
        val zero = remoteFloat(0f)
        val one = remoteFloat(1f)
        // Rounded half up, as Plurals.Rule.indexOf does on the server.
        val n = floor(value.abs() + HALF).flush()
        val remainders = mutableMapOf<Int, RcFloat>()

        fun holds(test: Plurals.Test): RcFloat {
            val x = test.mod?.let { mod -> remainders.getOrPut(mod) { (n % mod.toFloat()).flush() } } ?: n
            // Whole x, so the product is above 0 exactly inside from..to.
            val inside = (x - (test.from - HALF)) * ((x * -1f) + (test.to + HALF))
            return (if (test.negated) ifElse(inside, zero, one) else ifElse(inside, one, zero)).flush()
        }

        var index = remoteFloat(rule.forms.lastIndex.toFloat())
        // From the last form to the first, so an earlier form wins, as in Plurals.Rule.indexOf.
        for (i in rule.forms.lastIndex - 1 downTo 0) {
            val any = rule.forms[i].cases
                .map { case -> case.map(::holds).reduce { a, b -> (a * b).flush() } }
                .reduce { a, b -> (a + b).flush() }
            index = ifElse(any, remoteFloat(i.toFloat()), index).flush()
        }
        textLookup(remoteArrayOf(*forms.toTypedArray()), index)
    }
}
