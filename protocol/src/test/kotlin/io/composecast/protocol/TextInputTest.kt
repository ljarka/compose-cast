package io.composecast.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** TextField model, `{{inputs.*}}` validation, and RC version parsing/gating (T-021, ADR 0056). */
class TextInputTest {
    @Test
    fun `textField round trips through JSON with all options`() {
        val json = """
            {
              "id": "search",
              "params": { "q": { "default": "" } },
              "components": [
                {
                  "type": "textField",
                  "name": "q",
                  "value": "{{params.q}}",
                  "placeholder": "Search…",
                  "keyboard": "email",
                  "imeAction": "search",
                  "multiLine": true,
                  "maxLength": 80,
                  "filter": "alphanumeric",
                  "capitalization": "words",
                  "autoCorrect": true,
                  "commitOnDone": true
                },
                {
                  "type": "text",
                  "text": "Preview: {{inputs.q}}"
                },
                {
                  "type": "button",
                  "label": "Go",
                  "action": { "type": "navigate", "screen": "search", "params": { "q": "{{inputs.q}}" } }
                }
              ]
            }
        """.trimIndent()
        val screen = ScreenJson.decode(json, "search.json")
        assertEquals(emptyList(), screen.problems())
        assertEquals(screen, ScreenJson.decode(ScreenJson.encode(screen), "search.json"))
        assertEquals(RcVersion.ALPHA_25, screen.requiredRcVersion())
    }

    @Test
    fun `invalid textField name, duplicate name, bad maxLength and unknown input fail validation`() {
        val screen = ScreenDefinition(
            id = "bad",
            components = listOf(
                Component.TextField(name = "inputs", maxLength = 0),
                Component.TextField(name = "q"),
                Component.TextField(name = "q"),
                Component.Text("{{inputs.missing}}"),
                Component.Text("{{inputs.q | upper}}"),
            ),
        )
        val problems = screen.problems()
        assertTrue(problems.any { "invalid textField name" in it }, "$problems")
        assertTrue(problems.any { "maxLength: must be > 0" in it }, "$problems")
        assertTrue(problems.any { "duplicate textField name 'q'" in it }, "$problems")
        assertTrue(problems.any { "unknown input 'missing'" in it }, "$problems")
        assertTrue(problems.any { "input values do not support filters" in it }, "$problems")
    }

    @Test
    fun `screen without textField requires no post-alpha23 RC version`() {
        val screen = ScreenDefinition("plain", components = listOf(Component.Text("hello")))
        assertNull(screen.requiredRcVersion())
    }

    @Test
    fun `RcVersion parses and compares pre-release and stable versions`() {
        val a23 = RcVersion.parse("1.0.0-alpha23")!!
        val a25 = RcVersion.parse("1.0.0-alpha25")!!
        val b01 = RcVersion.parse("1.0.0-beta01")!!
        val rc01 = RcVersion.parse("1.0.0-rc01")!!
        val stable = RcVersion.parse("1.0.0")!!
        val next = RcVersion.parse("1.1.0-alpha01")!!
        assertEquals(listOf(a23, a25, b01, rc01, stable, next), listOf(next, b01, a25, stable, a23, rc01).sorted())
        assertEquals("1.0.0-alpha25", a25.toString())
        assertEquals("1.0.0", stable.toString())
        assertNull(RcVersion.parse("1.0"))
        assertNull(RcVersion.parse(""))
    }
}
