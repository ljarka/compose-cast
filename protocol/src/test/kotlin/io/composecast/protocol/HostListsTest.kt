package io.composecast.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** T-085: host lists (`"type": "list"`), `repeat` over `host.<list>` and `showIf.host`. */
class HostListsTest {

    private val contacts = HostVariable(HostType.List, fields = listOf("name", "phone"), size = 3)

    private fun repeat(vararg template: Component, empty: List<Component> = emptyList(), limit: Int? = null) =
        Component.Repeat(RepeatItems.Path("host.contacts"), "c", limit, template.toList(), empty)

    private fun screen(vararg components: Component, host: Map<String, HostVariable> = mapOf("contacts" to contacts)) =
        ScreenDefinition(id = "contacts", host = host, components = components.toList())

    private fun problems(screen: ScreenDefinition) = screen.problems().also { println(it) }

    @Test
    fun `a host list round-trips through JSON and is valid`() {
        val screen = screen(
            repeat(
                Component.Text(
                    "{{c.name}} {{c.phone}}",
                    modifier = Modifier(action = Action.Event("open", mapOf("i" to "{{\$index}}"))),
                ),
                empty = listOf(Component.Text("No contacts")),
            ),
            Component.Text("{{host.contacts__count | round}} contacts"),
        )
        assertEquals(emptyList(), problems(screen))
        val json = ScreenJson.encode(screen)
        assertTrue("\"type\": \"list\"" in json || "\"type\":\"list\"" in json, json)
        assertEquals(screen, ScreenJson.decode(json, "test"))
    }

    @Test
    fun `expand gives one text variable per cell and a float count`() {
        val expanded = HostLists.expand(mapOf("contacts" to contacts, "user" to HostVariable()))
        assertEquals(3 * 2 + 1 + 1, expanded.size)
        assertEquals(HostVariable(HostType.Text, ""), expanded["contacts_2_phone"])
        assertEquals(HostVariable(HostType.Float, "0"), expanded["contacts__count"])
        assertEquals(HostVariable(), expanded["user"])
    }

    @Test
    fun `list declarations are checked`() {
        val bad = HostVariable(HostType.List, default = "x", fields = listOf("name", "name", "bad name"), size = 500)
        val problems = problems(screen(host = mapOf("contacts" to bad, "a__b" to contacts.copy(size = 1))))
        listOf(
            "host.contacts.size: must be 1..200",
            "host.contacts.fields[2]: invalid field name",
            "host.contacts.fields: 'name' is declared twice",
            "host.contacts.default: a host list has no default",
            "host.a__b: a host list name may not contain '__'",
        ).forEach { expected -> assertTrue(problems.any { it.startsWith(expected) }, "$expected in $problems") }
        val scalar = problems(screen(host = mapOf("x" to HostVariable(fields = listOf("a"), size = 2))))
        assertTrue(scalar.any { it.startsWith("host.x: fields and size are only for") }, scalar.toString())
    }

    @Test
    fun `a scalar that clashes with a list cell is a problem`() {
        val problems = problems(screen(host = mapOf("contacts" to contacts, "contacts_0_name" to HostVariable())))
        assertTrue(
            problems.any {
                it.contains("clashes with a variable of the host list 'contacts'")
            },
            problems.toString(),
        )
    }

    @Test
    fun `the repeat reads declared fields only, without filters or row values in actions`() {
        val problems = problems(
            screen(
                repeat(
                    Component.Text("{{c.email}}"),
                    Component.Text("{{c.name | upper}}"),
                    Component.Button("Call", Action.Event("call", mapOf("phone" to "{{c.phone}}"))),
                    limit = 2,
                ),
                Component.Text("{{host.contacts}}"),
            ),
        )
        listOf(
            "components[0].limit: a host list repeat shows",
            "components[0].template[0].text: {{c.email}}: host list 'contacts' has the fields name, phone",
            "components[0].template[1].text: {{c.name | upper}}: filters run on the server",
            "components[0].template[2].action.args.phone: {{c.phone}}: row values stay on the device",
            "components[1].text: {{host.contacts}}: 'contacts' is a host list",
        ).forEach { expected -> assertTrue(problems.any { it.startsWith(expected) }, "$expected in $problems") }
    }

    @Test
    fun `a repeat over a host scalar is a problem`() {
        val screen = ScreenDefinition(
            id = "s",
            host = mapOf("user" to HostVariable()),
            components = listOf(
                Component.Repeat(RepeatItems.Path("host.user"), "u", null, listOf(Component.Text("x"))),
            ),
        )
        assertTrue(problems(screen).any { it.contains("'host.user' is not a host list") }, problems(screen).toString())
    }

    @Test
    fun `showIf host needs a float host variable and a bound`() {
        val show = { s: ShowIf -> Component.Text("x", modifier = Modifier(showIf = s)) }
        val problems = problems(
            screen(
                show(ShowIf(host = "contacts__count", hostAtLeast = 1f)),
                show(ShowIf(host = "user", hostBelow = 1f)),
                show(ShowIf(host = "missing", hostAtLeast = 1f)),
                show(ShowIf(host = "contacts__count")),
                show(ShowIf(hostBelow = 2f)),
                show(ShowIf(host = "contacts__count", hostAtLeast = 3f, hostBelow = 2f)),
                host = mapOf("contacts" to contacts, "user" to HostVariable()),
            ),
        )
        assertTrue(problems.none { it.startsWith("components[0]") }, problems.toString())
        listOf(
            "components[1].modifier.showIf.host: 'user' must be a float host variable",
            "components[2].modifier.showIf.host: unknown host variable 'missing'",
            "components[3].modifier.showIf: host needs hostAtLeast or hostBelow",
            "components[4].modifier.showIf.hostBelow: set host",
            "components[5].modifier.showIf: hostAtLeast (3.0) must be below hostBelow (2.0)",
        ).forEach { expected -> assertTrue(problems.any { it.startsWith(expected) }, "$expected in $problems") }
    }
}
