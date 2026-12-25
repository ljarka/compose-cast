package io.composecast.compat

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Looper
import android.provider.Settings
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import io.composecast.android.ComposeCastScreen
import io.composecast.android.ScreenDocument
import io.composecast.protocol.Dimension
import io.composecast.protocol.Padding
import io.composecast.protocol.Tilt
import io.composecast.server.demoScreens
import io.composecast.server.sdk.ComponentsBuilder
import io.composecast.server.sdk.RenderContext
import io.composecast.server.sdk.composeCast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.SensorEventBuilder
import org.robolectric.shadows.ShadowSensor
import io.composecast.protocol.Modifier as CcModifier

/** `modifier.tilt` (T-107) on the real player, with a simulated accelerometer. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = RobolectricDeviceQualifiers.Pixel7)
class TiltTest {
    @get:Rule
    val compose = createComposeRule()

    private val sensors = shadowOf(
        ApplicationProvider.getApplicationContext<Context>()
            .getSystemService(Context.SENSOR_SERVICE) as SensorManager,
    )
    private val accelerometer: Sensor = ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER)

    @Before
    fun addSensor() = sensors.addSensor(accelerometer)

    @Test
    fun `a shift follows the lower edge and stops at its limit`() {
        show { target(Tilt(shift = 20f)) }
        assertBox(left = 100f, top = 100f, "without a reading")
        hold(x = 0f, y = RESTING_Y)
        assertBox(left = 100f, top = 100f, "held as usual")
        hold(x = -3.4f, y = RESTING_Y)
        assertBox(left = 114f, top = 100f, "right edge 20 degrees down")
        hold(x = 9.8f, y = RESTING_Y + 3.4f)
        assertBox(left = 81f, top = 114f, "left edge down, phone upright")
    }

    @Test
    fun `a turned card gets smaller on one side and comes back`() {
        show { target(Tilt(turn = 30f)) }
        hold(x = 0f, y = RESTING_Y)
        val flat = capture()
        assertEquals("both sides alike", height(flat, 105f), height(flat, 155f))
        hold(x = -9f, y = RESTING_Y)
        val turned = capture()
        assertTrue("${height(turned, 110f)} ${height(turned, 150f)}", height(turned, 110f) != height(turned, 150f))
        hold(x = 0f, y = RESTING_Y)
        val back = capture()
        assertEquals("flat again", height(flat, 105f).toFloat(), height(back, 105f).toFloat(), 1f)
        assertEquals("flat again", height(flat, 155f).toFloat(), height(back, 155f).toFloat(), 1f)
    }

    /** The demo screen, right edge of the phone down and held flatter than usual. */
    @Test
    fun `demo screen on a tilted phone`() {
        show("tilt", demoScreens(imageLoader = GeneratedImage).render("tilt", RenderContext())!!.document)
        hold(x = -4f, y = 4f)
        capture()
        compose.onRoot().captureRoboImage(
            "src/test/screenshots/tilt-moved.png",
            roborazziOptions = RoborazziOptions(
                compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.0002f),
            ),
        )
    }

    @Test
    fun `the sensor runs only for screens that use it`() {
        show { text("plain") }
        assertFalse(sensors.hasListener(null, accelerometer))
    }

    @Test
    fun `with animations turned off nothing moves`() {
        val resolver = ApplicationProvider.getApplicationContext<Context>().contentResolver
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, 0f)
        try {
            show { target(Tilt(shift = 20f)) }
            hold(x = -9f, y = 0f)
            assertBox(left = 100f, top = 100f, "animations off")
        } finally {
            ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, 1f)
        }
    }

    private fun ComponentsBuilder.target(tilt: Tilt) {
        box(modifier = CcModifier(padding = Padding(100))) {
            box(
                modifier = CcModifier(
                    width = Dimension.Dp(60),
                    height = Dimension.Dp(60),
                    background = "#FF0000",
                    tilt = tilt,
                ),
            ) { }
        }
    }

    private fun show(content: ComponentsBuilder.() -> Unit) {
        show("test", composeCast { screen("test") { content() } }.get("test")!!.document!!)
    }

    private fun show(id: String, bytes: ByteArray) {
        val document = ScreenDocument.fromBytes(id, "t", bytes)
        compose.setContent { ComposeCastScreen(document, Modifier.fillMaxSize()) }
        capture()
    }

    /** Readings until the smoothing has settled, for every listener: the player's own too. */
    private fun hold(x: Float, y: Float) {
        repeat(80) {
            val event = SensorEventBuilder.newBuilder()
                .setSensor(accelerometer).setValues(floatArrayOf(x, y, 5f)).setTimestamp(it * 20_000_000L).build()
            compose.runOnUiThread { sensors.sendSensorEventToListeners(event) }
            if (it % 20 == 19) capture()
        }
    }

    private fun capture(): Bitmap {
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(32))
        compose.waitForIdle()
        return compose.onRoot().captureToImage().asAndroidBitmap()
    }

    private fun assertBox(left: Float, top: Float, message: String) {
        val image = capture()
        val density = compose.density.density
        val pixels = (0 until image.height).flatMap { y -> (0 until image.width).map { x -> x to y } }
            .filter { (x, y) -> isRed(image.getPixel(x, y)) }
        assertEquals("$message: left", left, pixels.minOf { it.first } / density, 1f)
        assertEquals("$message: top", top, pixels.minOf { it.second } / density, 1f)
    }

    private fun height(image: Bitmap, xDp: Float): Int {
        val x = (xDp * compose.density.density).toInt()
        return (0 until image.height).count { isRed(image.getPixel(x, it)) }
    }

    private fun isRed(color: Int) = Color.red(color) > 200 && Color.green(color) < 60 && Color.blue(color) < 60

    private companion object {
        const val RESTING_Y = 6.3f
    }
}
