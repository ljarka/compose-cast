package io.composecast.renderer

import android.graphics.BitmapFactory
import androidx.compose.ui.test.junit4.createComposeRule
import io.composecast.protocol.Action
import io.composecast.protocol.Modifier
import io.composecast.protocol.Padding
import io.composecast.protocol.Semantics
import io.composecast.server.sdk.composeCast
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PHONE)
class RendererTest {
    @get:Rule
    val compose = createComposeRule()

    private fun document(title: String) = composeCast(imageLoader = { error("no images") }) {
        screen("s") {
            text(title, style = "h1")
            gauge("72", label = "CPU")
            kpi("1 284", label = "Orders")
        }
    }.render("s")!!.document

    @Test
    fun rendersPhoneSizedPngWithAnimationsSettled() {
        val renderer = Renderer(compose)
        val first = renderer.render(document("Dashboard"))
        val other = renderer.render(document("Changed"))
        val again = renderer.render(document("Dashboard"))
        File("build/renderer-test.png").writeBytes(first)

        val bitmap = BitmapFactory.decodeByteArray(first, 0, first.size)
        assertEquals(1078, bitmap.width) // 411 dp × 2.625
        assertEquals(2399, bitmap.height)
        // The gauge animates to its value: a settled render is the same every time.
        assertArrayEquals(first, again)
        assertFalse(first.contentEquals(other))
    }

    @Test
    fun rendersSameDocumentInLightAndDarkTheme() {
        val renderer = Renderer(compose)
        val doc = document("Theme test")
        val lightPng = renderer.render(doc, darkTheme = false)
        val darkPng = renderer.render(doc, darkTheme = true)
        assertFalse(lightPng.contentEquals(darkPng))

        val lightBitmap = BitmapFactory.decodeByteArray(lightPng, 0, lightPng.size)
        val darkBitmap = BitmapFactory.decodeByteArray(darkPng, 0, darkPng.size)
        // Bottom-left background pixel: light (#FFFFFF) vs dark (#141218)
        val lightBg = lightBitmap.getPixel(4, lightBitmap.height - 4)
        val darkBg = darkBitmap.getPixel(4, darkBitmap.height - 4)
        assertEquals(0xFFFFFFFF.toInt(), lightBg)
        assertEquals(0xFF141218.toInt(), darkBg)
    }

    @Test
    fun rejectsBytesThatAreNotADocument() {
        val renderer = Renderer(compose)
        assertThrows(IllegalArgumentException::class.java) { renderer.render("hello".toByteArray()) }
    }

    @Test
    fun extractsMeasuredBoundsForTaggedComponents() {
        val renderer = Renderer(compose)
        val doc = composeCast(imageLoader = { error("no images") }) {
            screen("tagged") {
                column(
                    spacing = 12,
                    modifier = Modifier(
                        padding = Padding(16),
                        semantics = Semantics(description = "__cc_node:components.0"),
                    ),
                ) {
                    text(
                        "Title",
                        style = "h1",
                        modifier = Modifier(semantics = Semantics(description = "__cc_node:components.0.children.0")),
                    )
                    button(
                        "Go",
                        action = Action.Reload,
                        modifier = Modifier(semantics = Semantics(description = "__cc_node:components.0.children.1")),
                    )
                }
            }
        }.render("tagged")!!.document

        val output = renderer.renderWithLayout(doc)
        assertEquals(1078, output.width)
        assertEquals(2399, output.height)

        val byId = output.nodes.associateBy { it.contentDescription }
        val col = requireNotNull(byId["__cc_node:components.0"]) { "column bounds missing: ${output.nodes}" }
        val title = requireNotNull(byId["__cc_node:components.0.children.0"]) { "text bounds missing: ${output.nodes}" }
        val btn = requireNotNull(byId["__cc_node:components.0.children.1"]) { "button bounds missing: ${output.nodes}" }

        // Pre-order: container appears before its children, and children lie inside the container below each other.
        val order = output.nodes.map { it.contentDescription }
        assertTrue(order.indexOf(col.contentDescription) < order.indexOf(title.contentDescription))
        assertTrue(order.indexOf(title.contentDescription) < order.indexOf(btn.contentDescription))
        assertTrue("title ($title) should be inside column ($col)", title.left >= col.left && title.top >= col.top)
        assertTrue("button ($btn) should be below title ($title)", btn.top >= title.bottom)
        assertTrue("button ($btn) should be inside column ($col)", btn.bottom <= col.bottom)
    }

    @Test
    fun rendersTallScrollableScreenBeyondSinglePhoneViewport() {
        val renderer = Renderer(compose)
        val doc = composeCast(imageLoader = { error("no images") }) {
            screen("tall") {
                column(spacing = 12, modifier = Modifier(padding = Padding(16))) {
                    repeat(28) { i ->
                        card(
                            modifier = Modifier(
                                semantics = Semantics(description = "__cc_node:components.0.children.$i"),
                            ),
                        ) {
                            text("Item $i", style = "h2")
                            text("Line $i below the fold")
                        }
                    }
                }
            }
        }.render("tall")!!.document

        val output = renderer.renderWithLayout(doc)
        assertEquals(1078, output.width)
        assertTrue("tall screen should exceed one phone viewport (got ${output.height})", output.height > 2399)
        val last = output.nodes.first { it.contentDescription == "__cc_node:components.0.children.27" }
        assertTrue("last item ($last) should be below the first viewport", last.bottom > 2399)
        assertTrue(
            "cropped height (${output.height}) must include last item (${last.bottom})",
            last.bottom <= output.height,
        )
    }
}
