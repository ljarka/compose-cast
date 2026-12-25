package io.composecast.compat

import android.graphics.Bitmap
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import io.composecast.android.ComposeCastHostState
import io.composecast.android.ComposeCastScreen
import io.composecast.android.ScreenDocument
import io.composecast.protocol.HostType
import io.composecast.protocol.Plurals
import io.composecast.server.sdk.ComponentsBuilder
import io.composecast.server.sdk.RenderContext
import io.composecast.server.sdk.ScreenBuilder
import io.composecast.server.sdk.composeCast
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * T-103: the form the player picks on the device is the one [Plurals] picks on the server. Each test draws
 * the same screen twice, with `plural` on host values and with the expected words as plain text: the
 * pictures must be equal.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = RobolectricDeviceQualifiers.Pixel7)
class PluralsPlayerTest {

    @get:Rule
    val compose = createComposeRule()

    private var shown by mutableStateOf<Pair<ScreenDocument, ComposeCastHostState>?>(null)

    @Test
    fun `the player picks the server's form in every language`() {
        // One language per rule; every line is one language, every word one number.
        val languages = Plurals.LANGUAGES.distinctBy { Plurals.rule(it) }
        val host = ComposeCastHostState()
        NUMBERS.forEachIndexed { i, n -> host["n$i"] = n }
        val onDevice = draw(host) {
            NUMBERS.indices.forEach { host("n$it", HostType.Float, "0") }
            languages.forEach { language ->
                val forms = words(language).joinToString(":") { "'$it'" }
                line(NUMBERS.indices.joinToString(" ") { "{{host.n$it | plural:'$language':$forms}}" })
            }
        }
        // Between the two pictures, so the second one cannot be the first one left on screen.
        assertFalse(onDevice.sameAs(draw(host) { line("other") }))
        val expected = draw(host) {
            languages.forEach { language ->
                val rule = checkNotNull(Plurals.rule(language))
                line(NUMBERS.joinToString(" ") { words(language)[rule.indexOf(it.toBigDecimal())] })
            }
        }
        assertTrue("the player's forms differ from the server's", onDevice.sameAs(expected))
    }

    @Test
    fun `a new value from the app picks the form again in place`() {
        val host = ComposeCastHostState()
        val before = draw(host) {
            host("n", HostType.Float, "1")
            line(POLISH)
        }
        host["n"] = 3
        val after = frame()
        assertFalse("the new value changes the word", after.sameAs(before))
        assertFalse(after.sameAs(draw(host) { line("3 kontakt") }))
        assertTrue("3 kontakty", after.sameAs(draw(host) { line("3 kontakty") }))
    }

    private fun words(language: String) = checkNotNull(Plurals.rule(language)).forms.indices.map { WORDS[it] }

    private fun ComponentsBuilder.line(text: String) = text(text, style = "caption")

    private fun draw(host: ComposeCastHostState, content: ScreenBuilder.() -> Unit): Bitmap {
        val doc = composeCast { screen("s", content) }.render("s", RenderContext())!!
        val first = shown == null
        shown = ScreenDocument.fromBytes(doc.id, doc.title, doc.document) to host
        if (first) {
            compose.setContent {
                shown?.let { (document, state) ->
                    ComposeCastScreen(document, Modifier.fillMaxSize(), hostState = state)
                }
            }
        }
        frame()
        return frame()
    }

    private fun frame(): Bitmap {
        compose.waitForIdle()
        return compose.onRoot().captureToImage().asAndroidBitmap()
    }

    private companion object {
        val WORDS = listOf("A", "bb", "W", "iii", "S", "o")
        val NUMBERS = listOf(
            0f, 1f, 2f, 3f, 4f, 5f, 9f, 10f, 11f, 12f, 14f, 15f, 19f, 20f, 21f, 22f, 25f, 99f, 100f, 101f, 102f, 103f,
            111f, 112f, 119f, 121f, 1_000_001f, 1.4f, 1.5f, -1f, -3f,
        )
        const val POLISH = "{{host.n | round}} {{host.n | plural:'pl':'kontakt':'kontakty':'kontaktów'}}"
    }
}
