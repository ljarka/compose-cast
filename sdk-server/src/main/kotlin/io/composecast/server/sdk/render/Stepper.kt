package io.composecast.server.sdk.render

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcColor
import androidx.compose.remote.creation.dsl.RcFloat
import androidx.compose.remote.creation.dsl.RcFontWeight
import androidx.compose.remote.creation.dsl.RcHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcPaintStyle
import androidx.compose.remote.creation.dsl.RcRole
import androidx.compose.remote.creation.dsl.RcRowHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcScope
import androidx.compose.remote.creation.dsl.RcStrokeCap
import androidx.compose.remote.creation.dsl.RcTextAlign
import androidx.compose.remote.creation.dsl.RcVerticalPositioning
import androidx.compose.remote.creation.dsl.fillMaxSize
import androidx.compose.remote.creation.dsl.height
import androidx.compose.remote.creation.dsl.max
import androidx.compose.remote.creation.dsl.min
import androidx.compose.remote.creation.dsl.onClick
import androidx.compose.remote.creation.dsl.onTouchCancel
import androidx.compose.remote.creation.dsl.onTouchDown
import androidx.compose.remote.creation.dsl.onTouchUp
import androidx.compose.remote.creation.dsl.semantics
import androidx.compose.remote.creation.dsl.width
import io.composecast.protocol.Component
import kotlin.math.abs
import kotlin.math.roundToLong

// Stepper: minus and plus buttons around a number, after Wear `remote-material3` `RemoteStepper`
// (alpha18), laid out in a row for phones. Wear leaves the value change to the caller's actions; here
// each button writes `min(value + step, max)` / `max(value - step, min)` to the screen value through
// `ValueFloatExpressionChange` (the expression is evaluated on click: `CoreDocument
// .evaluateFloatExpression` → `overrideFloat`, behavior 34).

private const val STEPPER_BUTTON_DP = 40f
private const val STEPPER_VALUE_MIN_WIDTH_DP = 56f
private const val STEPPER_VALUE_SP = 18
private const val STEPPER_ICON_DP = 14f
private const val STEPPER_ICON_STROKE_DP = 2f

/** Container of a button: the color at this alpha (a tonal button), stronger while pressed. */
private const val STEPPER_CONTAINER_ALPHA = 0.14f
private const val STEPPER_CONTAINER_PRESSED_ALPHA = 0.26f

/** A button at its end of the range is drawn at this alpha (Material's disabled content alpha). */
private const val STEPPER_DISABLED_ALPHA = 0.38f
private const val STEPPER_ANIMATION_S = 0.15f
private const val STEPPER_PRESS_PREFIX = "stepper-press:"
private const val MAX_STEP_DIGITS = 4

internal fun RcScope.renderStepper(env: RenderEnv, node: Component.Stepper, slot: Slot) {
    val bound = requireNotNull(env.values[node.controls]) {
        "Stepper controls unknown screen value '${node.controls}'"
    }
    val color = resolveControlColor(env, node.color)
    val value = bound.rcFloat
    val step = node.step
    // In Global: the click expressions must be in the document before any action names them, and
    // the animated expressions keep animating there (behavior 33).
    val decrease = global { max(value - step, bound.min).flush() }
    val increase = global { min(value + step, bound.max).flush() }
    // 1 while a step down (up) is possible, 0 at the end of the range; faded in and out.
    val canDecrease = global { (min(max((value - bound.min) / step, 0f), 1f) * 1f + 0f).anim(STEPPER_ANIMATION_S) }
    val canIncrease =
        global { (min(max((value * -1f + bound.max) / step, 0f), 1f) * 1f + 0f).anim(STEPPER_ANIMATION_S) }

    Row(
        modifier = boxModel(env, node.modifier, slot),
        horizontal = RcRowHorizontalPositioning.Center,
        vertical = RcVerticalPositioning.Center,
    ) {
        stepperButton(env, color, value, decrease, canDecrease, plus = false)
        Box(
            modifier = Modifier.width(STEPPER_VALUE_MIN_WIDTH_DP),
            horizontal = RcHorizontalPositioning.Center,
            vertical = RcVerticalPositioning.Center,
        ) {
            val text = node.text ?: "{{values.${node.controls} | round:${stepDigits(step)}}}"
            val dynamic = resolveDynamicText(env, text)
            if (dynamic != null) {
                Text(
                    dynamic,
                    color = env.theme.text,
                    fontSize = sp(STEPPER_VALUE_SP),
                    fontWeight = RcFontWeight.W600,
                    textAlign = RcTextAlign.Center,
                    maxLines = 1,
                )
            } else {
                Text(
                    text,
                    color = env.theme.text,
                    fontSize = sp(STEPPER_VALUE_SP),
                    fontWeight = RcFontWeight.W600,
                    textAlign = RcTextAlign.Center,
                    maxLines = 1,
                )
            }
        }
        stepperButton(env, color, value, increase, canIncrease, plus = true)
    }
}

/**
 * A round tonal button drawing a minus or a plus; a click writes [target] to [value]. Like the
 * expressive button, a press morphs the circle toward a rounded square instead of a ripple (the
 * ripple is misplaced in alpha25, behavior 27).
 */
private fun RcScope.stepperButton(
    env: RenderEnv,
    color: RcColor,
    value: RcFloat,
    target: RcFloat,
    enabled: RcFloat,
    plus: Boolean,
) {
    val (pressed, press) = global {
        val pressed = remoteNamedFloat("$STEPPER_PRESS_PREFIX${env.newPressId()}", 0f)
        pressed to (pressed * 1f + 0f).anim(STEPPER_ANIMATION_S)
    }
    Box(
        modifier = Modifier
            .width(STEPPER_BUTTON_DP)
            .height(STEPPER_BUTTON_DP)
            .onTouchDown { setValue(pressed, 1f) }
            .onTouchUp { setValue(pressed, 0f) }
            .onTouchCancel { setValue(pressed, 0f) }
            .onClick { setValue(value, target) }
            .semantics {
                contentDescription(if (plus) "Increase" else "Decrease")
                role(RcRole.Button)
                clickable(true)
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = componentWidth()
            val h = componentHeight()
            val d = density()
            val zero = remoteFloat(0f)
            val round = w / 2f
            val radius = round + (d * EXPRESSIVE_PRESSED_RADIUS - round) * press
            val opacity = enabled * (1f - STEPPER_DISABLED_ALPHA) + STEPPER_DISABLED_ALPHA
            val containerAlpha =
                (press * (STEPPER_CONTAINER_PRESSED_ALPHA - STEPPER_CONTAINER_ALPHA) + STEPPER_CONTAINER_ALPHA) *
                    opacity
            paint {
                color(color)
                alpha(containerAlpha)
                style(RcPaintStyle.Fill)
            }
            drawRoundRect(zero, zero, w, h, radius, radius)

            val half = d * (STEPPER_ICON_DP / 2f)
            val cx = w / 2f
            val cy = h / 2f
            paint {
                color(color)
                alpha(opacity)
                style(RcPaintStyle.Stroke)
                strokeWidth(d * STEPPER_ICON_STROKE_DP)
                strokeCap(RcStrokeCap.Round)
            }
            drawLine(cx - half, cy, cx + half, cy)
            if (plus) drawLine(cx, cy - half, cx, cy + half)
        }
    }
}

/** Decimal places to show for values moved by [step]: none for whole steps, else up to 4. */
internal fun stepDigits(step: Float): Int {
    var digits = 0
    var scaled = step.toDouble()
    while (digits < MAX_STEP_DIGITS && abs(scaled - scaled.roundToLong()) > STEP_EPSILON) {
        scaled *= DECIMAL_BASE
        digits++
    }
    return digits
}

private const val STEP_EPSILON = 1e-4
private const val DECIMAL_BASE = 10
