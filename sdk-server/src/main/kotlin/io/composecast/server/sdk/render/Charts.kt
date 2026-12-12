package io.composecast.server.sdk.render

import androidx.compose.remote.creation.dsl.RcColor
import androidx.compose.remote.creation.dsl.RcPaintScope
import androidx.compose.remote.creation.dsl.RcPaintStyle
import androidx.compose.remote.creation.dsl.RcScope
import androidx.compose.remote.creation.dsl.max
import androidx.compose.remote.creation.dsl.min
import io.composecast.protocol.Component
import io.composecast.protocol.Dimension
import io.composecast.protocol.NumberList
import io.composecast.server.sdk.render.RemoteComposeRenderer.Companion.parseColor

// Charts and indicators drawn on an RC Canvas (T-018), next to the dashboard components (T-047).
// Canvas coordinates are pixels (behavior 9); everything is derived from componentWidth() /
// componentHeight() so the drawing scales with the width.

/** Seconds a progress bar takes to fill to a new value on a live screen (same as a gauge). */
private const val PROGRESS_ANIMATION_S = 0.8f

/**
 * Rounded track, then the fill: a pill `max(fill, height)` wide clipped to the fill width, so a
 * small value shows a rounded start, a larger one a rounded end, and 0 shows nothing.
 */
internal fun RcScope.renderProgress(env: RenderEnv, node: Component.Progress, slot: Slot) {
    val liveValue = resolveValueRef(env, node.value)
    val staticValue = if (liveValue == null) NumberList.single(node.value) ?: node.min else node.min
    val staticFraction = ((staticValue - node.min) / (node.max - node.min)).coerceIn(0f, 1f)
    val range = node.max - node.min
    Canvas(
        boxModel(env, node.modifier, slot, defaultWidth = Dimension.Fill, defaultHeight = Dimension.Dp(node.height)),
    ) {
        val w = componentWidth()
        val h = componentHeight()
        val radius = h / 2f
        val zero = remoteFloat(0f)
        paint {
            useColor(env, node.trackColor, env.theme.outline)
            style(RcPaintStyle.Fill)
        }
        drawRoundRect(zero, zero, w, h, radius, radius)
        val fraction = when {
            liveValue != null -> min(max((liveValue - node.min) / range, 0f), 1f)
            staticFraction > 0f -> remoteFloat(staticFraction).anim(PROGRESS_ANIMATION_S)
            else -> null
        } ?: return@Canvas
        val fill = w * fraction
        paint { useColor(env, node.color, env.theme.primary) }
        save()
        clipRect(zero, zero, fill, h)
        drawRoundRect(zero, zero, max(fill, h), h, radius, radius)
        restore()
    }
}

/** Paints with [raw] (a brand token or `#AARRGGBB`), or [default] (a themed color) when unset. */
private fun RcPaintScope.useColor(env: RenderEnv, raw: String?, default: RcColor) {
    val themed = raw?.let(env::brandColor)
    when {
        raw == null -> color(default)
        themed != null -> color(themed)
        else -> color(parseColor(raw))
    }
}
