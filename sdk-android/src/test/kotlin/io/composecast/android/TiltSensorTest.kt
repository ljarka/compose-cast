package io.composecast.android

import android.view.Surface
import org.junit.Test
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Unit tests for [TiltSensor] lifecycle and stale-orientation reset. */
class TiltSensorTest {
    @Test
    fun `hiding clears hasValue so resuming does not flash stale orientation`() {
        var registered = false
        var invalidations = 0
        var displayRotation = Surface.ROTATION_0
        val overrides = mutableMapOf<Int, Float>()
        val sensor = TiltSensor(
            isUsed = { true },
            animatorsEnabled = { true },
            rotation = { displayRotation },
            overrideAxis = { axis, value -> overrides[axis] = value },
            invalidate = { invalidations++ },
            register = {
                registered = true
                true
            },
            unregister = { registered = false },
        )

        sensor.update(visible = true)
        assertTrue(registered)
        assertEquals(0, invalidations)

        // Feed a strong tilt while visible.
        sensor.onReading(rawX = -6f, rawY = 4f, rawZ = 5f)
        assertEquals(1, invalidations)
        assertTrue(abs(overrides.getValue(0) + 6f) < 0.01f)

        // Switching documents while visible re-applies the current reading immediately.
        sensor.update(visible = true)
        assertEquals(2, invalidations)

        // Backgrounding unregisters and clears the cached orientation.
        sensor.update(visible = false)
        assertFalse(registered)
        assertEquals(2, invalidations)

        // Returning to visibility (e.g. after rotating in background) must not flash the old tilt.
        displayRotation = Surface.ROTATION_90
        overrides.clear()
        sensor.update(visible = true)
        assertTrue(registered)
        assertEquals(2, invalidations, "resume must not flash stale smooth values")
        assertTrue(overrides.isEmpty())

        // The first fresh reading snaps directly to the rotated axes without smoothing from old values.
        sensor.onReading(rawX = 0f, rawY = 2f, rawZ = 9f)
        assertEquals(3, invalidations)
        // ROTATION_90 maps (x, y) -> (-y, x) = (-2, 0).
        assertTrue(
            abs(overrides.getValue(0) + 2f) < 0.01f,
            "expected snapped X ~ -2, got ${overrides[0]}",
        )
        assertTrue(
            abs(overrides.getValue(1)) < 0.01f,
            "expected snapped Y ~ 0, got ${overrides[1]}",
        )
    }

    @Test
    fun `disabled animators zero axes and do not register the sensor`() {
        var registered = false
        val overrides = mutableMapOf<Int, Float>()
        val sensor = TiltSensor(
            isUsed = { true },
            animatorsEnabled = { false },
            rotation = { Surface.ROTATION_0 },
            overrideAxis = { axis, value -> overrides[axis] = value },
            invalidate = {},
            register = {
                registered = true
                true
            },
            unregister = { registered = false },
        )

        sensor.update(visible = true)
        assertFalse(registered)
        assertTrue(abs(overrides.getValue(0)) < 0.01f)
        assertTrue(abs(overrides.getValue(1)) < 0.01f)
        assertTrue(abs(overrides.getValue(2)) < 0.01f)
    }
}
