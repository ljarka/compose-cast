package io.composecast.server.sdk.render

import androidx.compose.remote.core.operations.layout.managers.RowLayout
import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcFloat
import androidx.compose.remote.creation.dsl.RcScope
import androidx.compose.remote.creation.dsl.animationSpec
import androidx.compose.remote.creation.dsl.max
import androidx.compose.remote.creation.dsl.onTouchCancel
import androidx.compose.remote.creation.dsl.onTouchDown
import androidx.compose.remote.creation.dsl.onTouchUp
import androidx.compose.remote.creation.dsl.width
import io.composecast.protocol.Component
import io.composecast.protocol.Dimension

// Button group, after Wear `remote-material3` `RemoteButtonGroup` (alpha18): the buttons share the
// row's width (`componentWidth()` read inside the row is the row's own width, in pixels), each
// width is an expression, and a press grows the pressed button by [BUTTON_GROUP_EXPANSION_DP] taken
// from its neighbors (both halves for a middle one, the one neighbor for an end one).

/** How much a pressed button grows, in dp (Wear `RemoteButtonGroupDefaults.ExpansionWidth`). */
private const val BUTTON_GROUP_EXPANSION_DP = 24f

/** Press in fast, release slower: the larger of two tweens to the same target (Wear's trick). */
private const val BUTTON_GROUP_PRESS_S = 0.12f
private const val BUTTON_GROUP_RELEASE_S = 0.35f
private const val BUTTON_GROUP_PRESS_PREFIX = "button-group-press:"

/** A size change animation short enough to be none: the widths animate on their own. */
private const val NO_SIZE_ANIMATION_MS = 1f

internal fun RcScope.renderButtonGroup(env: RenderEnv, node: Component.ButtonGroup, slot: Slot) {
    val buttons = node.children.map { it as Component.Button }
    val count = buttons.size
    val presses = buttons.map {
        global {
            val pressed = remoteNamedFloat("$BUTTON_GROUP_PRESS_PREFIX${env.newPressId()}", 0f)
            val target = pressed * 1f + 0f
            // Expressions, not the bare variable: anim() on a variable never animates (behavior 33).
            pressed to max(target.anim(BUTTON_GROUP_PRESS_S), (pressed * 1f + 0f).anim(BUTTON_GROUP_RELEASE_S))
        }
    }
    // The row as `Row { }` writes it, with RC's spacedBy (Containers.kt, behavior 21).
    env.writer.startRow(
        recordingModifier(boxModel(env, node.modifier, slot, defaultWidth = Dimension.Fill))
            .spacedBy(node.spacing.toFloat()),
        RowLayout.START,
        RowLayout.CENTER,
    )
    val shared = (max(componentWidth() / density() - node.spacing * (count - 1).toFloat(), 0f) / count.toFloat())
        .flush()
    val widths = groupWidths(shared, presses.map { it.second })
    buttons.forEachIndexed { i, button ->
        val pressed = presses[i].first
        Box(
            Modifier
                .width(written(widths[i]))
                // The player would smooth every width change itself (Wear turns it off too).
                .animationSpec(motionDuration = NO_SIZE_ANIMATION_MS)
                .onTouchDown { setValue(pressed, 1f) }
                .onTouchUp { setValue(pressed, 0f) }
                .onTouchCancel { setValue(pressed, 0f) },
        ) {
            val m = button.modifier.copy(width = Dimension.Fill, weight = null)
            renderButton(env, button.copy(modifier = m), Slot(Axis.Stack))
        }
    }
    env.writer.endRow()
}

/** Each button's width in dp: its [shared] part, plus its own press, minus its neighbors' presses. */
private fun groupWidths(shared: RcFloat, presses: List<RcFloat>): List<RcFloat> {
    val count = presses.size
    // coefficients[i][k]: how much of press k's expansion goes to (or comes from) button i.
    val coefficients = Array(count) { FloatArray(count) }
    for (k in 0 until count) {
        coefficients[k][k] = 1f
        when (k) {
            0 -> coefficients[1][k] = -1f
            count - 1 -> coefficients[count - 2][k] = -1f
            else -> {
                coefficients[k - 1][k] = -HALF
                coefficients[k + 1][k] = -HALF
            }
        }
    }
    return List(count) { i ->
        var width = shared
        for (k in 0 until count) {
            val c = coefficients[i][k]
            if (c != 0f) width = width + presses[k] * (c * BUTTON_GROUP_EXPANSION_DP)
        }
        width.flush()
    }
}

private const val HALF = 0.5f
