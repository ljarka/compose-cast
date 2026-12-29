package io.composecast.compat

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import io.composecast.android.ComposeCastScreen
import io.composecast.android.ScreenDocument
import io.composecast.protocol.Action
import io.composecast.protocol.ButtonVariant
import io.composecast.protocol.Dimension
import io.composecast.protocol.Padding
import io.composecast.protocol.Particles
import io.composecast.protocol.Sound
import io.composecast.server.sdk.ComponentsBuilder
import io.composecast.server.sdk.composeCast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.lang.reflect.Proxy
import java.time.Duration
import io.composecast.protocol.Modifier as CcModifier

/** `modifier.sound` and `modifier.particles` (T-108) on the real player. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = RobolectricDeviceQualifiers.Pixel7)
class ReactionsTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var player: View
    private val actions = mutableListOf<String>()
    private val played = mutableListOf<Int>()
    private var touchTime = 100_000L

    @Test
    fun `confetti flies from the touched spot, ends, and flies again`() {
        show { target(particles = Particles.Confetti) }
        assertEquals("before the tap", 0, confetti(frame()).size)
        repeat(2) { round ->
            tap(130f, 330f)
            assertEquals("the action runs too", List(round + 1) { "tap" }, actions)
            // The simulated clock runs faster than FRAME_MS a step, and Robolectric has no FreshClockPlayer clock:
            // look at the whole flight, and tap again right after its last frame.
            val flight = mutableListOf<List<Pair<Float, Float>>>()
            do {
                idle(FRAME_MS)
                flight += confetti(frame())
            } while (flight.size < 25 && (flight.last().isNotEmpty() || flight.all { it.isEmpty() }))
            val early = flight.first { it.isNotEmpty() }
            assertTrue("round $round: ${early.size} pixels", early.size > 200)
            assertEquals("round $round: x", 130f, early.map { it.first }.average().toFloat(), 40f)
            assertTrue("round $round: over the card", early.any { it.second < 270f })
            val late = flight.last { it.isNotEmpty() }
            assertTrue("round $round: falls", late.maxOf { it.second } > early.maxOf { it.second } + 40f)
            assertEquals("round $round: over", 0, flight.last().size)
        }
    }

    @Test
    fun `a sound plays once for every tap, also a quick one`() {
        show { target(sound = Sound.Pop) }
        idle(300)
        assertEquals("before the tap", 0, played.size)
        repeat(3) {
            tap(130f, 330f)
            idle(FRAME_MS)
            assertEquals("after tap ${it + 1}", it + 1, played.size)
        }
        idle(2000)
        assertEquals("and not again by itself", 3, played.size)
    }

    @Test
    fun `each component plays its own sound`() {
        show {
            target(sound = Sound.Pop)
            target(sound = Sound.Error)
        }
        tap(130f, 330f)
        idle(400)
        tap(130f, 710f)
        idle(400)
        assertEquals(2, played.toSet().size)
    }

    @Test
    fun `the screen still scrolls under the canvas`() {
        show {
            target(particles = Particles.Confetti)
            spacer(2000)
        }
        val before = cardTop(frame())
        touch(MotionEvent.ACTION_DOWN, 200f, 600f)
        repeat(10) {
            touch(MotionEvent.ACTION_MOVE, 200f, 600f - 15f * (it + 1))
            idle(16)
        }
        val after = cardTop(frame())
        touch(MotionEvent.ACTION_UP, 200f, 450f)
        assertTrue("$before $after", after < before - 100f)
        assertEquals(emptyList<String>(), actions)
    }

    @Test
    fun `with animations turned off there is no confetti, but the sound plays`() {
        val scale = ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType)
        scale.invoke(null, 0f)
        try {
            show { target(particles = Particles.Confetti, sound = Sound.Success) }
            tap(130f, 330f)
            repeat(5) {
                idle(32)
                assertEquals(0, confetti(frame()).size)
            }
            idle(400)
            assertEquals(1, played.size)
        } finally {
            scale.invoke(null, 1f)
        }
    }

    @Test
    fun `toggling animations while hidden updates confetti when returning to visibility`() {
        val scale = ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType)
        try {
            show { target(particles = Particles.Confetti) }
            compose.runOnUiThread { player.onVisibilityAggregated(false) }
            scale.invoke(null, 0f)
            compose.runOnUiThread { player.onVisibilityAggregated(true) }
            tap(130f, 330f)
            repeat(5) {
                idle(32)
                assertEquals("animations turned off while hidden", 0, confetti(frame()).size)
            }

            compose.runOnUiThread { player.onVisibilityAggregated(false) }
            scale.invoke(null, 1f)
            compose.runOnUiThread { player.onVisibilityAggregated(true) }
            tap(130f, 330f)
            val seen = (1..10).any {
                idle(FRAME_MS)
                confetti(frame()).size > 200
            }
            assertTrue("animations turned back on while hidden", seen)
        } finally {
            scale.invoke(null, 1f)
        }
    }

    /** A gray card whose middle is at (130, 330) dp. */
    private fun ComponentsBuilder.target(particles: Particles? = null, sound: Sound? = null) {
        box(modifier = CcModifier(padding = Padding(start = 80, top = 280))) {
            box(
                modifier = CcModifier(
                    width = Dimension.Dp(100),
                    height = Dimension.Dp(100),
                    background = "#808080",
                    action = Action.Event("tap"),
                    ripple = false,
                    particles = particles,
                    sound = sound,
                ),
            ) { }
        }
    }

    private fun show(content: ComponentsBuilder.() -> Unit) {
        val bytes = composeCast { screen("test") { content() } }.get("test")!!.document!!
        val document = ScreenDocument.fromBytes("test", "t", bytes)
        lateinit var view: View
        compose.setContent {
            view = LocalView.current
            ComposeCastScreen(
                screen = document,
                modifier = Modifier.fillMaxSize(),
                onAction = { actions += (it as Action.Event).name },
            )
        }
        frame()
        player = findPlayer(view.rootView)!!
        listenForSounds()
        idle(100)
    }

    private fun findPlayer(view: View): View? = when {
        view.javaClass.simpleName == "FreshClockPlayer" -> view
        view is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { findPlayer(view.getChildAt(it)) }
        else -> null
    }

    /** Puts a list in place of the player's `SoundEngine`; reflection, as only sdk-android sees the player's API. */
    private fun listenForSounds() {
        val document = player.call("getDocument")!!.call("getDocument")!!
        val setter = document.javaClass.methods.single { it.name == "setSoundEngine" }
        val engine = setter.parameterTypes.single()
        val listener = Proxy.newProxyInstance(engine.classLoader, arrayOf(engine)) { _, method, args ->
            if (method.name == "playSound") played += args[0] as Int
            null
        }
        setter.invoke(document, listener)
    }

    private fun Any.call(method: String): Any? = javaClass.getMethod(method).invoke(this)

    private fun tap(xDp: Float, yDp: Float) {
        touch(MotionEvent.ACTION_DOWN, xDp, yDp)
        // Robolectric's frame clock starts elsewhere than the first drawing's: some frames until the time is right.
        idle(HOLD_MS)
        touch(MotionEvent.ACTION_UP, xDp, yDp)
    }

    private fun touch(action: Int, xDp: Float, yDp: Float) {
        val density = compose.density.density
        touchTime += 16
        compose.runOnUiThread {
            val event = MotionEvent.obtain(touchTime, touchTime, action, xDp * density, yDp * density, 0)
            player.dispatchTouchEvent(event)
            event.recycle()
        }
        compose.waitForIdle()
    }

    /** Another component with its own touch-down: the expressive button's press. */
    @Test
    fun `an expressive button answers too`() {
        show {
            spacer(280)
            button(
                "Go",
                Action.Event("tap"),
                variant = ButtonVariant.Expressive,
                modifier = CcModifier(sound = Sound.Click, particles = Particles.Confetti),
            )
        }
        val still = confetti(frame()).size
        tap(130f, 300f)
        idle(FRAME_MS)
        assertEquals(1, played.size)
        assertEquals(listOf("tap"), actions)
        assertTrue(confetti(frame()).size > still)
    }

    /** Lets the player draw its frames for [millis]. */
    private fun idle(millis: Long) {
        repeat((millis / FRAME_MS).toInt()) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(FRAME_MS))
            frame()
        }
    }

    private fun frame(): Bitmap {
        compose.waitForIdle()
        return compose.onRoot().captureToImage().asAndroidBitmap()
    }

    /** The colored pixels in dp; the screen without confetti is gray. */
    private fun confetti(image: Bitmap): List<Pair<Float, Float>> = pixels(image) { color ->
        val channels = listOf(Color.red(color), Color.green(color), Color.blue(color))
        channels.max() - channels.min() > 60
    }

    private fun cardTop(image: Bitmap): Float = pixels(image) { it == Color.rgb(128, 128, 128) }.minOf { it.second }

    private fun pixels(image: Bitmap, wanted: (Int) -> Boolean): List<Pair<Float, Float>> {
        val density = compose.density.density
        val all = IntArray(image.width * image.height)
        image.getPixels(all, 0, image.width, 0, 0, image.width, image.height)
        return all.indices.filter { wanted(all[it]) }
            .map { it % image.width / density to it / image.width / density }
    }

    private companion object {
        const val FRAME_MS = 32L
        const val HOLD_MS = 160L
    }
}
