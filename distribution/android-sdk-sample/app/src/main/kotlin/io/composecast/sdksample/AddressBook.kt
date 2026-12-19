package io.composecast.sdksample

import android.util.Log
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
 * `contacts`, validates the shipping address with the rules the server sent along (`FormRules`) and
 * answers with host variables — no contact value
 * is ever sent to the server.
 */
/** Form fields of the server's `contact-new-*` screens (`err_<field>` host variables). */
private val CONTACT_FIELDS = listOf("name", "phone", "street", "house", "extra", "postal", "city")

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

/**
 * Validates a form event against the rules the **server** sent with it: for every
 * `rule.<field>` arg (a regex), the trimmed `<field>` value must match it whole, else
 * `error.<field>` is the message. The app holds no per-country rules: a new country or a changed
 * rule is a server change only (docs/guides/android-sdk.md → "Lists of on-device data").
 */
object FormRules {
    /** Fields that have a rule in [args]. */
    fun fields(args: Map<String, String>): List<String> =
        args.keys.filter { it.startsWith("rule.") }.map { it.removePrefix("rule.") }

    /** Field → message for every value of [args] that breaks its rule. */
    fun validate(args: Map<String, String>): Map<String, String> = fields(args).mapNotNull { field ->
        val regex = try {
            Regex(args.getValue("rule.$field"))
        } catch (e: IllegalArgumentException) { // PatternSyntaxException: a bad rule from the server
            Log.w("FormRules", "Invalid rule for '$field'", e)
            return@mapNotNull null
        }
        val value = args[field].orEmpty().trim()
        if (regex.matches(value)) null else field to (args["error.$field"] ?: "Invalid value")
    }.toMap()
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
                CONTACT_FIELDS.forEach { host["err_$it"] = "" } // a fresh form shows no old errors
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
                    val errors = FormRules.validate(action.args) // rules came with the event
                    FormRules.fields(action.args).forEach { host["err_$it"] = errors[it].orEmpty() }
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
