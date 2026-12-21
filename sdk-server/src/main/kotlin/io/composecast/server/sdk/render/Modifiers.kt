package io.composecast.server.sdk.render

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcActionScope
import androidx.compose.remote.creation.dsl.RcBorderShape
import androidx.compose.remote.creation.dsl.RcColor
import androidx.compose.remote.creation.dsl.RcFloat
import androidx.compose.remote.creation.dsl.RcRole
import androidx.compose.remote.creation.dsl.RcScope
import androidx.compose.remote.creation.dsl.RcSemanticsMode
import androidx.compose.remote.creation.dsl.RcShape
import androidx.compose.remote.creation.dsl.RcSp
import androidx.compose.remote.creation.dsl.RcText
import androidx.compose.remote.creation.dsl.animationSpec
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.border
import androidx.compose.remote.creation.dsl.clip
import androidx.compose.remote.creation.dsl.fillMaxHeight
import androidx.compose.remote.creation.dsl.fillMaxWidth
import androidx.compose.remote.creation.dsl.graphicsLayer
import androidx.compose.remote.creation.dsl.height
import androidx.compose.remote.creation.dsl.heightIn
import androidx.compose.remote.creation.dsl.horizontalCollapsiblePriority
import androidx.compose.remote.creation.dsl.horizontalScroll
import androidx.compose.remote.creation.dsl.offset
import androidx.compose.remote.creation.dsl.onClick
import androidx.compose.remote.creation.dsl.onDoubleClick
import androidx.compose.remote.creation.dsl.onLongClick
import androidx.compose.remote.creation.dsl.padding
import androidx.compose.remote.creation.dsl.rcColor
import androidx.compose.remote.creation.dsl.ripple
import androidx.compose.remote.creation.dsl.semantics
import androidx.compose.remote.creation.dsl.verticalCollapsiblePriority
import androidx.compose.remote.creation.dsl.verticalScroll
import androidx.compose.remote.creation.dsl.visibility
import androidx.compose.remote.creation.dsl.width
import androidx.compose.remote.creation.dsl.widthIn
import androidx.compose.remote.creation.dsl.zIndex
import io.composecast.protocol.Action
import io.composecast.protocol.ActionCodec
import io.composecast.protocol.Dimension
import io.composecast.protocol.Haptic
import io.composecast.protocol.HapticCodec
import io.composecast.protocol.Padding
import io.composecast.protocol.ScrollDirection
import io.composecast.protocol.Shape
import io.composecast.protocol.VisibilityTransition
import io.composecast.protocol.hasGestureAction
import io.composecast.server.sdk.render.RemoteComposeRenderer.Companion.parseColor
import androidx.compose.remote.core.operations.layout.Component as RcComponent
import io.composecast.protocol.Modifier as CcModifier

/** Direction of the list a node is rendered in; [Slot.weigh] applies `weight` (rows/columns only). */
internal enum class Axis { Vertical, Horizontal, Stack }

/**
 * [wrapWidth]: children wrap their width by default instead of filling it. True in rows and in a
 * `box`/`fitBox` (like Compose: otherwise the box's horizontal alignment cannot move a child, and a
 * wrap-width box in a row grows to the row's end around its filling text); false in columns and in
 * the renderer's own wrappers, which must fill the node they wrap.
 */
internal class Slot(
    val axis: Axis,
    val wrapWidth: Boolean = axis == Axis.Horizontal,
    val weigh: ((Modifier, Float) -> Modifier)? = null,
)

/**
 * The box model of ADR 0020 as a fixed RC modifier chain: weight → width → height → clip →
 * background → border → click → semantics → [decorate] (component's own styling) → scroll →
 * padding. Alpha23 sums all paddings into the content inset and keeps the first width/height, so
 * the order only matters for painting: decorations before the padding cover the whole size.
 */

/** Combined visibility integer for a component with `visibility`, `showIf`, or both (T-020). */
internal fun combinedVisibility(env: RenderEnv, m: CcModifier): androidx.compose.remote.creation.dsl.RcInteger? {
    val vis = m.visibility?.id?.let { env.visibility[it]?.state }
    val cond = m.showIf?.let { env.showIf[it] }
    return when {
        vis != null && cond != null -> vis * cond
        vis != null -> vis
        else -> cond
    }
}

internal fun RcScope.boxModel(
    env: RenderEnv,
    m: CcModifier,
    slot: Slot,
    defaultWidth: Dimension? = defaultWidth(slot),
    defaultHeight: Dimension? = null,
    defaultPadding: Padding? = null,
    defaultBackground: RcColor? = null,
    defaultCornerRadius: Float? = null,
    defaultRole: RcRole? = null,
    defaultClickable: Boolean = false,
    decorate: (Modifier) -> Modifier = { it },
): Modifier {
    var r: Modifier = Modifier
        .applyVisibility(env, m)
        .applyEffects(this@boxModel, m)
        .applySizing(m, slot, defaultWidth, defaultHeight)
        .applyDecoration(env, m, defaultBackground, defaultCornerRadius)
    r = r.applyGestures(env, m)
    m.action?.let { action -> r = r.applyAction(env, action, ripple = m.ripple != false, haptic = m.haptic) }
    r = r.semantics(
        m,
        defaultRole,
        hasAction = m.hasGestureAction || defaultClickable,
    )
    r = decorate(r)
    when (m.scroll) {
        ScrollDirection.Vertical -> r = r.verticalScroll()
        ScrollDirection.Horizontal -> r = r.horizontalScroll()
        null -> Unit
    }
    (m.padding ?: defaultPadding)?.let { p ->
        r = r.padding(
            start = p.start.toFloat(),
            top = p.top.toFloat(),
            end = p.end.toFloat(),
            bottom = p.bottom.toFloat(),
        )
    }
    return r
}

private fun Modifier.applyVisibility(env: RenderEnv, m: CcModifier): Modifier {
    val visState = combinedVisibility(env, m) ?: return this
    var r = visibility(visState)
    m.visibility?.let { vis ->
        r = if (vis.transition == VisibilityTransition.None) {
            r.animationSpec(animationId = 0)
        } else {
            val (enter, exit) = vis.transition.toRc()
            r.animationSpec(
                motionDuration = vis.durationMs.toFloat(),
                visibilityDuration = vis.durationMs.toFloat(),
                enterAnimation = enter,
                exitAnimation = exit,
            )
        }
    }
    return r
}

private fun Modifier.applySizing(
    m: CcModifier,
    slot: Slot,
    defaultWidth: Dimension?,
    defaultHeight: Dimension?,
): Modifier {
    var r = this
    m.weight?.let { weight -> r = slot.weigh?.invoke(r, weight) ?: r }
    m.collapsePriority?.let { p ->
        r = when (slot.axis) {
            Axis.Horizontal -> r.horizontalCollapsiblePriority(p)
            Axis.Vertical -> r.verticalCollapsiblePriority(p)
            Axis.Stack -> r
        }
    }
    r = when {
        m.fillFraction != null && m.width == null -> r.fillMaxWidth(m.fillFraction!!)
        m.weight != null && slot.axis == Axis.Horizontal && m.width == null -> r
        else -> r.dimension(m.width ?: defaultWidth, horizontal = true)
    }
    r = if (m.weight != null && slot.axis == Axis.Vertical && m.height == null) {
        r
    } else {
        r.dimension(m.height ?: defaultHeight, horizontal = false)
    }
    if (m.minWidth != null || m.maxWidth != null) {
        r = r.widthIn(min = (m.minWidth ?: 0).toFloat(), max = m.maxWidth?.toFloat() ?: Float.MAX_VALUE)
    }
    if (m.minHeight != null || m.maxHeight != null) {
        r = r.heightIn(min = (m.minHeight ?: 0).toFloat(), max = m.maxHeight?.toFloat() ?: Float.MAX_VALUE)
    }
    return r
}

private fun Modifier.applyDecoration(
    env: RenderEnv,
    m: CcModifier,
    defaultBackground: RcColor?,
    defaultCornerRadius: Float?,
): Modifier {
    var r = this
    val radius = if (m.shape == Shape.Circle) null else m.cornerRadius?.toFloat() ?: defaultCornerRadius
    if (radius != null) {
        r = r.clip(RcShape.roundedCorner(radius, radius, radius, radius))
    } else if (m.shape == Shape.Circle) {
        // alpha23 drops CircleShape when writing ClipModifier (only Rect/RoundedRect are
        // encoded); an oversized corner radius is clamped by the canvas into a circle/pill.
        r = r.clip(RcShape.roundedCorner(CIRCLE_RADIUS, CIRCLE_RADIUS, CIRCLE_RADIUS, CIRCLE_RADIUS))
    }
    val themedBackground = m.background?.let(env::brandColor)
    val explicitBackground = if (themedBackground == null) m.background?.let(::parseColor) else null
    if (themedBackground != null) {
        r = r.background(themedBackground)
    } else if (explicitBackground != null) {
        r = r.background(explicitBackground)
    } else if (defaultBackground != null) {
        r = r.background(defaultBackground)
    }
    m.border?.let { border ->
        val shape = when {
            radius != null -> RcBorderShape.RoundedRectangle
            m.shape == Shape.Circle -> RcBorderShape.Circle
            else -> RcBorderShape.Rectangle
        }
        val themedBorder = env.brandColor(border.color)
        r = if (themedBorder != null) {
            r.border(border.width.toFloat(), radius ?: 0f, themedBorder, shape)
        } else {
            r.border(border.width.toFloat(), radius ?: 0f, parseColor(border.color).rcColor(), shape)
        }
    }
    return r
}

/** Which pointer gesture runs an action (T-019). */
internal enum class Gesture { Tap, LongPress, DoubleTap }

/**
 * Applies [action] as a click handler: on-device RC state mutations stay local, others call the host.
 * Every click gets `ripple()` first: like Compose's clickable it shows on touch down, while the
 * click's own ripple starts only after the click (RC alpha25), too late when the action navigates.
 * [ripple] = false leaves the feedback to the component (the expressive button morphs its shape).
 * [gesture] picks tap, long press or double tap (T-019); [haptic] is sent to the host as a
 * `haptic:<kind>` host action next to the action, because RC's `performHaptic` cannot run inside a
 * click action (docs/remote-compose.md, behavior 37).
 */
internal fun Modifier.applyAction(
    env: RenderEnv,
    action: Action,
    ripple: Boolean = true,
    gesture: Gesture = Gesture.Tap,
    haptic: Haptic? = null,
): Modifier {
    val hapticName = haptic?.let { HapticCodec.encode(it) }
    fun Modifier.on(block: RcActionScope.() -> Unit): Modifier = feedback(ripple).onGesture(gesture) {
        hapticName?.let { hostAction(it) }
        block()
    }
    return when (action) {
        is Action.Toggle -> env.visibility[action.target]?.let { v -> on { setValue(v.state, v.toggled) } } ?: this
        is Action.Show -> env.visibility[action.target]?.let { v ->
            on { setValue(v.state, RcComponent.Visibility.VISIBLE) }
        } ?: this
        is Action.Event -> {
            val encoded = ActionCodec.encode(action)
            when (val value = action.value?.let { resolveEventValue(env, it) }) {
                is RcFloat -> on { hostAction(encoded, value) }
                is RcText -> on { hostAction(encoded, value) }
                else -> on { hostAction(encoded) }
            }
        }
        is Action.Hide -> env.visibility[action.target]?.let { v ->
            on { setValue(v.state, RcComponent.Visibility.GONE) }
        } ?: this
        else -> on { hostAction(ActionCodec.encode(action)) }
    }
}

private fun Modifier.onGesture(gesture: Gesture, block: RcActionScope.() -> Unit): Modifier = when (gesture) {
    Gesture.Tap -> onClick(block)
    Gesture.LongPress -> onLongClick(block)
    Gesture.DoubleTap -> onDoubleClick(block)
}

/**
 * Long-press and double-tap actions of [m] (T-019); the tap action is applied by the caller. The
 * ripple starts on touch down for every gesture, so a component that has only a long-press or
 * double-tap action gets its `ripple()` here.
 */
private fun Modifier.applyGestures(env: RenderEnv, m: CcModifier): Modifier {
    var r = this
    val ripple = m.ripple != false
    val rippleHere = ripple && m.action == null
    m.longPressAction?.let {
        r =
            r.applyAction(env, it, ripple = rippleHere, gesture = Gesture.LongPress, haptic = m.haptic)
    }
    m.doubleTapAction?.let {
        val first = rippleHere && m.longPressAction == null
        r = r.applyAction(env, it, ripple = first, gesture = Gesture.DoubleTap, haptic = m.haptic)
    }
    return r
}

/** Touch-down feedback: the ripple, or nothing when the component shows its own (expressive button). */
private fun Modifier.feedback(ripple: Boolean): Modifier = if (ripple) ripple() else this

/**
 * Effects of T-019 as the outermost modifiers, so they move, fade and scale the whole component
 * (background, border, children). RC alpha25 (docs/remote-compose.md, behavior 37): `offset` and the
 * layer's translation are both paint-only, so `translate` and `offset` add up to one shift. Without
 * alpha, rotation or scale it is an `offset` modifier (dp, exact from the first frame). With them it
 * goes into the one `graphicsLayer` as a pixel translation (`density()` expression): an `offset`
 * inside the layer would be clipped by the layer's bounds.
 */
private fun Modifier.applyEffects(scope: RcScope, m: CcModifier): Modifier {
    var r = this
    m.zIndex?.let { r = r.zIndex(it) }
    val shift = listOfNotNull(m.translate, m.offset).takeIf { it.isNotEmpty() }
        ?.let { shifts -> shifts.sumOf { it.x.toDouble() }.toFloat() to shifts.sumOf { it.y.toDouble() }.toFloat() }
    if (m.alpha == null && m.rotation == null && m.scale == null) {
        shift?.let { (x, y) -> r = r.offset(x, y) }
        return r
    }
    return r.graphicsLayer {
        m.alpha?.let { alpha = it }
        m.rotation?.let { rotationZ = it }
        m.scale?.let {
            scaleX = it
            scaleY = it
        }
        // The layer's translation is in pixels (not dp like offset): scale by the density.
        shift?.let { (x, y) ->
            translationX(scope.density() * x)
            translationY(scope.density() * y)
        }
    }
}

/** Accessibility semantics (T-016): hidden → cleared; otherwise description, state, role, clickable. */
private fun Modifier.semantics(m: CcModifier, defaultRole: RcRole?, hasAction: Boolean): Modifier {
    val s = m.semantics
    return if (s?.hidden == true) {
        semantics { mode(RcSemanticsMode.ClearAndSet) }
    } else if (s != null || hasAction || defaultRole != null) {
        semantics {
            s?.description?.let { contentDescription(it) }
            s?.stateDescription?.let { stateDescription(it) }
            s?.enabled?.let { enabled(it) }
            val role = s?.role?.toRc() ?: defaultRole ?: if (hasAction) RcRole.Button else null
            role?.let { role(it) }
            if (hasAction) clickable(true)
        }
    } else {
        this
    }
}

/** The content description of an image/icon: none when hidden, else semantics, else alt text. */
internal fun CcModifier.imageDescription(alt: String): String? =
    if (semantics?.hidden == true) null else semantics?.description ?: alt.ifBlank { null }

private fun Modifier.dimension(d: Dimension?, horizontal: Boolean): Modifier = when (d) {
    null, Dimension.Wrap -> this
    Dimension.Fill -> if (horizontal) fillMaxWidth() else fillMaxHeight()
    is Dimension.Dp -> if (horizontal) width(d.value.toFloat()) else height(d.value.toFloat())
}

/** Children of columns (and the screen) fill the width by default; children of rows and boxes wrap. */
internal fun defaultWidth(slot: Slot): Dimension = if (slot.wrapWidth) Dimension.Wrap else Dimension.Fill

/*
 * Units (alpha23). With DENSITY_BEHAVIOR_DP the player multiplies padding, borders, clip radii
 * and width/height (constants *and* expressions) by density, so sizes are written in dp.
 * Font sizes: constants are multiplied by density only (no font scale), expressions not at all
 * -> fonts use the sp() expression below to honor the user's font scale.
 */

/**
 * Writes [value]'s expression to the document now. Workaround (still needed in alpha23): the
 * height(RcFloat) modifier reads the expression id without writing it, giving
 * `Height(EXACT, 0.0)`.
 */
internal fun written(value: RcFloat): RcFloat = value.also { it.toFloat() }

/**
 * [value] sp as a font size. The player sets FONT_SIZE to 14sp in pixels (density and the
 * user's font scale applied), so `FONT_SIZE * value / 14` honors accessibility font scaling.
 */
internal fun RcScope.sp(value: Int): RcSp = RcSp((fontSize() * (value / 14f)).toFloat())
