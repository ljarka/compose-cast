package io.composecast.server.sdk.render

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcScope
import androidx.compose.remote.creation.dsl.offset
import androidx.compose.remote.creation.dsl.zIndex
import io.composecast.protocol.Component
import io.composecast.protocol.Dimension
import io.composecast.protocol.withModifier
import io.composecast.protocol.Modifier as CcModifier

/**
 * Effects of T-019 and T-107 as the outermost modifiers, so they move, fade, turn and scale the whole component
 * (background, border, children). RC alpha25 (docs/remote-compose.md, behavior 37): `offset` and the
 * layer's translation are both paint-only, so `translate`, `offset` and `tilt.shift` add up to one shift. Without
 * alpha, rotation, scale or a turn it is an `offset` modifier (dp, exact from the first frame). With them it
 * goes into the one `graphicsLayer` as a pixel translation (`density()` expression): an `offset`
 * inside the layer would be clipped by the layer's bounds.
 */
internal fun Modifier.applyEffects(scope: RcScope, env: RenderEnv, m: CcModifier): Modifier {
    var r = this
    m.zIndex?.let { r = r.zIndex(it) }
    val shift = shift(scope, env, m)
    val turn = m.tilt?.turn?.takeIf { it != 0f }
    if (!m.usesLayer) {
        return if (shift == null) r else r.offset(shift.x, shift.y)
    }
    return r.graphicsLayer(
        buildMap {
            m.alpha?.let { put(Layer.ALPHA, it) }
            m.rotation?.let { put(Layer.ROTATION_Z, it) }
            m.scale?.let {
                put(Layer.SCALE_X, it)
                put(Layer.SCALE_Y, it)
            }
            // The layer's translation is in pixels (not dp like offset): scale by the density.
            shift?.let {
                put(Layer.TRANSLATION_X, scope.global { (density() * it.x).flush() })
                put(Layer.TRANSLATION_Y, scope.global { (density() * it.y).flush() })
            }
            turn?.let {
                val tilt = checkNotNull(env.tilt) { "tilt without values" }
                put(Layer.ROTATION_X, scope.global { (tilt.y * -it).flush() })
                put(Layer.ROTATION_Y, scope.global { (tilt.x * it).flush() })
                put(Layer.CAMERA_DISTANCE, CAMERA_DISTANCE)
            }
        },
    )
}

/** Whether [applyEffects] draws the component through a graphics layer. */
internal val CcModifier.usesLayer: Boolean
    get() = alpha != null || rotation != null || scale != null || tilt?.turn.let { it != null && it != 0f }

/**
 * A component with a gradient and effects that need a layer: the player draws a gradient (`canvasOperations`)
 * before it opens the component's own layer, so it would neither fade nor turn (docs/remote-compose.md,
 * behavior 43). A box around it takes the effects and the place in the parent.
 */
internal fun RcScope.renderInLayer(env: RenderEnv, node: Component, slot: Slot) {
    val m = node.modifier
    val shell = CcModifier(
        width = m.width,
        height = m.height,
        weight = m.weight,
        fillFraction = m.fillFraction,
        collapsePriority = m.collapsePriority,
        visibility = m.visibility,
        showIf = m.showIf,
        zIndex = m.zIndex,
        alpha = m.alpha,
        rotation = m.rotation,
        scale = m.scale,
        translate = m.translate,
        offset = m.offset,
        tilt = m.tilt,
    )
    val sharesWidth = slot.axis == Axis.Horizontal && m.weight != null
    val sharesHeight = slot.axis == Axis.Vertical && m.weight != null
    val content = m.copy(
        width = m.width ?: Dimension.Fill.takeIf { sharesWidth || m.fillFraction != null || !slot.wrapWidth },
        height = m.height ?: Dimension.Fill.takeIf { sharesHeight },
        weight = null,
        fillFraction = null,
        collapsePriority = null,
        visibility = null,
        showIf = null,
        zIndex = null,
        alpha = null,
        rotation = null,
        scale = null,
        translate = null,
        offset = null,
        tilt = null,
    )
    Box(boxModel(env, shell, slot)) { renderNode(env, node.withModifier(content), Slot(Axis.Stack)) }
}

/** dp; a constant or the id of an expression (a tagged NaN), as RC's `offset` takes them. */
private class Shift(val x: Float, val y: Float)

private fun shift(scope: RcScope, env: RenderEnv, m: CcModifier): Shift? {
    val fixed = listOfNotNull(m.translate, m.offset)
    val x = fixed.sumOf { it.x.toDouble() }.toFloat()
    val y = fixed.sumOf { it.y.toDouble() }.toFloat()
    val tilt = m.tilt?.shift?.takeIf { it != 0f }
        ?: return if (fixed.isEmpty()) null else Shift(x, y)
    val values = checkNotNull(env.tilt) { "tilt without values" }
    return scope.global {
        Shift((values.x * tilt + x).flush().toFloat(), (values.y * tilt + y).flush().toFloat())
    }
}

/**
 * Inches from the layer, 3 times the platform's default: from there the near edge of a card as wide as the
 * screen would look much larger than the far one.
 */
private const val CAMERA_DISTANCE = 24f
