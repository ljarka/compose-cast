package io.composecast.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChromeTest {
    private val add = ToolbarAction("add", "Add", Action.Navigate("contact-new"))

    @Test
    fun `a screen's toolbar and bottomBar round-trip and default to nothing in JSON`() {
        val json = """
            { "id": "contacts", "title": "Contacts", "bottomBar": false,
              "toolbar": { "navigation": "close",
                "actions": [ { "icon": "add", "label": "Add", "action": { "type": "navigate", "screen": "contact-new" } } ] },
              "components": [] }
        """.trimIndent()
        val screen = ScreenJson.decode(json, "test")
        assertEquals(Toolbar(ToolbarNavigation.Close, listOf(add)), screen.toolbar)
        assertEquals(ScreenChrome(Toolbar(ToolbarNavigation.Close, listOf(add)), bottomBar = false), screen.chrome)
        assertEquals(screen, ScreenJson.decode(ScreenJson.encode(screen), "again"))

        val plain = ScreenDefinition("plain")
        assertEquals(ScreenChrome.DEFAULT, plain.chrome)
        assertFalse("toolbar" in ScreenJson.encode(plain) || "bottomBar" in ScreenJson.encode(plain))
    }

    @Test
    fun `toolbar problems name the path`() {
        val screen = ScreenDefinition(
            "s",
            toolbar = Toolbar(
                actions = listOf(
                    ToolbarAction("rocket", "", Action.Navigate("x")),
                    ToolbarAction("add", "Toggle", Action.Toggle("panel")),
                    ToolbarAction("add", "Event", Action.Event("e", value = "{{host.x}}")),
                    ToolbarAction("add", "Fine", Action.Navigate("")),
                ),
            ),
        )
        val problems = screen.problems()
        assertTrue("toolbar.actions: at most 3, was 4" in problems, problems.toString())
        assertTrue(problems.any { it.startsWith("toolbar.actions[0].label: must not be blank") })
        assertTrue(problems.any { it.startsWith("toolbar.actions[0].icon: unknown icon 'rocket'") })
        assertTrue(problems.any { it.startsWith("toolbar.actions[1].action: toggle works only inside the screen") })
        assertTrue("toolbar.actions[2].action.value: not available outside the screen" in problems)
        assertTrue(problems.any { it.startsWith("toolbar.actions[3].action:") })
    }

    private fun edit(id: String) = Toolbar(
        actions = listOf(ToolbarAction("edit", "Edit", Action.Navigate("edit", mapOf("id" to id)))),
    )

    @Test
    fun `toolbar actions may bind params and data, nothing on the device`() {
        val bound = ScreenDefinition("detail", params = mapOf("id" to ParamSpec()), toolbar = edit("{{params.id}}"))
        assertEquals(emptyList(), bound.problems())
        assertTrue(bound.isBound)
        val problems = bound.copy(toolbar = edit("{{host.id}}")).problems()
        assertTrue(problems.any { it.startsWith("toolbar.actions[0].action.params.id:") }, problems.toString())
    }

    @Test
    fun `navigation needs two to five valid items`() {
        fun item(id: String, icon: String = "home", screen: String = id) =
            NavigationItem(id, id.uppercase(), icon, screen)
        assertEquals(emptyList(), NavigationConfig.EMPTY.problems())
        assertEquals(emptyList(), NavigationConfig(listOf(item("a"), item("b"))).problems())
        assertEquals(listOf("items: expected none or 2..5, was 1"), NavigationConfig(listOf(item("a"))).problems())
        assertEquals(
            listOf("items: expected none or 2..5, was 6"),
            NavigationConfig(listOf("a", "b", "c", "d", "e", "f").map { item(it) }).problems(),
        )
        val problems = NavigationConfig(listOf(item("a"), item("a", icon = "rocket", screen = "bad screen"))).problems()
        assertEquals(
            listOf("items[1].id: duplicate 'a'", "items[1].icon", "items[1].screen"),
            problems.map { p -> if (p.startsWith("items[1].id")) p else p.substringBefore(":") },
        )
    }

    @Test
    fun `navigation JSON is strict when authored and lenient on the wire`() {
        val json = """{"items":[{"id":"a","label":"A","icon":"home","screen":"a"},""" +
            """{"id":"b","label":"B","icon":"star","screen":"b","params":{"tab":"1"}}]}"""
        val navigation = ChromeJson.decodeNavigation(json, "navigation.json")
        assertEquals(mapOf("tab" to "1"), navigation.items[1].params)
        assertEquals(navigation, ChromeJson.decodeNavigation(ChromeJson.encode(navigation), "again"))
        val checked = ChromeJson.checkNavigation("""{"items":[],"extra":1}""")
        assertNull(checked.navigation)
        assertEquals(NavigationConfig.EMPTY, ChromeJson.decodeNavigationResponse("""{"items":[],"extra":1}"""))
        assertEquals(NavigationConfig.EMPTY, ChromeJson.decodeNavigationResponse("{}"))
    }

    @Test
    fun `the chrome header decodes, and an unreadable one means the default`() {
        val chrome = ScreenChrome(Toolbar(actions = listOf(add)), bottomBar = false)
        assertEquals(chrome, ChromeJson.decodeChrome(ChromeJson.encode(chrome)))
        assertEquals(chrome, ChromeJson.decodeChrome(ChromeJson.encode(chrome).dropLast(1) + ""","future":true}"""))
        assertNull(ChromeJson.decodeChrome("not json"))
        assertNull(ChromeJson.decodeChrome(null))
    }

    @Test
    fun `icon catalog names are unique snake case`() {
        assertEquals(ChromeIcons.NAMES.size, ChromeIcons.NAMES.toSet().size)
        assertTrue(ChromeIcons.NAMES.all { Regex("[a-z_]+").matches(it) })
    }
}
