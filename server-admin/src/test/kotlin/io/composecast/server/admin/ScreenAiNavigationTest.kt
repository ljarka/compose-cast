package io.composecast.server.admin

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** T-082: navigate targets, new empty screens and the screens prompt section. */
class ScreenAiNavigationTest {
    private fun json(text: String) = Json.parseToJsonElement(text)

    @Test
    fun `navigate targets are found in actions and in navigate strings`() {
        val components = json(
            """[{"type":"button","label":"Go","action":{"type":"navigate","screen":"offers","params":{"id":"1"}}},
               {"type":"custom","component":"tile","args":{"action":"navigate:parcels?x=1"}},
               {"type":"text","text":"navigate is just a word"}]""",
        )
        assertEquals(setOf("offers", "parcels"), navigateTargets(components))
    }

    @Test
    fun `only new links to unknown screens are problems`() {
        val current = json("""[{"type":"button","label":"Old","action":{"type":"navigate","screen":"legacy"}}]""")
        val proposed = json(
            """[{"type":"button","label":"Old","action":{"type":"navigate","screen":"legacy"}},
               {"type":"button","label":"Home","action":{"type":"navigate","screen":"main"}},
               {"type":"button","label":"Bound","action":{"type":"navigate","screen":"{{params.next}}"}},
               {"type":"button","label":"Offers","action":{"type":"navigate","screen":"offers"}},
               {"type":"button","label":"Ghost","action":{"type":"navigate","screen":"ghost"}}]""",
        )
        val problems = unknownNavigationProblems(proposed, current, setOf("offers"))
        assertEquals(1, problems.size)
        assertTrue("'ghost'" in problems.single())
    }

    @Test
    fun `new screens need free valid ids, at most three`() {
        val (ok, none) = parseNewScreens(json("""[{"id":"offers","title":"Offers"},{"id":"faq"}]"""), setOf("home"))
        assertEquals(listOf(NewScreenSpec("offers", "Offers"), NewScreenSpec("faq", "faq")), ok)
        assertEquals(emptyList(), none)
        val (_, problems) = parseNewScreens(
            json("""[{"id":"home"},{"id":"Bad Id"},{"id":"x"},"nope"]"""),
            setOf("home"),
        )
        assertEquals(listOf("newScreens: at most 3 screens per answer"), problems)
        val (_, each) = parseNewScreens(json("""[{"id":"home"},{"id":"Bad Id"},{"id":"x"}]"""), setOf("home"))
        assertEquals(2, each.size)
    }

    @Test
    fun `the prompt lists the other screens and asks only where questions are possible`() {
        val screens = mapOf("events" to "Events", "home" to "Home", "offers" to "Offers")
        val phone = screensPromptSection(screens, "events", canAskQuestions = true)
        assertTrue("- home (\"Home\")" in phone && "- offers (\"Offers\")" in phone)
        assertTrue("- events" !in phone)
        assertTrue(NEW_SCREEN_OPTION in phone && "\"newScreens\"" in phone)
        val editor = screensPromptSection(screens, "events", canAskQuestions = false)
        assertTrue(NEW_SCREEN_OPTION !in editor && "\"newScreens\"" in editor)
    }
}
