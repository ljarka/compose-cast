package io.composecast.compat

import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import io.composecast.android.ComposeCastScreen
import io.composecast.android.ScreenDocument
import io.composecast.protocol.Action
import io.composecast.protocol.ImeAction
import io.composecast.protocol.Semantics
import io.composecast.server.sdk.RenderContext
import io.composecast.server.sdk.composeCast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import io.composecast.protocol.Modifier as CcModifier

/**
 * End-to-end RC `TextInputLayout` verification on the real View player under Robolectric (T-021):
 * tapping a `TextField` mounts an `EditText` overlay, typing updates the named string, and tapping
 * a submit button commits the editor and delivers `Action.Navigate` with the typed `{{inputs.q}}`.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = RobolectricDeviceQualifiers.Pixel7)
class TextInputTest {
    @get:Rule
    val compose = createComposeRule()

    private fun findView(root: View, predicate: (View) -> Boolean): View? {
        if (predicate(root)) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) findView(root.getChildAt(i), predicate)?.let { return it }
        }
        return null
    }

    private fun tap(view: View, x: Float, y: Float, t0: Long) {
        val down = MotionEvent.obtain(t0, t0, MotionEvent.ACTION_DOWN, x, y, 0)
        val up = MotionEvent.obtain(t0, t0 + 50, MotionEvent.ACTION_UP, x, y, 0)
        view.dispatchTouchEvent(down)
        view.dispatchTouchEvent(up)
        down.recycle()
        up.recycle()
    }

    @Test
    fun typingIntoTextFieldAndTappingSubmitDeliversNavigateWithTypedQuery() {
        val registry = composeCast {
            screen("search") {
                textField(
                    name = "q",
                    placeholder = "Search…",
                    imeAction = ImeAction.Search,
                    modifier = CcModifier(semantics = Semantics(description = "query-field")),
                )
                button(
                    "Go",
                    Action.Navigate("search", mapOf("q" to "{{inputs.q}}")),
                    modifier = CcModifier(semantics = Semantics(description = "submit-btn")),
                )
            }
        }
        val rendered = registry.render("search", RenderContext())!!
        val doc = ScreenDocument.fromBytes(rendered.id, rendered.title, rendered.document)
        val received = mutableListOf<Action>()
        var host: View? = null
        compose.setContent {
            host = LocalView.current
            ComposeCastScreen(
                screen = doc,
                modifier = Modifier.fillMaxSize(),
                onAction = { received += it },
            )
        }
        compose.waitForIdle()
        compose.onRoot().captureToImage()

        val fieldBounds = doc.layoutNodes().first { it.contentDescription == "query-field" }
        val btnBounds = doc.layoutNodes().first { it.contentDescription == "submit-btn" }

        compose.runOnUiThread {
            val player = findView(host!!.rootView) { it.javaClass.simpleName == "FreshClockPlayer" }!!
            tap(
                player,
                (fieldBounds.left + fieldBounds.right) / 2f,
                (fieldBounds.top + fieldBounds.bottom) / 2f,
                10_000L,
            )
            val editor = findView(player) { it is EditText } as? EditText
            assertNotNull("tapping TextField must open an EditText overlay", editor)
            editor!!.setText("matrix")
            // Tapping outside the editor (on the Go button) commits the text and fires the button action.
            tap(player, (btnBounds.left + btnBounds.right) / 2f, (btnBounds.top + btnBounds.bottom) / 2f, 11_000L)
        }
        compose.waitForIdle()
        assertEquals(listOf(Action.Navigate("search", mapOf("q" to "matrix"))), received)
    }
}
