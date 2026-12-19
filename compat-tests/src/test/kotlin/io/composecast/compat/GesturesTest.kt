package io.composecast.compat

import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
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
import io.composecast.protocol.Dimension
import io.composecast.protocol.Haptic
import io.composecast.protocol.Offset
import io.composecast.protocol.Semantics
import io.composecast.server.sdk.RenderContext
import io.composecast.server.sdk.composeCast
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import io.composecast.protocol.Modifier as CcModifier

/**
 * End-to-end gesture and effect verification on the real RC player under Robolectric (T-019):
 * tap, long-press and double-tap dispatch distinct actions on one component, haptics are consumed
 * by the SDK and never reach `onAction`, and paint-only `translate` keeps the hit area at origin.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = RobolectricDeviceQualifiers.Pixel7)
class GesturesTest {
    @get:Rule
    val compose = createComposeRule()

    private fun player(root: View): View? {
        if (root.javaClass.simpleName == "FreshClockPlayer") return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) player(root.getChildAt(i))?.let { return it }
        }
        return null
    }

    private fun touch(view: View, action: Int, time: Long, down: Long, x: Float, y: Float) {
        val event = MotionEvent.obtain(down, time, action, x, y, 0)
        view.dispatchTouchEvent(event)
        event.recycle()
    }

    private fun performGesture(
        tap: Boolean = true,
        longPress: Boolean = true,
        doubleTap: Boolean = true,
        haptic: Haptic? = null,
        ripple: Boolean? = null,
        gesture: String,
    ): List<String> {
        val registry = composeCast {
            screen("g") {
                box(
                    modifier = CcModifier(
                        width = Dimension.Dp(160),
                        height = Dimension.Dp(100),
                        background = "#FF3366",
                        action = if (tap) Action.Event("tap") else null,
                        longPressAction = if (longPress) Action.Event("long") else null,
                        doubleTapAction = if (doubleTap) Action.Event("double") else null,
                        haptic = haptic,
                        ripple = ripple,
                        semantics = Semantics(description = "target"),
                    ),
                ) { text("hello") }
            }
        }
        val rendered = registry.render("g", RenderContext())!!
        val doc = ScreenDocument.fromBytes(rendered.id, rendered.title, rendered.document)
        val received = mutableListOf<String>()
        var host: View? = null
        compose.setContent {
            host = LocalView.current
            ComposeCastScreen(
                screen = doc,
                modifier = Modifier.fillMaxSize(),
                onAction = { received += (it as Action.Event).name },
            )
        }
        compose.waitForIdle()
        compose.onRoot().captureToImage()
        val n = doc.layoutNodes().first { it.contentDescription == "target" }
        val x = (n.left + n.right) / 2f
        val y = (n.top + n.bottom) / 2f
        compose.runOnUiThread {
            val view = player(host!!.rootView)!!
            val t0 = 100_000L
            when (gesture) {
                "tap" -> {
                    touch(view, MotionEvent.ACTION_DOWN, t0, t0, x, y)
                    touch(view, MotionEvent.ACTION_UP, t0 + 60, t0, x, y)
                }
                "long" -> {
                    touch(view, MotionEvent.ACTION_DOWN, t0, t0, x, y)
                    touch(view, MotionEvent.ACTION_UP, t0 + 1_200, t0, x, y)
                }
                "double" -> {
                    touch(view, MotionEvent.ACTION_DOWN, t0, t0, x, y)
                    touch(view, MotionEvent.ACTION_UP, t0 + 60, t0, x, y)
                    touch(view, MotionEvent.ACTION_DOWN, t0 + 150, t0 + 150, x, y)
                    touch(view, MotionEvent.ACTION_UP, t0 + 210, t0 + 150, x, y)
                }
            }
        }
        compose.waitForIdle()
        return received
    }

    @Test
    fun tapDispatchesTapActionOnMultiGestureComponent() {
        assertEquals(listOf("tap"), performGesture(gesture = "tap"))
    }

    @Test
    fun longPressDispatchesLongPressActionOnMultiGestureComponent() {
        assertEquals(listOf("long"), performGesture(gesture = "long"))
    }

    @Test
    fun doubleTapDispatchesTapThenDoubleTapOnMultiGestureComponent() {
        // In RC alpha25, the first tap of a double-tap runs onClick immediately and the second runs onDoubleClick.
        assertEquals(listOf("tap", "double"), performGesture(gesture = "double"))
    }

    @Test
    fun longPressOnlyIgnoresSingleTap() {
        assertEquals(
            emptyList<String>(),
            performGesture(tap = false, longPress = true, doubleTap = false, gesture = "tap"),
        )
    }

    @Test
    fun longPressOnlyDispatchesLongPress() {
        assertEquals(listOf("long"), performGesture(tap = false, longPress = true, doubleTap = false, gesture = "long"))
    }

    @Test
    fun doubleTapOnlyIgnoresSingleTap() {
        assertEquals(
            emptyList<String>(),
            performGesture(tap = false, longPress = false, doubleTap = true, gesture = "tap"),
        )
    }

    @Test
    fun doubleTapOnlyDispatchesDoubleTap() {
        assertEquals(
            listOf("double"),
            performGesture(tap = false, longPress = false, doubleTap = true, gesture = "double"),
        )
    }

    @Test
    fun hapticOnTapIsConsumedBySdkAndNeverLeaksToOnAction() {
        assertEquals(listOf("tap"), performGesture(haptic = Haptic.Confirm, gesture = "tap"))
    }

    @Test
    fun hapticOnLongPressIsConsumedBySdkAndNeverLeaksToOnAction() {
        assertEquals(listOf("long"), performGesture(haptic = Haptic.LongPress, gesture = "long"))
    }

    @Test
    fun hapticWithoutRippleIsConsumedBySdkAndNeverLeaksToOnAction() {
        assertEquals(listOf("tap"), performGesture(haptic = Haptic.Click, ripple = false, gesture = "tap"))
    }

    @Test
    fun translateKeepsHitTestBoundsAtLayoutOrigin() {
        val registry = composeCast {
            screen("t") {
                box(
                    modifier = CcModifier(
                        width = Dimension.Dp(100),
                        height = Dimension.Dp(50),
                        background = "#FF3366",
                        translate = Offset(150f, 0f),
                        action = Action.Event("moved"),
                        semantics = Semantics(description = "moved"),
                    ),
                ) { text("moved") }
            }
        }
        val rendered = registry.render("t", RenderContext())!!
        val doc = ScreenDocument.fromBytes(rendered.id, rendered.title, rendered.document)
        val received = mutableListOf<String>()
        var host: View? = null
        compose.setContent {
            host = LocalView.current
            ComposeCastScreen(
                screen = doc,
                modifier = Modifier.fillMaxSize(),
                onAction = { received += (it as Action.Event).name },
            )
        }
        compose.waitForIdle()
        compose.onRoot().captureToImage()
        val n = doc.layoutNodes().first { it.contentDescription == "moved" }
        val density = host!!.resources.displayMetrics.density
        compose.runOnUiThread {
            val view = player(host.rootView)!!
            val t0 = 100_000L
            // Painted position does not answer taps.
            touch(view, MotionEvent.ACTION_DOWN, t0, t0, n.left + 150f * density + 20f, (n.top + n.bottom) / 2f)
            touch(view, MotionEvent.ACTION_UP, t0 + 60, t0, n.left + 150f * density + 20f, (n.top + n.bottom) / 2f)
            assertEquals(emptyList<String>(), received)
            // Original layout position answers taps.
            touch(view, MotionEvent.ACTION_DOWN, t0 + 1000, t0 + 1000, n.left + 20f, (n.top + n.bottom) / 2f)
            touch(view, MotionEvent.ACTION_UP, t0 + 1060, t0 + 1000, n.left + 20f, (n.top + n.bottom) / 2f)
            assertEquals(listOf("moved"), received)
        }
        compose.waitForIdle()
    }
}
