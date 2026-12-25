package io.composecast.android

import android.animation.ValueAnimator
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import android.view.View
import androidx.compose.remote.core.RemoteContext
import kotlin.math.abs

/**
 * Lets documents that read the accelerometer (`modifier.tilt`, T-107) follow the phone smoothly.
 *
 * The player (alpha26, docs/remote-compose.md behavior 43) reads the sensor by itself, but only 5 times a second,
 * and it does not redraw for a new value. This listens 50 times a second, evens out the shaking of the hand,
 * turns the axes with the screen, and redraws when the phone moved. The values are set as overrides, so the
 * player's own readings no longer get through.
 *
 * Runs only while [view] is on screen and its document uses the accelerometer. With animations turned off in the
 * system settings the values stay 0, which documents show as "not tilted".
 */
internal class TiltSensor(private val view: View, private val remoteContext: () -> RemoteContext) :
    SensorEventListener {
    private val manager = view.context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val smooth = FloatArray(AXES.size)
    private val shown = FloatArray(AXES.size)
    private var hasValue = false
    private var listening = false
    private var readings = 0
    private var nudge = NUDGE

    /** Call when the document or the visibility of the view changed. */
    fun update(visible: Boolean) {
        val used = AXES.any { !remoteContext().getListeners(it).isNullOrEmpty() }
        val animated = ValueAnimator.areAnimatorsEnabled()
        if (used && !animated) show(FloatArray(AXES.size))
        val listen = used && animated && visible
        if (listen && hasValue) show(smooth)
        if (listen == listening) return
        if (listen) {
            val sensor = manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
            listening = manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
        } else {
            manager?.unregisterListener(this)
            listening = false
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        val (x, y) = toScreen(event.values[0], event.values[1])
        val now = floatArrayOf(x, y, event.values[2])
        for (i in smooth.indices) {
            smooth[i] = if (hasValue) smooth[i] + (now[i] - smooth[i]) * SMOOTHING else now[i]
        }
        val moved = !hasValue || smooth.indices.any { abs(smooth[it] - shown[it]) > MIN_CHANGE }
        hasValue = true
        readings++
        if (moved || readings >= MAX_READINGS) show(smooth)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    /** The sensor's axes belong to the phone, not to the screen: turn them when the screen is turned. */
    private fun toScreen(x: Float, y: Float): Pair<Float, Float> = when (view.display?.rotation) {
        Surface.ROTATION_90 -> -y to x
        Surface.ROTATION_180 -> -x to -y
        Surface.ROTATION_270 -> y to -x
        else -> x to y
    }

    private fun show(values: FloatArray) {
        val context = remoteContext()
        nudge = -nudge
        AXES.forEachIndexed { i, id -> context.overrideFloat(id, values[i] + nudge) }
        readings = 0
        values.copyInto(shown)
        view.invalidate()
    }

    private companion object {
        val AXES = intArrayOf(
            RemoteContext.ID_ACCELERATION_X,
            RemoteContext.ID_ACCELERATION_Y,
            RemoteContext.ID_ACCELERATION_Z,
        )

        /**
         * m/s²; too small to see, but no two values are the same: an override with the value that is already there
         * does not count as one, and see [MAX_READINGS].
         */
        const val NUDGE = 0.001f

        /** Part of the way to the newest reading per event (20 ms): 63 % of a sudden change after 0.1 s. */
        const val SMOOTHING = 0.18f

        /** m/s²; smaller changes are the sensor's noise and do not redraw. */
        const val MIN_CHANGE = 0.03f

        /**
         * Draw at least every 0.2 s, also when the phone lies still. The player gives a layer the rotation of the
         * previous drawing, and one that has not changed for 0.3 s jumps to an old angle for a frame when it
         * changes again (behavior 43).
         */
        const val MAX_READINGS = 10
    }
}
