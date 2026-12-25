package io.composecast.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** T-103: which form a number takes in each language, and what the validation says about a wrong filter. */
class PluralsTest {

    private fun forms(language: String, vararg numbers: String): String {
        val rule = checkNotNull(Plurals.rule(language))
        return numbers.joinToString(" ") { rule.forms[rule.indexOf(it.toBigDecimal())].name }
    }

    @Test
    fun `numbers take the CLDR form of their language`() {
        assertEquals("other one other other", forms("en", "0", "1", "2", "21"))
        assertEquals("one one other", forms("fr", "0", "1", "2"))
        assertEquals("one other", forms("pt-BR", "0", "2"))
        assertEquals("other one", forms("pt-PT", "0", "1"))
        assertEquals("many one few few many many many few many", forms("pl", *"0 1 2 4 5 12 21 22 112".split()))
        assertEquals("many one few many many one few many", forms("ru", *"0 1 2 5 11 21 22 111".split()))
        assertEquals("other one few other other", forms("cs", *"0 1 4 5 22".split()))
        assertEquals("few one few few other few other", forms("ro", *"0 1 2 19 20 101 120".split()))
        assertEquals("other one few other other one few", forms("lt", *"0 1 9 10 11 21 22".split()))
        assertEquals("zero one other zero zero one zero", forms("lv", *"0 1 2 10 11 21 111".split()))
        assertEquals("other one two few few other one", forms("sl", *"0 1 2 3 4 5 101".split()))
        assertEquals(
            "zero one two few few many many other other few",
            forms("ar", *"0 1 2 3 10 11 99 100 102 103".split()),
        )
        assertEquals("other other", forms("ja", "1", "2"))
    }

    @Test
    fun `the number is rounded half up without its sign, as round shows it`() {
        assertEquals("one few one few", forms("pl", "1.4", "1.5", "-1", "-2"))
        assertEquals("many", forms("pl", "100000000000000000000"))
    }

    @Test
    fun `the examples of every form take that form`() {
        Plurals.LANGUAGES.forEach { language ->
            val rule = checkNotNull(Plurals.rule(language))
            rule.forms.filter { it.examples.first().isDigit() }.forEach { form ->
                form.examples.split(", ").forEach { example ->
                    val from = example.substringBefore('-').toInt()
                    for (n in from..example.substringAfter('-').toInt()) {
                        assertEquals(form.name, forms(language, "$n"), "$language $n")
                    }
                }
            }
        }
        assertNull(Plurals.rule("xx"))
    }

    @Test
    fun `a wrong plural filter is refused with the forms the language needs`() {
        fun problems(text: String) = ScreenDefinition(
            id = "s",
            components = listOf(Component.Text(text)),
            params = mapOf("n" to ParamSpec("1")),
            values = mapOf("v" to ScreenValue()),
            host = mapOf(
                "f" to HostVariable(HostType.Float, "0"),
                "t" to HostVariable(HostType.Text, ""),
                "l" to HostVariable(HostType.List, fields = listOf("name"), size = 2),
            ),
        ).problems()

        fun refused(text: String, reason: String) =
            assertTrue(problems(text).any { "components[0].text" in it && reason in it }, "$text: ${problems(text)}")

        val pl = "plural:'pl':'kontakt':'kontakty':'kontaktów'"
        listOf("params.n", "values.v", "host.f", "host.l__count").forEach {
            assertEquals(emptyList(), problems("{{$it | round}} {{$it | $pl}}"), it)
        }
        refused("{{host.f | plural:'pl':'kontakt':'kontakty'}}", "takes 3 forms (one: 1; few: 2-4, 22-24; many:")
        refused("{{params.n | plural:'xx':'a':'b'}}", "no plural rules for language 'xx'")
        refused("{{host.t | $pl}}", "needs a float host variable")
        refused("{{values.v | round | $pl}}", "show the number in its own")
        refused("{{device.now | $pl}}", "not 'plural'")
    }

    private fun String.split() = split(" ").toTypedArray()
}
