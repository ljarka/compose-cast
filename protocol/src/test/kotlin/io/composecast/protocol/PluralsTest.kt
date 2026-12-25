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

    private val polish = PluralForms("pl", one = "kontakt", few = "kontakty", many = "kontaktów")

    private fun screen(text: String, forms: PluralForms = polish) = ScreenDefinition(
        id = "s",
        components = listOf(Component.Text(text)),
        params = mapOf("n" to ParamSpec("1")),
        plurals = mapOf("kontakty" to forms),
        values = mapOf("v" to ScreenValue()),
        host = mapOf(
            "f" to HostVariable(HostType.Float, "0"),
            "t" to HostVariable(HostType.Text, ""),
            "l" to HostVariable(HostType.List, fields = listOf("name"), size = 2),
        ),
    )

    @Test
    fun `the plural filter reads numbers and names a declared word`() {
        listOf("params.n", "values.v", "host.f", "host.l__count").forEach {
            assertEquals(emptyList(), screen("{{$it | round}} {{$it | plural:kontakty}}").problems(), it)
        }

        fun refused(text: String, reason: String) {
            val problems = screen(text).problems()
            assertTrue(problems.any { "components[0].text" in it && reason in it }, "$text: $problems")
        }
        refused("{{host.f | plural:contacts}}", "unknown plural 'contacts' (declare it in \"plurals\")")
        refused("{{host.t | plural:kontakty}}", "needs a float host variable")
        refused("{{values.v | round | plural:kontakty}}", "show the number in its own")
        refused("{{device.now | plural:kontakty}}", "not 'plural'")
    }

    @Test
    fun `a word needs exactly the forms of its language`() {
        fun refused(forms: PluralForms, problem: String) {
            val problems = screen("a", forms).problems()
            assertTrue(problems.any { it.startsWith("plurals.kontakty") && problem in it }, "$forms: $problems")
        }
        refused(polish.copy(few = null), ".few: 'pl' needs this form (numbers like 2-4, 22-24)")
        refused(polish.copy(other = "kontaktu"), ".other: 'pl' has no such form (it has one, few, many)")
        refused(polish.copy(language = "xx"), ".language: no plural rules for 'xx'")
        refused(polish.copy(one = "{{params.n}}"), ".one: a form is plain text")
    }

    @Test
    fun `plurals keep their JSON form`() {
        val json = """{"id":"s","plurals":{"items":{"language":"en","one":"item","other":"items"}}}"""
        val decoded = ScreenJson.decode(json, "s.json")
        assertEquals(PluralForms("en", one = "item", other = "items"), decoded.plurals["items"])
        assertEquals(decoded, ScreenJson.decode(ScreenJson.encode(decoded), "s.json"))
    }

    private fun String.split() = split(" ").toTypedArray()
}
