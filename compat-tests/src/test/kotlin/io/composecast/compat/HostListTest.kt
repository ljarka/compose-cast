package io.composecast.compat

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import io.composecast.android.ComposeCastHostState
import io.composecast.android.ComposeCastScreen
import io.composecast.android.ScreenDocument
import io.composecast.protocol.Action
import io.composecast.protocol.Semantics
import io.composecast.server.sdk.RenderContext
import io.composecast.server.sdk.composeCast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import io.composecast.protocol.Modifier as CcModifier

/**
 * T-085 under Robolectric: a `repeat` over a host list renders `size` rows bound to cell
 * variables; `ComposeCastHostState.setList` fills them, rows past the list's length hide
 * (`showIf.host` on `<list>__count`), `empty` shows for an empty list, and a row tap carries its
 * index. Item values never pass through the server render.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = RobolectricDeviceQualifiers.Pixel7)
class HostListTest {

    @get:Rule
    val compose = createComposeRule()

    private val registry = composeCast {
        screen("contacts") {
            hostList("contacts", listOf("name", "phone"), size = 4)
            repeat("host.contacts", alias = "c", empty = { text("No contacts yet", style = "h2") }) {
                card(
                    modifier = CcModifier(
                        action = Action.Event("openContact", mapOf("i" to "{{\$index}}")),
                        semantics = Semantics(description = "row {{\$index}}"),
                    ),
                ) {
                    text("{{c.name}}", style = "h3")
                    text("{{c.phone}}", style = "caption")
                }
            }
        }
    }

    @Test
    fun `the document carries no item values and one variable per cell`() {
        val doc = registry.render("contacts", RenderContext())!!
        val tree = doc.describe()
        assertTrue(tree, "USER:contacts_3_phone" in tree)
        assertTrue(tree, "USER:contacts__count" in tree)
    }

    @Test
    fun `a filled list shows its rows, hides the rest and a row tap carries its index`() {
        val host = ComposeCastHostState()
        // Set before the first frame: Robolectric does not re-lay out after a later host set
        // (remote-compose.md behavior 40); in-place updates are checked on the emulator (Maestro).
        host.setList(
            "contacts",
            listOf(
                mapOf("name" to "Ada Lovelace", "phone" to "+48 600 100 200"),
                mapOf("name" to "Jeanne Dupont", "phone" to "+33 6 12 34 56 78"),
            ),
        )
        var event: Action.Event? = null
        val document = show(host) { event = it }
        frame()
        compose.onRoot().captureRoboImage("src/test/screenshots/host-list.png", roborazziOptions = OPTIONS)

        val row = document.layoutNodes().first { "row 1" in it.contentDescription }
        compose.onRoot().performTouchInput { click(Offset((row.left + row.right) / 2f, (row.top + row.bottom) / 2f)) }
        compose.waitForIdle()
        assertEquals(Action.Event("openContact", mapOf("i" to "1")), event)
        assertTrue(
            "rows past the list are hidden",
            document.layoutNodes().none { "row 2" in it.contentDescription },
        )
    }

    @Test
    fun `an empty list shows the repeat's empty components`() {
        show(ComposeCastHostState().apply { setList("contacts", emptyList()) })
        frame()
        compose.onRoot().captureRoboImage("src/test/screenshots/host-list-empty.png", roborazziOptions = OPTIONS)
    }

    private fun show(host: ComposeCastHostState, onEvent: (Action.Event) -> Unit = {}): ScreenDocument {
        val doc = registry.render("contacts", RenderContext())!!
        val document = ScreenDocument.fromBytes(doc.id, doc.title, doc.document)
        compose.setContent {
            ComposeCastScreen(
                document,
                Modifier.fillMaxSize(),
                hostState = host,
                onAction = { if (it is Action.Event) onEvent(it) },
            )
        }
        return document
    }

    /** Two paints: the alpha26 player draws its first frame before the layout (behavior 39). */
    private fun frame() {
        compose.waitForIdle()
        compose.onRoot().captureToImage()
        compose.waitForIdle()
    }

    private companion object {
        val OPTIONS = RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.0002f))
    }
}
