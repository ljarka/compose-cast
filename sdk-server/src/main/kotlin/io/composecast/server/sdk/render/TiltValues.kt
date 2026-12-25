package io.composecast.server.sdk.render

import androidx.compose.remote.core.operations.layout.modifiers.GraphicsLayerModifierOperation
import androidx.compose.remote.creation.dsl.RcFloat
import androidx.compose.remote.creation.dsl.RcScope
import androidx.compose.remote.creation.dsl.abs
import androidx.compose.remote.creation.dsl.ifElse
import io.composecast.protocol.Component
import io.composecast.protocol.ScreenDefinition

/**
 * How far the phone is tilted, computed on the device from its accelerometer (`modifier.tilt`, ADR 0072):
 * between -1 and 1, positive [x] when the right edge is lower, positive [y] when the phone is more upright than usual.
 * Both are 0 on a player without a sensor (all three axes read 0), so the component stays in its place.
 *
 * Only screens that use `tilt` have these values: they make the player turn the sensor on.
 */
internal class TiltValues private constructor(val x: RcFloat, val y: RcFloat) {
    companion object {
        /** m/s² along an axis at 0.7 of the limit: a tilt of 20 degrees; 30 degrees give 0.8. */
        private const val HALF_WAY = 3.4f

        /** m/s² along the phone's long axis when it is held in the hand, about 40 degrees from the table. */
        private const val RESTING_Y = 6.3f

        /** m/s²: gravity is 9.8, so less than this along all axes together means no sensor. */
        private const val NO_SENSOR = 1f

        fun allocate(scope: RcScope, screen: ScreenDefinition): TiltValues? {
            if (!usesTilt(screen.components)) return null
            lateinit var values: TiltValues
            scope.global {
                val (ax, ay, az) = Triple(accelerometerX(), accelerometerY(), accelerometerZ())
                val zero = remoteFloat(0f)
                val sensor = (abs(ax) + abs(ay) + abs(az) - NO_SENSOR).flush()
                values = TiltValues(
                    x = ifElse(sensor, softLimit(ax / -HALF_WAY), zero).flush(),
                    y = ifElse(sensor, softLimit((ay - RESTING_Y) / HALF_WAY), zero).flush(),
                )
            }
            return values
        }

        /**
         * [r] squeezed into -1..1, without ever standing still at the end: the player shows an old angle for one
         * frame when a layer's rotation changes again after a pause (docs/remote-compose.md, behavior 43).
         */
        private fun RcScope.softLimit(r: RcFloat): RcFloat {
            val ratio = r.flush()
            return ratio / (ratio * ratio + 1f).sqrt()
        }

        private fun usesTilt(components: List<Component>): Boolean = components.any { c ->
            c.modifier.tilt != null || c.childLists().any { (_, children) -> usesTilt(children) }
        }
    }
}

/** The attributes of a graphics layer the renderer sets, by the player's names. */
internal object Layer {
    const val SCALE_X = GraphicsLayerModifierOperation.SCALE_X
    const val SCALE_Y = GraphicsLayerModifierOperation.SCALE_Y
    const val ROTATION_X = GraphicsLayerModifierOperation.ROTATION_X
    const val ROTATION_Y = GraphicsLayerModifierOperation.ROTATION_Y
    const val ROTATION_Z = GraphicsLayerModifierOperation.ROTATION_Z
    const val TRANSLATION_X = GraphicsLayerModifierOperation.TRANSLATION_X
    const val TRANSLATION_Y = GraphicsLayerModifierOperation.TRANSLATION_Y
    const val ALPHA = GraphicsLayerModifierOperation.ALPHA
    const val CAMERA_DISTANCE = GraphicsLayerModifierOperation.CAMERA_DISTANCE
}
