package io.composecast.server.sdk.render

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcCanvasScope
import androidx.compose.remote.creation.dsl.RcFloat
import androidx.compose.remote.creation.dsl.RcFontWeight
import androidx.compose.remote.creation.dsl.RcHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcPaintScope
import androidx.compose.remote.creation.dsl.RcPaintStyle
import androidx.compose.remote.creation.dsl.RcScope
import androidx.compose.remote.creation.dsl.RcStrokeCap
import androidx.compose.remote.creation.dsl.RcTextAlign
import androidx.compose.remote.creation.dsl.RcTextOverflow
import androidx.compose.remote.creation.dsl.RcVerticalPositioning
import androidx.compose.remote.creation.dsl.fillMaxSize
import androidx.compose.remote.creation.dsl.fillMaxWidth
import androidx.compose.remote.creation.dsl.max
import androidx.compose.remote.creation.dsl.min
import io.composecast.protocol.Component
import io.composecast.protocol.Dimension
import io.composecast.protocol.NumberList
import io.composecast.server.sdk.render.RemoteComposeRenderer.Companion.parseColor

// Dashboard components drawn on an RC Canvas (T-047, ADR 0029). Every data value is its own
// float/text/array constant so a data-update document (DOC_DATA_UPDATE) can replace it by id on
// live screens. Rules from docs/remote-compose.md: anim() only on float expressions, never on
// array elements (behavior 19); texts whose value changes get a full width (behavior 20).

/** Seconds a gauge takes to sweep to a new value on a live screen. */
private const val VALUE_ANIMATION_S = 0.8f

/** Ring: track circle, then an arc from 12 o'clock over the value's fraction; label centered on top. */
internal fun RcScope.renderGauge(env: RenderEnv, node: Component.Gauge, slot: Slot) {
    val liveValue = resolveValueRef(env, node.value)
    val staticValue = if (liveValue == null) NumberList.single(node.value) ?: node.min else node.min
    val staticFraction = ((staticValue - node.min) / (node.max - node.min)).coerceIn(0f, 1f)
    val themedColor = node.color?.let(env::brandColor) ?: env.theme.primary
    val explicitColor = node.color?.takeIf { env.brandColor(it) == null }?.let(::parseColor)
    val themedTrack = node.trackColor?.let(env::brandColor) ?: env.theme.outline
    val explicitTrack = node.trackColor?.takeIf { env.brandColor(it) == null }?.let(::parseColor)
    val range = node.max - node.min
    Box(
        modifier = boxModel(
            env,
            node.modifier,
            slot,
            defaultWidth = Dimension.Dp(node.size),
            defaultHeight = Dimension.Dp(node.size),
        ),
        horizontal = RcHorizontalPositioning.Center,
        vertical = RcVerticalPositioning.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = strokePx(node.thickness.toFloat())
            val ring = ringBounds(stroke)
            val fraction = when {
                // A segmented indicator steps through few values: each step fills in, like Wear's
                // (an expression, so anim() works, behavior 33). A plain one follows a dragged slider.
                liveValue != null && node.segments > 1 ->
                    (min(max((liveValue - node.min) / range, 0f), 1f) * 1f + 0f).anim(SEGMENT_STEP_ANIMATION_S)
                liveValue != null -> min(max((liveValue - node.min) / range, 0f), 1f)
                staticFraction > 0f -> remoteFloat(staticFraction).anim(VALUE_ANIMATION_S)
                else -> null
            }
            val trackPaint: RcPaintScope.() -> Unit = {
                if (explicitTrack != null) color(explicitTrack) else color(themedTrack)
                style(RcPaintStyle.Stroke)
                strokeWidth(stroke)
                strokeCap(RcStrokeCap.Round)
            }
            val indicatorPaint: RcPaintScope.() -> Unit = {
                if (explicitColor != null) color(explicitColor) else color(themedColor)
            }
            if (node.segments > 1) {
                drawSegmentedRing(ring, stroke, node.segments, fraction, trackPaint, indicatorPaint)
                return@Canvas
            }
            paint(trackPaint)
            drawArc(ring.left, ring.top, ring.right, ring.bottom, remoteFloat(0f), remoteFloat(FULL_CIRCLE))
            if (fraction != null) {
                paint(indicatorPaint)
                drawArc(ring.left, ring.top, ring.right, ring.bottom, remoteFloat(START_ANGLE), fraction * FULL_CIRCLE)
            }
        }
        if (node.label.isNotBlank()) {
            val fontSize = sp((node.size / GAUGE_LABEL_DIVISOR).coerceAtLeast(MIN_LABEL_SP))
            val dynamicLabel = resolveDynamicText(env, node.label)
            if (dynamicLabel != null) {
                Text(
                    dynamicLabel,
                    modifier = Modifier.fillMaxWidth(),
                    color = env.theme.text,
                    fontSize = fontSize,
                    fontWeight = RcFontWeight.W700,
                    textAlign = RcTextAlign.Center,
                    maxLines = 1,
                )
            } else {
                Text(
                    node.label,
                    modifier = Modifier.fillMaxWidth(),
                    color = env.theme.text,
                    fontSize = fontSize,
                    fontWeight = RcFontWeight.W700,
                    textAlign = RcTextAlign.Center,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * The ring split into [segments] arcs with gaps between them, filled in turn: segment `i` shows
 * `clamp(fraction * segments - i, 0, 1)` of its arc, after Wear `remote-material3`
 * `RemoteSegmentedCircularProgressIndicator` (alpha18). The gap is measured between the round caps,
 * so it is converted from the stroke to degrees on the device, where the radius is known.
 */
private fun RcCanvasScope.drawSegmentedRing(
    ring: Ring,
    stroke: RcFloat,
    segments: Int,
    fraction: RcFloat?,
    trackPaint: RcPaintScope.() -> Unit,
    indicatorPaint: RcPaintScope.() -> Unit,
) {
    // Each step is committed as its own expression: RC expressions have a length limit (the
    // ring bounds are expressions already).
    val radius = ((ring.right - ring.left) / 2f).flush()
    val gap = (stroke * ((1f + SEGMENT_GAP_OF_STROKE) * DEGREES_PER_RADIAN) / radius).flush()
    val segmentSweep = FULL_CIRCLE / segments
    val arcSweep = max(gap * -1f + segmentSweep, 0f).flush()
    paint(trackPaint)
    for (i in 0 until segments) {
        val start = (gap / 2f + (START_ANGLE + i * segmentSweep)).flush()
        drawArc(ring.left, ring.top, ring.right, ring.bottom, start, arcSweep)
    }
    if (fraction == null) return
    paint(indicatorPaint)
    for (i in 0 until segments) {
        val start = (gap / 2f + (START_ANGLE + i * segmentSweep)).flush()
        val filled = min(max(fraction * segments.toFloat() - i.toFloat(), 0f), 1f)
        drawArc(ring.left, ring.top, ring.right, ring.bottom, start, arcSweep * filled)
    }
}

/** A line width in dp as pixels of the screen: paint widths are pixels, thinner on a denser screen. */
internal fun RcCanvasScope.strokePx(dp: Float): RcFloat = (density() * dp).flush()

private class Ring(val left: RcFloat, val top: RcFloat, val right: RcFloat, val bottom: RcFloat)

/** The largest centered square of the canvas, inset by half the stroke so the ring is not clipped. */
private fun RcCanvasScope.ringBounds(stroke: RcFloat): Ring {
    val w = componentWidth()
    val h = componentHeight()
    val side = w.min(h) - stroke
    val left = (w - side) / 2f
    val top = (h - side) / 2f
    return Ring(left, top, left + side, top + side)
}

/**
 * Polyline through the values scaled into the canvas; the values are normalized to 0..1 on the
 * server (min/max given or their own range), so the device only multiplies by the height.
 */
internal fun RcScope.renderSparkline(env: RenderEnv, node: Component.Sparkline, slot: Slot) {
    val values = NumberList.parse(node.values)
    val low = node.min ?: values.minOrNull() ?: 0f
    val high = node.max ?: values.maxOrNull() ?: 1f
    val range = (high - low).takeIf { it > 0f } ?: 1f
    val normalized = values.map { ((it - low) / range).coerceIn(0f, 1f) }.toFloatArray()
    Canvas(
        boxModel(env, node.modifier, slot, defaultWidth = Dimension.Fill, defaultHeight = Dimension.Dp(node.height)),
    ) {
        if (normalized.size < 2) return@Canvas
        val points = remoteFloatArray(normalized)
        val stroke = strokePx(node.thickness.toFloat())
        val w = componentWidth() - stroke
        val h = componentHeight() - stroke
        val inset = (stroke / 2f).flush()
        val themedColor = node.color?.let(env::brandColor) ?: env.theme.primary
        val explicitColor = node.color?.takeIf { env.brandColor(it) == null }?.let(::parseColor)
        paint {
            if (explicitColor != null) color(explicitColor) else color(themedColor)
            style(RcPaintStyle.Stroke)
            strokeWidth(stroke)
            strokeCap(RcStrokeCap.Round)
        }
        val last = normalized.size - 1f
        for (i in 0 until normalized.size - 1) {
            drawLine(
                w * (i / last) + inset,
                h - points[i] * h + inset,
                w * ((i + 1) / last) + inset,
                h - points[i + 1] * h + inset,
            )
        }
    }
}

/** Label (muted), the value (large, bold), caption (muted, small); texts full width for live updates. */
internal fun RcScope.renderKpi(env: RenderEnv, node: Component.Kpi, slot: Slot) {
    val muted = env.theme.mutedText
    Column(boxModel(env, node.modifier, slot, defaultWidth = Dimension.Fill)) {
        if (node.label.isNotBlank()) {
            val dynamicLabel = resolveDynamicText(env, node.label)
            if (dynamicLabel != null) {
                Text(
                    dynamicLabel,
                    modifier = Modifier.fillMaxWidth(),
                    color = muted,
                    fontSize = sp(KPI_LABEL_SP),
                    maxLines = 1,
                )
            } else {
                Text(
                    node.label,
                    modifier = Modifier.fillMaxWidth(),
                    color = muted,
                    fontSize = sp(KPI_LABEL_SP),
                    maxLines = 1,
                )
            }
        }
        val themedValueColor = node.color?.let(env::brandColor) ?: env.theme.text
        val explicitValueColor = node.color?.takeIf { env.brandColor(it) == null }?.let(::parseColor)
        val dynamicValue = resolveDynamicText(env, node.value)
        if (dynamicValue != null) {
            if (explicitValueColor != null) {
                Text(
                    dynamicValue,
                    modifier = Modifier.fillMaxWidth(),
                    color = explicitValueColor,
                    fontSize = sp(KPI_VALUE_SP),
                    fontWeight = RcFontWeight.W700,
                    maxLines = 1,
                    overflow = RcTextOverflow.Ellipsis,
                )
            } else {
                Text(
                    dynamicValue,
                    modifier = Modifier.fillMaxWidth(),
                    color = themedValueColor,
                    fontSize = sp(KPI_VALUE_SP),
                    fontWeight = RcFontWeight.W700,
                    maxLines = 1,
                    overflow = RcTextOverflow.Ellipsis,
                )
            }
        } else if (explicitValueColor != null) {
            Text(
                node.value,
                modifier = Modifier.fillMaxWidth(),
                color = explicitValueColor,
                fontSize = sp(KPI_VALUE_SP),
                fontWeight = RcFontWeight.W700,
                maxLines = 1,
                overflow = RcTextOverflow.Ellipsis,
            )
        } else {
            Text(
                node.value,
                modifier = Modifier.fillMaxWidth(),
                color = themedValueColor,
                fontSize = sp(KPI_VALUE_SP),
                fontWeight = RcFontWeight.W700,
                maxLines = 1,
                // A value wider than the card ends in "…" rather than being cut mid-character.
                overflow = RcTextOverflow.Ellipsis,
            )
        }
        if (node.caption.isNotBlank()) {
            val dynamicCaption = resolveDynamicText(env, node.caption)
            if (dynamicCaption != null) {
                Text(
                    dynamicCaption,
                    modifier = Modifier.fillMaxWidth(),
                    color = muted,
                    fontSize = sp(KPI_CAPTION_SP),
                    maxLines = 1,
                )
            } else {
                Text(
                    node.caption,
                    modifier = Modifier.fillMaxWidth(),
                    color = muted,
                    fontSize = sp(KPI_CAPTION_SP),
                    maxLines = 1,
                )
            }
        }
    }
}

private const val FULL_CIRCLE = 360f

/** Arcs start at 3 o'clock in RC (Android canvas); -90° starts the value at 12 o'clock. */
private const val START_ANGLE = -90f

/** Visible gap between two ring segments, as a share of the stroke (the caps come on top). */
private const val SEGMENT_GAP_OF_STROKE = 1f
private const val DEGREES_PER_RADIAN = 57.29578f
private const val GAUGE_LABEL_DIVISOR = 5
private const val MIN_LABEL_SP = 12
private const val KPI_LABEL_SP = 14
private const val KPI_VALUE_SP = 32
private const val KPI_CAPTION_SP = 12
