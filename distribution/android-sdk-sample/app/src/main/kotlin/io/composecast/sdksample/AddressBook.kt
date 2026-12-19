package io.composecast.sdksample

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import io.composecast.android.ComposeCastClient
import io.composecast.android.ComposeCastFlow
import io.composecast.android.ComposeCastHostState
import io.composecast.android.ComposeCastUiState
import io.composecast.android.rememberComposeCastHostState
import io.composecast.android.rememberComposeCastNavigator
import io.composecast.protocol.Action

/**
 * Address book (T-085, docs/guides/android-sdk.md → "Lists of on-device data"). Contacts live
 * only in this app (here in memory; Room in a real app). The server screens `contacts`,
 * `contact-new-{pl,fr,nl}` and `contact-detail` render the layout; the app fills the host list
 * `contacts`, validates the shipping address per country and answers with host variables — no contact value
 * is ever sent to the server.
 */
/** Everything a courier needs to deliver a parcel to this contact. */
data class Contact(
    val name: String,
    val phone: String,
    val street: String,
    val house: String,
    /** PL apartment, FR address line 2, NL house-number addition; may be empty. */
    val extra: String,
    val postal: String,
    val city: String,
    val country: String,
) {
    /** The shipping label in the country's usual order. */
    fun label(): String = when (country) {
        "PL" -> listOf("ul. $street $house${extra.ifNotBlank { "/$it" }}", "$postal $city", "Polska")
        "FR" -> listOf("$house $street", extra, "$postal ${city.uppercase()}", "France")
        else -> listOf("$street $house${extra.ifNotBlank { "-$it" }}", "$postal $city", "Nederland")
    }.filter { it.isNotBlank() }.joinToString("\n")
}

private inline fun String.ifNotBlank(f: (String) -> String): String = if (isBlank()) "" else f(this)

/** Contacts of this app session; a real app reads them from its database. */
class ContactStore {
    val contacts = mutableStateListOf(
        Contact("Ada Kowalska", "+48 600 100 200", "Marszałkowska", "10A", "5", "00-950", "Warszawa", "PL"),
        Contact("Jeanne Dupont", "+33 6 12 34 56 78", "Rue de Rivoli", "10 bis", "", "75001", "Paris", "FR"),
        Contact("Joost de Vries", "+31 6 12345678", "Damrak", "1", "A", "1012 AB", "Amsterdam", "NL"),
    )

    fun add(contact: Contact) {
        contacts.add(contact)
        contacts.sortBy { it.name.lowercase() }
    }
}

/** Per-country field rules; the server form shows the matching keyboard, filter and length. */
object ContactRules {
    val FIELDS: List<String> = listOf("name", "phone", "street", "house", "extra", "postal", "city")

    private val phone = mapOf(
        "PL" to Regex("""(\+48)?\d{9}"""),
        "FR" to Regex("""(\+33|0)[1-9]\d{8}"""),
        "NL" to Regex("""(\+31|0)\d{9}"""),
    )
    private val house = mapOf(
        "PL" to Regex("""\d{1,4}[A-Z]?"""),
        "FR" to Regex("""\d{1,4}( ?(BIS|TER|QUATER|[A-Z]))?"""),
        "NL" to Regex("""\d{1,5}"""),
    )
    private val extra = mapOf(
        "PL" to Regex("""\d{1,4}[A-Z]?"""),
        "FR" to Regex(""".{1,38}"""),
        "NL" to Regex("""[A-Z0-9]{1,4}"""),
    )
    private val postal = mapOf(
        "PL" to Regex("""\d{2}-\d{3}"""),
        "FR" to Regex("""\d{5}"""),
        "NL" to Regex("""\d{4} ?[A-Z]{2}"""),
    )
    private val houseExample = mapOf("PL" to "10A", "FR" to "10 bis", "NL" to "1")
    private val extraMessage = mapOf(
        "PL" to "Apartment number like 5",
        "FR" to "At most 38 characters",
        "NL" to "Addition like A (letters or digits)",
    )
    private val postalExample = mapOf("PL" to "00-950", "FR" to "75001", "NL" to "1012 AB")

    /** Field → message for every invalid field of [form] (args of the `saveContact` event). */
    fun validate(country: String, form: Map<String, String>): Map<String, String> = buildMap {
        fun value(field: String) = form[field].orEmpty().trim()
        if (value("name").length < 2) put("name", "Enter the recipient's name")
        if (phone[country]?.matches(value("phone").replace(" ", "").replace("-", "")) != true) {
            put("phone", "Not a valid $country phone number")
        }
        if (value("street").length < 2) put("street", "Enter the street")
        if (house[country]?.matches(value("house").uppercase()) != true) put("house", "Like ${houseExample[country]}")
        val extraValue = value("extra").let { if (country == "FR") it else it.uppercase() }
        if (extraValue.isNotEmpty() &&
            extra[country]?.matches(extraValue) != true
        ) {
            put("extra", extraMessage.getValue(country))
        }
        if (postal[country]?.matches(value("postal").uppercase()) != true) {
            put("postal", "Postal code like ${postalExample[country]}")
        }
        if (value("city").isBlank()) put("city", "Enter the city")
    }
}

/** The address book as one [ComposeCastFlow]: list → form / detail, all driven from native state. */
@Composable
fun AddressBookTab(client: ComposeCastClient, store: ContactStore, onTitle: (String) -> Unit) {
    val navigator = rememberComposeCastNavigator(startScreen = "contacts")
    val host = rememberComposeCastHostState()
    // The list window holds 200 rows (HostLists.MAX_SIZE); page or filter here for more.
    val contacts = store.contacts.toList()
    LaunchedEffect(contacts) {
        host.setList(
            "contacts",
            contacts.take(200).map {
                mapOf("name" to it.name, "phone" to it.phone, "city" to it.city, "cc" to it.country)
            },
        )
    }
    ComposeCastFlow(
        client = client,
        navigator = navigator,
        modifier = Modifier.fillMaxSize(),
        hostState = host,
        onAction = { action ->
            if (action is Action.Navigate && action.screen.startsWith("contact-new-")) {
                ContactRules.FIELDS.forEach { host["err_$it"] = "" } // a fresh form shows no old errors
                return@ComposeCastFlow false // the flow pushes the form
            }
            if (action !is Action.Event) return@ComposeCastFlow false
            when (action.name) {
                "openContact" -> {
                    val contact = action.args["i"]?.toIntOrNull()?.let { contacts.getOrNull(it) }
                    if (contact != null) {
                        host.showDetail(contact)
                        navigator.navigate("contact-detail")
                    }
                    true
                }
                "saveContact" -> {
                    val country = action.args["country"].orEmpty()
                    val errors = ContactRules.validate(country, action.args)
                    ContactRules.FIELDS.forEach { host["err_$it"] = errors[it].orEmpty() }
                    if (errors.isEmpty()) {
                        val a = action.args.mapValues { it.value.trim() }
                        store.add(
                            Contact(
                                name = a["name"].orEmpty(),
                                phone = a["phone"].orEmpty(),
                                street = a["street"].orEmpty(),
                                house = a["house"].orEmpty().uppercase().let {
                                    if (country ==
                                        "FR"
                                    ) {
                                        it.lowercase()
                                    } else {
                                        it
                                    }
                                },
                                extra = a["extra"].orEmpty().let { if (country == "FR") it else it.uppercase() },
                                postal = a["postal"].orEmpty().uppercase(),
                                city = a["city"].orEmpty(),
                                country = country,
                            ),
                        )
                        navigator.pop()
                    }
                    true
                }
                else -> false
            }
        },
        onStateChanged = { state -> if (state is ComposeCastUiState.Ready) onTitle(state.screen.title) },
    )
}

private fun ComposeCastHostState.showDetail(contact: Contact) {
    this["detail_name"] = contact.name
    this["detail_phone"] = contact.phone
    this["detail_address"] = contact.label()
}

/** One store per app process (the sample has no database). */
@Composable
fun rememberContactStore(): ContactStore = remember { ContactStore() }
