package io.composecast.server.sdk

import io.composecast.protocol.Action
import io.composecast.protocol.Component
import io.composecast.protocol.Dimension
import io.composecast.protocol.HostType
import io.composecast.protocol.HostVariable
import io.composecast.protocol.ParamSpec
import io.composecast.protocol.RcVersion
import io.composecast.protocol.ScreenDefinition
import io.composecast.protocol.ScreenJson
import io.composecast.protocol.ScreenValue
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import io.composecast.protocol.Modifier as CcModifier

/** `include` (T-109, ADR 0074): the components of one screen inside another. */
class IncludeTest {
    private val requests = mutableListOf<String>()
    private val api = DataLoader { request ->
        synchronized(requests) { requests += request.url }
        when {
            "broken" in request.url -> error("no answer")
            else -> """{"name": "Item ${request.url.substringAfterLast('/')}", "ids": ["1", "2", "3"]}"""
        }
    }

    @Test
    fun `a static screen with static parts is rendered once, as if written in one piece`() {
        val registry = registry(
            screen("""{"id":"footer","title":"Footer","padding":16,"components":[{"type":"text","text":"Help"}]}"""),
            screen(
                """{"id":"main","components":[{"type":"text","text":"Hi"},
                {"type":"include","screen":"footer","modifier":{"padding":8}}]}""",
            ),
            screen(
                """{"id":"whole","title":"main","components":[{"type":"text","text":"Hi"},
                {"type":"column","children":[{"type":"text","text":"Help"}],"modifier":{"padding":8}}]}""",
            ),
        )
        assertFalse(registry.isBound("main"))
        assertContentEquals(registry.get("whole")!!.document, registry.get("main")!!.document)
        assertTrue(registry.definitions().getValue("main").components[1] is Component.Include, "exported as authored")
    }

    @Test
    fun `an included screen loads its own data with the params it is given`() {
        val registry = registry(
            card,
            screen(
                """{"id":"main","params":{"id":{}},"components":[
                {"type":"include","screen":"card","params":{"id":"{{params.id}}"}},
                {"type":"include","screen":"card"}]}""",
            ),
        )
        assertTrue(registry.isBound("main"))
        assertEquals(listOf("Item 7", "Item 1"), registry.texts("main", "id" to "7"))
    }

    @Test
    fun `an include inside a repeat gets a screen for each item, each loaded once`() {
        val registry = registry(
            card,
            screen(
                """{"id":"main","data":{"list":{"url":"https://api.test/list"}},"components":[
                {"type":"repeat","items":"list.ids","template":[
                  {"type":"include","screen":"card","params":{"id":"{{item}}"}}]},
                {"type":"include","screen":"card","params":{"id":"2"}}]}""",
            ),
        )
        assertEquals(listOf("Item 1", "Item 2", "Item 3", "Item 2"), registry.texts("main"))
        assertEquals(4, requests.size, "$requests")
    }

    @Test
    fun `a static screen that includes one with data is rendered per request`() {
        val registry = registry(card, screen("""{"id":"main","components":[{"type":"include","screen":"card"}]}"""))
        assertTrue(registry.isBound("main"))
        assertEquals(listOf("Item 1"), registry.texts("main"))
    }

    @Test
    fun `screens can be included in included screens`() {
        val registry = registry(
            screen("""{"id":"a","components":[{"type":"text","text":"deep"}]}"""),
            screen("""{"id":"b","components":[{"type":"box","children":[{"type":"include","screen":"a"}]}]}"""),
            screen("""{"id":"main","components":[{"type":"card","children":[{"type":"include","screen":"b"}]}]}"""),
        )
        assertEquals(listOf("deep"), registry.texts("main"))
    }

    @Test
    fun `values and host variables of an included screen come with it`() {
        val quantity = mapOf("quantity" to ScreenValue(default = "2", max = 9f))
        val host = mapOf("cart" to HostVariable(HostType.Float, default = "0"))
        val part = ScreenDefinition(
            "part",
            values = quantity,
            host = host,
            components = listOf(Component.Stepper("quantity"), Component.Text("{{host.cart}}")),
        )
        val main = ScreenDefinition("main", components = listOf(Component.Include("part")))
        val whole = registry(part, main).render("main")!!.definition
        assertEquals(quantity, whole.values)
        assertEquals(host, whole.host)

        val same = main.copy(values = quantity, components = main.components + Component.Text("{{values.quantity}}"))
        registry(part, same)
        val other = same.copy(values = mapOf("quantity" to ScreenValue(default = "5")))
        assertRefused("values.quantity: declared differently in screens 'main' and 'part'", part, other)
        val sibling = other.copy(id = "sibling")
        val both = main.copy(components = listOf(Component.Include("part"), Component.Include("sibling")))
        val alone = sibling.copy(components = listOf(Component.Stepper("quantity")))
        assertRefused("values.quantity: declared differently in screens 'part' and 'sibling'", part, alone, both)
    }

    @Test
    fun `the plural forms of an included screen come with it, for the phone and for the server`() {
        fun part(id: String, many: String) = screen(
            """{"id":"$id","params":{"n":{"default":"5"}},"values":{"qty":{"default":"2"}},
            "plurals":{"items":{"language":"en","one":"item","other":"$many"}},"components":[
            {"type":"text","text":"{{params.n | plural:items}}"},
            {"type":"text","text":"{{values.qty}} {{values.qty | plural:items}}"}]}""",
        )
        val main = screen("""{"id":"main","components":[{"type":"include","screen":"part"}]}""")
        val registry = registry(part("part", "items"), main)
        val whole = registry.render("main")!!
        assertEquals("items", registry.texts("main").first())
        assertEquals(part("part", "items").plurals, whole.definition.plurals)

        val other = main.copy(components = main.components + Component.Include("other"))
        assertRefused(
            "plurals.items: declared differently in screens 'part' and 'other'",
            part("part", "items"),
            part("other", "pieces"),
            other,
        )
        registry(part("part", "items"), part("other", "items"), other)
    }

    @Test
    fun `an included screen shows its own error, else the including one does, else the request fails`() {
        val name = """{"type":"text","text":"{{x.name}}"}"""
        val data = """"data":{"x":{"url":"https://api.test/broken"}},"components":[$name]"""
        val withError = screen("""{"id":"part","error":[{"type":"text","text":"part failed"}],$data}""")
        val without = screen("""{"id":"part",$data}""")
        val part = """{"type":"include","screen":"part"}"""
        val main = screen("""{"id":"main","components":[{"type":"text","text":"Hi"},$part]}""")
        val mainWithError = main.copy(error = listOf(Component.Text("main failed")))

        assertEquals(listOf("Hi", "part failed"), registry(withError, mainWithError).texts("main"))
        assertEquals(listOf("main failed"), registry(without, mainWithError).texts("main"))
        assertFailsWith<DataSourceException> { registry(without, main).render("main") }
    }

    @Test
    fun `wrong includes are refused when the screens are loaded`() {
        fun main(json: String) = screen("""{"id":"main","components":[{"type":"include",$json}]}""")
        assertRefused("components[0].screen: unknown screen 'nowhere'", main(""""screen":"nowhere""""))
        assertRefused("components[0].screen: main includes main", main(""""screen":"main""""))
        val back = screen("""{"id":"back","components":[{"type":"include","screen":"main"}]}""")
        assertRefused("main includes back includes main", main(""""screen":"back""""), back)
        val page = main(""""screen":"card","params":{"page":"1"}""")
        assertRefused("components[0].params.page: screen 'card' has no such param", card, page)
        val strict =
            ScreenDefinition("strict", params = mapOf("id" to ParamSpec()), components = card.components.take(0))
        assertRefused("components[0].params: screen 'strict' needs 'id'", strict, main(""""screen":"strict""""))
        assertRefused("expected a screen id", ScreenDefinition("main", components = listOf(Component.Include("a b"))))
        val form = screen("""{"id":"form","components":[{"type":"textField","name":"q"}]}""")
        val twice = main(""""screen":"form"""").let { it.copy(components = it.components + it.components) }
        assertRefused("with its included screens: ", form, twice)
    }

    @Test
    fun `an app too old for an included component is told so`() {
        val form = screen("""{"id":"form","components":[{"type":"textField","name":"q"}]}""")
        val registry = registry(form, screen("""{"id":"main","components":[{"type":"include","screen":"form"}]}"""))
        val error = assertFailsWith<UnsupportedClientVersionException> {
            registry.render("main", RenderContext(playerVersion = "1.0.0-alpha23"))
        }
        assertContains(error.message.orEmpty(), RcVersion.ALPHA_25.toString())

        val boundMain = screen(
            """{"id":"bound","params":{"q":{"default":"hi"}},"components":[
            {"type":"text","text":"{{params.q}}"},{"type":"include","screen":"form"}]}""",
        )
        val boundRegistry = registry(form, boundMain)
        assertEquals(listOf("hi"), boundRegistry.texts("bound"))
        assertFailsWith<UnsupportedClientVersionException> {
            boundRegistry.render("bound", RenderContext(playerVersion = "1.0.0-alpha23"))
        }
        assertTrue(boundRegistry.render("bound", RenderContext(playerVersion = "1.0.0-alpha26")) != null)
    }

    @Test
    fun `deep include chains stop at MAX_INCLUDE_DEPTH`() {
        fun chain(depth: Int): List<ScreenDefinition> = buildList {
            add(screen("""{"id":"s$depth","components":[{"type":"text","text":"leaf"}]}"""))
            for (i in depth - 1 downTo 0) {
                add(screen("""{"id":"s$i","components":[{"type":"include","screen":"s${i + 1}"}]}"""))
            }
        }
        val atLimit = registry(*chain(Includes.MAX_INCLUDE_DEPTH).toTypedArray())
        assertEquals(listOf("leaf"), atLimit.texts("s0"))
        assertRefused(
            "includes nested deeper than ${Includes.MAX_INCLUDE_DEPTH} levels",
            *chain(Includes.MAX_INCLUDE_DEPTH + 1).toTypedArray(),
        )
    }

    @Test
    fun `diamond include graphs stay bounded and never blow up`() {
        val leaf = ScreenDefinition(
            "leaf",
            values = mapOf("count" to ScreenValue(default = "1", max = 10f)),
            components = listOf(Component.Stepper("count"), Component.Text("leaf")),
        )
        val left = ScreenDefinition("left", components = listOf(Component.Include("leaf")))
        val right = ScreenDefinition("right", components = listOf(Component.Include("leaf")))
        val smallDiamond = ScreenDefinition(
            "main",
            components = listOf(Component.Include("left"), Component.Include("right")),
        )
        val small = registry(leaf, left, right, smallDiamond)
        assertFalse(small.isBound("main"))
        assertEquals(listOf("leaf", "leaf"), small.texts("main"))

        // 4^4 = 256 include expansions > MAX_INCLUDE_EXPANSIONS (128), within depth limit and acyclic.
        val levels = buildList {
            add(ScreenDefinition("d4", components = listOf(Component.Text("x"))))
            for (i in 3 downTo 0) {
                add(ScreenDefinition("d$i", components = List(4) { Component.Include("d${i + 1}") }))
            }
        }
        assertRefused("too many included screens", *levels.toTypedArray())
        val map = levels.associateBy { it.id }
        val includes = Includes(DataFetcher(api, env = { null })) { map[it] }
        assertFailsWith<IllegalArgumentException> { includes.outline(map.getValue("d0")) }
    }

    @Test
    fun `a dynamic screen can include others, and a preview finds screens that are not served`() {
        val dynamic = composeCast(dataLoader = api) {
            screen(card)
            dynamicScreen("main") { context -> include("card", mapOf("id" to context.param("id"))) }
        }
        assertEquals(listOf("Item 4"), dynamic.texts("main", "id" to "4"))
        val preview = composeCast(dataLoader = api) {
            includable { id -> card.takeIf { id == "card" } }
            screen("main") {
                row { include("card", modifier = CcModifier(width = Dimension.Dp(100), action = Action.Reload)) }
            }
        }
        assertEquals(listOf("main"), preview.ids())
        assertEquals(listOf("Item 1"), preview.texts("main"))
    }

    private val card = screen(
        """{"id":"card","params":{"id":{"default":"1"}},"data":{"item":{"url":"https://api.test/{{params.id}}"}},
        "components":[{"type":"text","text":"{{item.name}}"}]}""",
    )

    private fun screen(json: String) = ScreenJson.decode(json, source = "test")

    private fun registry(vararg screens: ScreenDefinition) =
        composeCast(dataLoader = api) { screens.forEach { screen(it) } }

    private fun ScreenRegistry.texts(id: String, vararg params: Pair<String, String>): List<String> = buildList {
        fun walk(list: List<Component>) {
            for (c in list) {
                if (c is Component.Text) add(c.text)
                c.childLists().forEach { (_, children) -> walk(children) }
            }
        }
        walk(render(id, RenderContext(params.toMap()))!!.definition.components)
    }

    private fun assertRefused(message: String, vararg screens: ScreenDefinition) {
        val error = assertFailsWith<Exception> { registry(*screens) }
        assertContains(error.message.orEmpty(), message)
    }
}
