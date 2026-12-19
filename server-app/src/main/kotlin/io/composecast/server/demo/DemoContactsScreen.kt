package io.composecast.server.demo

import io.composecast.protocol.Action
import io.composecast.protocol.Alignment
import io.composecast.protocol.ButtonVariant
import io.composecast.protocol.Capitalization
import io.composecast.protocol.Dimension
import io.composecast.protocol.HostType
import io.composecast.protocol.ImeAction
import io.composecast.protocol.InputFilter
import io.composecast.protocol.KeyboardType
import io.composecast.protocol.Modifier
import io.composecast.protocol.Padding
import io.composecast.protocol.ScrollDirection
import io.composecast.protocol.Semantics
import io.composecast.server.sdk.ComponentsBuilder
import io.composecast.server.sdk.RegistryBuilder

/**
 * Address book demo (T-085): contacts live **only on the phone**. The server sends the list's
 * layout (a `repeat` over the host list `contacts`), the shipping-address forms per country and the
 * detail screen; the app fills the rows (`ComposeCastHostState.setList`), validates the forms and
 * shows field errors through host variables. No contact value is ever sent to the server.
 */
internal fun RegistryBuilder.contactsScreens() {
    screen("contacts") {
        padding = Padding(16)
        title = "Address book"
        hostList("contacts", listOf("name", "phone", "city", "cc"), size = 200)
        column(modifier = Modifier(scroll = ScrollDirection.Vertical), spacing = 8) {
            text(
                "RC primitives: a host list = 200 rows of named USER: cells the app fills in place; rows past " +
                    "contacts__count hide (showIf on a host float). Contacts never leave the phone.",
                style = "caption",
            )
            text("{{host.contacts__count | round}} contacts", style = "h2")
            row(spacing = 8) {
                COUNTRIES.forEach { country ->
                    button(
                        "+ ${country.code}",
                        Action.Navigate("contact-new-${country.code.lowercase()}"),
                        variant = ButtonVariant.Outlined,
                        modifier = Modifier(weight = 1f),
                    )
                }
            }
            repeat("host.contacts", alias = "c", empty = {
                text("No contacts yet. Add one: it is stored only on this phone.", style = "body")
            }) {
                // No semantics description: screen readers read the row's own (on-device) texts.
                card(modifier = Modifier(action = Action.Event("openContact", mapOf("i" to "{{\$index}}")))) {
                    row(spacing = 12, verticalAlignment = Alignment.Center) {
                        text("{{c.cc}}", style = "h3", modifier = Modifier(width = Dimension.Dp(36)))
                        column {
                            text("{{c.name}}", style = "body")
                            text("{{c.phone}} · {{c.city}}", style = "caption")
                        }
                    }
                }
            }
        }
    }
    COUNTRIES.forEach { contactForm(it) }
    screen("contact-detail") {
        padding = Padding(16)
        title = "Contact"
        host("detail_name", HostType.Text, "")
        host("detail_phone", HostType.Text, "")
        host("detail_address", HostType.Text, "")
        text("{{host.detail_name}}", style = "h1")
        spacer(8)
        text("{{host.detail_phone}}", style = "h3")
        spacer(8)
        card {
            text("Shipping label", style = "caption")
            spacer(4)
            text("{{host.detail_name}}", style = "body")
            text("{{host.detail_address}}", style = "body")
        }
        spacer(8)
        text("Shown from the phone's own database through host variables.", style = "caption")
    }
}

/**
 * A country's shipping-address form: everything a courier needs (recipient, phone, street, house
 * number, apartment / address line 2, postal code, city). The app validates with the same rules.
 */
private class Country(
    val code: String,
    val name: String,
    val phoneHint: String,
    val streetHint: String,
    val houseHint: String,
    val extraLabel: String,
    val extraHint: String,
    val postalHint: String,
    val postalKeyboard: KeyboardType,
    val postalFilter: InputFilter,
    val postalLength: Int,
)

private val COUNTRIES = listOf(
    Country(
        "PL", "Poland", "+48 600 100 200", "Marszałkowska", "10A", "Apartment (optional)", "5",
        "00-950", KeyboardType.Text, InputFilter.None, 6,
    ),
    Country(
        "FR", "France", "+33 6 12 34 56 78", "Rue de Rivoli", "10 bis", "Address line 2 (optional)",
        "Bâtiment B, 3e étage", "75001", KeyboardType.Number, InputFilter.Digits, 5,
    ),
    Country(
        "NL", "Netherlands", "+31 6 12345678", "Damrak", "1", "Addition (optional)", "A",
        "1012 AB", KeyboardType.Text, InputFilter.None, 7,
    ),
)

/** Field names of the form, its `saveContact` event args and its `err_<field>` host variables. */
private val FORM_FIELDS = listOf("name", "phone", "street", "house", "extra", "postal", "city")

private fun RegistryBuilder.contactForm(country: Country) {
    screen("contact-new-${country.code.lowercase()}") {
        padding = Padding(16)
        title = "New contact (${country.name})"
        FORM_FIELDS.forEach { host("err_$it", HostType.Text, "") }
        column(modifier = Modifier(scroll = ScrollDirection.Vertical)) {
            field("name", "Recipient", "Jan Kowalski", capitalization = Capitalization.Words)
            field("phone", "Phone", country.phoneHint, keyboard = KeyboardType.Phone)
            row(spacing = 8) {
                column(modifier = Modifier(weight = 2f)) {
                    field("street", "Street", country.streetHint, capitalization = Capitalization.Words)
                }
                column(modifier = Modifier(weight = 1f)) {
                    field("house", "House no.", country.houseHint, capitalization = Capitalization.Characters)
                }
            }
            field("extra", country.extraLabel, country.extraHint, capitalization = Capitalization.Sentences)
            field(
                "postal",
                "Postal code",
                country.postalHint,
                keyboard = country.postalKeyboard,
                filter = country.postalFilter,
                maxLength = country.postalLength,
                capitalization = Capitalization.Characters,
            )
            field("city", "City", "", capitalization = Capitalization.Words)
            spacer(8)
            button(
                "Save",
                Action.Event(
                    "saveContact",
                    mapOf("country" to country.code) + FORM_FIELDS.associateWith { "{{inputs.$it}}" },
                ),
            )
        }
    }
}

private fun ComponentsBuilder.field(
    name: String,
    label: String,
    hint: String,
    keyboard: KeyboardType = KeyboardType.Text,
    filter: InputFilter = InputFilter.None,
    maxLength: Int? = null,
    capitalization: Capitalization = Capitalization.None,
) {
    text(label, style = "caption")
    textField(
        name,
        placeholder = hint.ifEmpty { label },
        keyboard = keyboard,
        imeAction = ImeAction.Next,
        maxLength = maxLength,
        filter = filter,
        capitalization = capitalization,
        // Distinct from the visible label, so screen readers and UI tests find the input itself.
        modifier = Modifier(semantics = Semantics(description = "$label field")),
    )
    text("{{host.err_$name}}", style = "caption", color = "#B3261E")
    spacer(8)
}
