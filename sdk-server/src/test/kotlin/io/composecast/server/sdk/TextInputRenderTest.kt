package io.composecast.server.sdk

import io.composecast.protocol.Action
import io.composecast.protocol.Capitalization
import io.composecast.protocol.ImeAction
import io.composecast.protocol.InputFilter
import io.composecast.protocol.KeyboardType
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** RC `TextInputLayout` rendering, `{{inputs.*}}` binding, and player-version capability gate (T-021, ADR 0056). */
class TextInputRenderTest {
    private val registry = composeCast {
        screen("search") {
            param("q", default = "")
            textField(
                name = "q",
                value = "{{params.q}}",
                placeholder = "Search…",
                keyboard = KeyboardType.Email,
                imeAction = ImeAction.Search,
                maxLength = 40,
                filter = InputFilter.Alphanumeric,
                capitalization = Capitalization.Words,
                autoCorrect = true,
            )
            text("Typed: {{inputs.q}}")
            button("Go", Action.Navigate("search", mapOf("q" to "{{inputs.q}}")))
            button("Ping", Action.Event("typed", value = "{{inputs.q}}"))
        }
        screen("plain") {
            text("No text input here")
        }
    }

    @Test
    fun `textField emits TEXT_INPUT layout with named string and live mirror`() {
        val dump = registry.render("search", RenderContext(mapOf("q" to "hi")))!!.describe()
        assertTrue("TEXT_INPUT" in dump, dump)
        assertTrue("\"input:q\"" in dump, dump)
        assertTrue("\"hi\"" in dump, dump)
        assertTrue("\"Search…\"" in dump, dump)
        assertTrue("TextMerge" in dump, "live mirror merges literal + input text:\n$dump")
    }

    @Test
    fun `capability gate rejects alpha23 and legacy players on textField screens with 426`() {
        assertFailsWith<UnsupportedClientVersionException> {
            registry.render("search", RenderContext(playerVersion = "1.0.0-alpha23"))
        }
        assertFailsWith<UnsupportedClientVersionException> {
            registry.render("search", RenderContext(playerVersion = "1.0"))
        }
        assertNotNull(registry.render("search", RenderContext(playerVersion = "1.0.0-alpha25")))
        assertNotNull(registry.render("search", RenderContext(playerVersion = "1.0.0")))
        assertNotNull(registry.render("search", RenderContext(playerVersion = null)))
        // Baseline screens stay accessible to alpha23 and legacy clients.
        assertNotNull(registry.render("plain", RenderContext(playerVersion = "1.0.0-alpha23")))
        assertNotNull(registry.render("plain", RenderContext(playerVersion = "1.0")))
    }
}
