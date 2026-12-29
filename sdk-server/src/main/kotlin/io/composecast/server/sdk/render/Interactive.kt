package io.composecast.server.sdk.render

import androidx.compose.remote.core.operations.Utils
import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcBorderShape
import androidx.compose.remote.creation.dsl.RcColor
import androidx.compose.remote.creation.dsl.RcContentScale
import androidx.compose.remote.creation.dsl.RcFontWeight
import androidx.compose.remote.creation.dsl.RcHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcPaintStyle
import androidx.compose.remote.creation.dsl.RcRole
import androidx.compose.remote.creation.dsl.RcRowHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcScope
import androidx.compose.remote.creation.dsl.RcShape
import androidx.compose.remote.creation.dsl.RcVerticalPositioning
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.border
import androidx.compose.remote.creation.dsl.clip
import androidx.compose.remote.creation.dsl.fillMaxWidth
import androidx.compose.remote.creation.dsl.height
import androidx.compose.remote.creation.dsl.onClick
import androidx.compose.remote.creation.dsl.onTouchCancel
import androidx.compose.remote.creation.dsl.onTouchDown
import androidx.compose.remote.creation.dsl.onTouchUp
import androidx.compose.remote.creation.dsl.padding
import androidx.compose.remote.creation.dsl.remoteNamedPlatformBitmap
import androidx.compose.remote.creation.dsl.ripple
import androidx.compose.remote.creation.dsl.width
import io.composecast.protocol.ActionCodec
import io.composecast.protocol.ButtonVariant
import io.composecast.protocol.Component
import io.composecast.protocol.Padding
import io.composecast.server.sdk.render.RemoteComposeRenderer.Companion.parseColor

// Components the user taps: buttons (click = hostAction, T-001/T-013) and Expandable, whose
// state lives on the device (T-008).

/** A clickable Box with the brand `primary` color; variants filled / outlined / text. */
internal fun RcScope.renderButton(env: RenderEnv, node: Component.Button, slot: Slot) {
    if (node.variant == ButtonVariant.Expressive) {
        renderExpressiveButton(env, node, slot)
        return
    }
    val primary = env.theme.primary
    val (bg, contentColor, hasBorder) = when (node.variant) {
        ButtonVariant.Filled, ButtonVariant.Expressive -> Triple(primary, env.theme.onPrimary, false)
        ButtonVariant.Outlined -> Triple(null, primary, true)
        ButtonVariant.Text -> Triple(null, primary, false)
    }
    Box(
        modifier = boxModel(
            env,
            node.modifier,
            slot,
            defaultPadding = Padding(BUTTON_PADDING),
            defaultBackground = bg,
            defaultCornerRadius = BUTTON_RADIUS,
            defaultRole = RcRole.Button,
            defaultClickable = true,
        ) {
            var r = it
            if (hasBorder && node.modifier.border == null) {
                r = r.border(1f, BUTTON_RADIUS, primary, RcBorderShape.RoundedRectangle)
            }
            if (node.modifier.action == null) {
                val hasGestures = node.modifier.longPressAction != null || node.modifier.doubleTapAction != null
                r = r.applyAction(
                    env,
                    node.action,
                    ripple = node.modifier.ripple != false && !hasGestures,
                    feedback = node.modifier,
                    prepare = !hasGestures,
                )
            }
            r
        },
        horizontal = RcHorizontalPositioning.Center,
        vertical = RcVerticalPositioning.Center,
    ) {
        buttonContent(env, node, contentColor)
    }
}

/**
 * `variant: expressive` (owner 2026-12-18): filled colors on a pill that morphs into a rounded
 * square while pressed and back on release, like Material 3 Expressive and Wear
 * `remote-material3` `RemoteRoundButton`, with no ripple. The press is a named float set by
 * `onTouchDown`/`onTouchUp`/`onTouchCancel` (the same pattern Wear uses), animated by an expression
 * in `Global { }` (behavior 33: never a bare variable; its change on touch down also restarts the
 * player's frame clock before the click). The shape is drawn behind the content by
 * `canvasOperations`, so `modifier.background` colors it and there is no clip to animate.
 */
private fun RcScope.renderExpressiveButton(env: RenderEnv, node: Component.Button, slot: Slot) {
    val m = node.modifier
    val background = m.background
    // A brand token or no background: a themed color; a literal #RRGGBB: that color.
    val fill: RcColor = when {
        background == null -> env.theme.primary
        else -> env.brandColor(background) ?: remoteColor(parseColor(background))
    }
    val (pressed, press) = global {
        val pressed = remoteNamedFloat("$BUTTON_PRESS_PREFIX${env.newPressId()}", 0f)
        pressed to (pressed * 1f + 0f).anim(BUTTON_PRESS_ANIMATION_S)
    }
    Box(
        modifier = boxModel(
            env,
            m.copy(background = null, action = null, ripple = false),
            slot,
            defaultPadding = Padding(BUTTON_PADDING),
            defaultRole = RcRole.Button,
            defaultClickable = true,
        ) {
            val hasGestures = m.longPressAction != null || m.doubleTapAction != null
            it.onTouchDown { setValue(pressed, 1f) }
                .onTouchUp { setValue(pressed, 0f) }
                .onTouchCancel { setValue(pressed, 0f) }
                .applyAction(env, m.action ?: node.action, ripple = false, feedback = m, prepare = !hasGestures)
        },
        horizontal = RcHorizontalPositioning.Center,
        vertical = RcVerticalPositioning.Center,
    ) {
        canvasOperations(env.writer) {
            val w = componentWidth()
            val h = componentHeight()
            val zero = remoteFloat(0f)
            val pill = h / 2f
            val radius = pill + (density() * EXPRESSIVE_PRESSED_RADIUS - pill) * press
            paint {
                color(fill)
                alpha(1f)
                style(RcPaintStyle.Fill)
            }
            drawRoundRect(zero, zero, w, h, radius, radius)
            // Inside canvasOperations the children are drawn only on request (behavior 33 f).
            drawComponentContent()
        }
        buttonContent(env, node, env.theme.onPrimary)
    }
}

/** A fresh id for a button's press variable name (writer ids are unique per document). */
internal fun RenderEnv.newPressId(): Int = Utils.idFromNan(writer.reserveFloatVariable())

/** Label, with the optional leading icon, of every button variant. */
private fun RcScope.buttonContent(env: RenderEnv, node: Component.Button, contentColor: RcColor) {
    val iconUrl = node.icon
    val clientIconRef = iconUrl?.let { env.clientImageRefs[it] }
    val iconImage = if (clientIconRef != null) null else iconUrl?.let { env.image(it) }
    val iconRcImage = clientIconRef
        ?: if (iconUrl != null && iconImage != null) {
            remoteNamedPlatformBitmap("$IMAGE_NAME_PREFIX$iconUrl", iconImage)
        } else {
            null
        }
    if (iconRcImage != null) {
        Row(
            horizontal = RcRowHorizontalPositioning.Center,
            vertical = RcVerticalPositioning.Center,
        ) {
            Image(
                iconRcImage,
                modifier = Modifier.width(BUTTON_ICON_SIZE).height(BUTTON_ICON_SIZE),
                contentDescription = null,
                contentScale = RcContentScale.Fit,
                alpha = imageAlpha(null),
            )
            Spacer(Modifier.width(BUTTON_ICON_GAP))
            Text(node.label, color = contentColor, fontSize = sp(16), fontWeight = RcFontWeight.W500)
        }
    } else {
        Text(node.label, color = contentColor, fontSize = sp(16), fontWeight = RcFontWeight.W500)
    }
}

internal fun RcScope.renderExpandable(env: RenderEnv, node: Component.Expandable, slot: Slot) {
    // StateLayout always measures and paints child 0 on the first pass (it reads its state id
    // only in paint()), and does not run ComponentData children placed directly inside it.
    // Allocate the state integer in the enclosing scope initialized to 0, and emit the initial
    // branch as child 0 and the toggled branch as child 1.
    val state = remoteInteger(0)

    fun RcScope.collapsedBranch(nextState: Int) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RcShape.roundedCorner(BUTTON_RADIUS, BUTTON_RADIUS, BUTTON_RADIUS, BUTTON_RADIUS))
                .background(env.theme.surface)
                .let { if (node.modifier.ripple != false) it.ripple() else it }
                .onClick { setValue(state, nextState) }
                .padding(14f),
            vertical = RcVerticalPositioning.Center,
        ) {
            Text(
                node.title,
                modifier = Modifier.weight(1f),
                color = env.theme.text,
                fontSize = sp(16),
                fontWeight = RcFontWeight.W500,
            )
            Text("+", color = env.theme.primary, fontSize = sp(18), fontWeight = RcFontWeight.W700)
        }
    }

    fun RcScope.expandedBranch(nextState: Int) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RcShape.roundedCorner(BUTTON_RADIUS, BUTTON_RADIUS, BUTTON_RADIUS, BUTTON_RADIUS))
                .background(env.theme.surface),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .let { if (node.modifier.ripple != false) it.ripple() else it }
                    .onClick { setValue(state, nextState) }
                    .padding(14f),
                vertical = RcVerticalPositioning.Center,
            ) {
                Text(
                    node.title,
                    modifier = Modifier.weight(1f),
                    color = env.theme.text,
                    fontSize = sp(16),
                    fontWeight = RcFontWeight.W500,
                )
                Text("−", color = env.theme.primary, fontSize = sp(18), fontWeight = RcFontWeight.W700)
            }
            Column(modifier = Modifier.fillMaxWidth().padding(start = 14f, end = 14f, bottom = 14f)) {
                renderChildren(env, node.content, Slot(Axis.Vertical) { m, w -> m.weight(w) })
            }
        }
    }

    // StateLayout.paint() in alpha23 overrides Component.paint() without translating by its
    // own (mX, mY), so a StateLayout placed directly in a Column paints at (0, 0) of the
    // Column. Wrapping it in a Box puts the vertical offset on the Box (which translates
    // properly) while StateLayout sits at (0, 0) inside the Box.
    Box(modifier = boxModel(env, node.modifier, slot)) {
        StateLayout(state, modifier = Modifier.fillMaxWidth()) {
            if (node.expanded) {
                expandedBranch(nextState = 1)
                collapsedBranch(nextState = 0)
            } else {
                collapsedBranch(nextState = 1)
                expandedBranch(nextState = 0)
            }
        }
    }
}
