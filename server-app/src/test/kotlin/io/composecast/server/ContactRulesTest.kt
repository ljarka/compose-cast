package io.composecast.server

import io.composecast.protocol.Action
import io.composecast.protocol.Component
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * T-085 follow-up: the address book forms carry their validation rules in the `saveContact` event
 * (`rule.<field>` regex for the trimmed value, `error.<field>`), so the app validates generically.
 * Same check as the sample's `FormRules`: whole-value match of the trimmed value.
 */
class ContactRulesTest {
    private val screens = demoScreens().definitions()

    private fun saveArgs(country: String): Map<String, String> {
        fun find(list: List<Component>): Action.Event? = list.firstNotNullOfOrNull { c ->
            (c as? Component.Button)?.action as? Action.Event
                ?: c.childLists().firstNotNullOfOrNull { (_, children) -> find(children) }
        }
        return checkNotNull(find(screens.getValue("contact-new-$country").components)).args
    }

    private fun errors(country: String, form: Map<String, String>): Set<String> {
        val args = saveArgs(country)
        return args.keys.filter { it.startsWith("rule.") }.map { it.removePrefix("rule.") }.filterNot { field ->
            Regex(args.getValue("rule.$field")).matches(form[field].orEmpty().trim())
        }.toSet()
    }

    private val valid = mapOf(
        "pl" to mapOf(
            "name" to "Ada Kowalska",
            "phone" to "+48 600 100 200",
            "street" to "Marszałkowska",
            "house" to "10A",
            "extra" to "5",
            "postal" to "00-950",
            "city" to "Warszawa",
        ),
        "fr" to mapOf(
            "name" to "Jeanne Dupont",
            "phone" to "+33 6 12 34 56 78",
            "street" to "Rue de Rivoli",
            "house" to "10 bis",
            "extra" to "Bâtiment B",
            "postal" to "75001",
            "city" to "Paris",
        ),
        "nl" to mapOf(
            "name" to "Anouk Bakker",
            "phone" to "+31 6 87654321",
            "street" to "Oudegracht",
            "house" to "158",
            "extra" to "b",
            "postal" to "3511 az",
            "city" to "Utrecht",
        ),
    )

    @Test
    fun `every rule has a message and every field a rule`() {
        listOf("pl", "fr", "nl").forEach { country ->
            val args = saveArgs(country)
            val ruled = args.keys.filter { it.startsWith("rule.") }.map { it.removePrefix("rule.") }.toSet()
            assertEquals(setOf("name", "phone", "street", "house", "extra", "postal", "city"), ruled, country)
            ruled.forEach { assertTrue(args["error.$it"].orEmpty().isNotBlank(), "$country error.$it") }
            assertEquals("{{inputs.phone}}", args["phone"], country)
        }
    }

    @Test
    fun `valid addresses pass, an empty optional extra passes`() {
        valid.forEach { (country, form) ->
            assertEquals(emptySet(), errors(country, form), country)
            assertEquals(emptySet(), errors(country, form + ("extra" to "")), "$country without extra")
        }
    }

    @Test
    fun `country rules reject other countries' formats and blanks`() {
        assertEquals(
            setOf("phone", "postal"),
            errors(
                "nl",
                valid.getValue("nl") + mapOf("phone" to "+48 600 100 200", "postal" to "12345"),
            ),
        )
        assertEquals(
            setOf("postal", "house"),
            errors(
                "pl",
                valid.getValue("pl") + mapOf("postal" to "1012 AB", "house" to "10 bis"),
            ),
        )
        assertEquals(
            setOf("postal", "extra"),
            errors(
                "fr",
                valid.getValue("fr") + mapOf("postal" to "00-950", "extra" to "x".repeat(39)),
            ),
        )
        assertEquals(
            setOf("name", "street", "city"),
            errors(
                "pl",
                valid.getValue("pl") + mapOf("name" to " ", "street" to "", "city" to "  "),
            ),
        )
    }
}
