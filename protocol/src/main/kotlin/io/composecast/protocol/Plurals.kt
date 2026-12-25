package io.composecast.protocol

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Plural forms (T-103, ADR 0075): `{{x | plural:'pl':'kontakt':'kontakty':'kontaktów'}}` is the form of a
 * word that fits the number `x` in a language.
 *
 * The rules are data, not code, because two places run them: the server for its own values (`Binder`) and
 * the phone for on-device ones, where the renderer compiles the same [Rule] into an RC expression. They are
 * the CLDR cardinal rules for whole numbers. The number is rounded and its sign ignored, so the form
 * matches what `round` shows next to it.
 */
public object Plurals {
    /** Whether `n` (or `n % mod`) lies in [from]..[to]; [negated] = lies outside. */
    public data class Test(val mod: Int?, val from: Int, val to: Int, val negated: Boolean = false)

    /**
     * One form: used when every test of any of its [cases] holds; the last form of a rule has no cases and
     * takes what is left. [name] is the CLDR category, [examples] some numbers that take it.
     */
    public data class Form(val name: String, val examples: String, val cases: List<List<Test>> = emptyList())

    /** The forms of a group of languages, in the order the filter's arguments give them. */
    public class Rule internal constructor(internal val languages: Set<String>, public val forms: List<Form>) {
        /** Index in [forms] of the form for [value]. */
        public fun indexOf(value: BigDecimal): Int {
            val n = value.abs().setScale(0, RoundingMode.HALF_UP).toBigInteger()
            fun holds(test: Test): Boolean {
                val x = test.mod?.let { n.mod(it.toBigInteger()) } ?: n
                return (x >= test.from.toBigInteger() && x <= test.to.toBigInteger()) != test.negated
            }
            val index = forms.indexOfFirst { form -> form.cases.any { case -> case.all(::holds) } }
            return if (index < 0) forms.lastIndex else index
        }
    }

    private fun n(from: Int, to: Int = from) = Test(null, from, to)

    private fun mod(mod: Int, from: Int, to: Int = from) = Test(mod, from, to)

    private fun notMod(mod: Int, from: Int, to: Int = from) = Test(mod, from, to, negated = true)

    private fun form(name: String, examples: String, vararg cases: List<Test>) = Form(name, examples, cases.toList())

    private fun rule(languages: String, vararg forms: Form) = Rule(languages.split(' ').toSet(), forms.toList())

    /** 1, 21, 31, 101 but not 11. */
    private val endsWithOne = listOf(mod(10, 1), notMod(100, 11))

    /** 2-4, 22-24 but not 12-14. */
    private val endsWithTwoToFour = listOf(mod(10, 2, 4), notMod(100, 12, 14))

    private val rules = listOf(
        rule("ja zh ko vi th id ms", form("other", "every number")),
        rule(
            "en de nl sv da nb nn no fi et it es ca gl eu pt-pt hu bg el tr az sq ka kk uz",
            form("one", "1", listOf(n(1))),
            form("other", "0, 2, 5"),
        ),
        rule("fr pt hy hi bn fa", form("one", "0, 1", listOf(n(0, 1))), form("other", "2, 5")),
        rule("is mk", form("one", "1, 21", endsWithOne), form("other", "0, 2, 11")),
        rule(
            "pl",
            form("one", "1", listOf(n(1))),
            form("few", "2-4, 22-24", endsWithTwoToFour),
            form("many", "0, 5-21, 25"),
        ),
        rule(
            "ru uk be",
            form("one", "1, 21", endsWithOne),
            form("few", "2-4, 22-24", endsWithTwoToFour),
            form("many", "0, 5-20, 25"),
        ),
        rule(
            "hr sr bs",
            form("one", "1, 21", endsWithOne),
            form("few", "2-4, 22-24", endsWithTwoToFour),
            form("other", "0, 5-20, 25"),
        ),
        rule(
            "cs sk",
            form("one", "1", listOf(n(1))),
            form("few", "2-4", listOf(n(2, 4))),
            form("other", "0, 5, 22"),
        ),
        rule(
            "ro",
            form("one", "1", listOf(n(1))),
            form("few", "0, 2-19, 101", listOf(n(0)), listOf(mod(100, 1, 19))),
            form("other", "20-100"),
        ),
        rule(
            "lt",
            form("one", "1, 21", listOf(mod(10, 1), notMod(100, 11, 19))),
            form("few", "2-9, 22", listOf(mod(10, 2, 9), notMod(100, 11, 19))),
            form("other", "0, 10-20"),
        ),
        rule(
            "lv",
            form("zero", "0, 10-20", listOf(mod(10, 0)), listOf(mod(100, 11, 19))),
            form("one", "1, 21", endsWithOne),
            form("other", "2-9, 22"),
        ),
        rule(
            "sl",
            form("one", "1, 101", listOf(mod(100, 1))),
            form("two", "2, 102", listOf(mod(100, 2))),
            form("few", "3-4, 103", listOf(mod(100, 3, 4))),
            form("other", "0, 5"),
        ),
        rule("he", form("one", "1", listOf(n(1))), form("two", "2", listOf(n(2))), form("other", "0, 3")),
        rule(
            "ar",
            form("zero", "0", listOf(n(0))),
            form("one", "1", listOf(n(1))),
            form("two", "2", listOf(n(2))),
            form("few", "3-10, 103", listOf(mod(100, 3, 10))),
            form("many", "11-99", listOf(mod(100, 11, 99))),
            form("other", "100-102"),
        ),
    )

    private val byLanguage: Map<String, Rule> = rules.flatMap { rule -> rule.languages.map { it to rule } }.toMap()

    /** Every language code the filter takes. */
    public val LANGUAGES: Set<String> = byLanguage.keys.toSortedSet()

    /** Most forms any language has. */
    internal val MAX_FORMS: Int = rules.maxOf { it.forms.size }

    /** The rule of [language] (`pl`, `pl-PL`, `pl_PL`), or null when it is not covered. */
    public fun rule(language: String): Rule? {
        val tag = language.lowercase().replace('_', '-')
        return byLanguage[tag] ?: byLanguage[tag.substringBefore('-')]
    }

    /** What is wrong with a `plural` [filter], or null. */
    internal fun problem(filter: FilterCall): String? {
        val language = filter.args.first()
        val rule = rule(language)
            ?: return "no plural rules for language '$language' (known: ${LANGUAGES.joinToString()})"
        val given = filter.args.size - 1
        if (given == rule.forms.size) return null
        val expected = rule.forms.joinToString("; ") { "${it.name}: ${it.examples}" }
        return "plural '$language' takes ${rule.forms.size} forms ($expected), was $given"
    }
}

/** A `plural` filter (T-103): its language and forms, and a number it can read. */
internal fun ScreenDefinition.pluralProblem(e: Template.Expression, f: FilterCall): String? {
    val hostName = (e.path.singleOrNull() as? PathStep.Key)?.name
    return when {
        e.filters.any { it !== f && it.name in ON_DEVICE_NUMBER_FILTERS } ->
            "'plural' gives a word and rounds the number itself; show the number in its own {{ }}"
        e.root == Roots.HOST && HostLists.expand(host)[hostName]?.type == HostType.Text ->
            "'plural' needs a float host variable, '$hostName' is text"
        else -> Plurals.problem(f)
    }
}
