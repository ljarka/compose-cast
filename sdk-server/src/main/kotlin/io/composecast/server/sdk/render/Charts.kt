package io.composecast.server.sdk.render

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcCanvasScope
import androidx.compose.remote.creation.dsl.RcColor
import androidx.compose.remote.creation.dsl.RcFloat
import androidx.compose.remote.creation.dsl.RcPaintScope
import androidx.compose.remote.creation.dsl.RcPaintStyle
import androidx.compose.remote.creation.dsl.RcRowHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcScope
import androidx.compose.remote.creation.dsl.RcStrokeCap
import androidx.compose.remote.creation.dsl.fillMaxWidth
import androidx.compose.remote.creation.dsl.height
import androidx.compose.remote.creation.dsl.max
import androidx.compose.remote.creation.dsl.min
import io.composecast.protocol.ChartKind
import io.composecast.protocol.Component
import io.composecast.protocol.Dimension
import io.composecast.protocol.Gradient
import io.composecast.protocol.GradientKind
import io.composecast.protocol.NumberList
import io.composecast.server.sdk.render.RemoteComposeRenderer.Companion.parseColor
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// Charts and indicators drawn on an RC Canvas (T-018), next to the dashboard components (T-047).
// Canvas coordinates are pixels (behavior 9); everything is derived from componentWidth() /
// componentHeight() so the drawing scales with the width.

/** Seconds a progress bar takes to fill to a new value on a live screen (same as a gauge). */
private const val PROGRESS_ANIMATION_S = 0.8f
private const val PROGRESS_SEGMENT_GAP_DP = 4f
private const val BAR_GAP_FRACTION = 0.22f
private const val BAR_CORNER_FRACTION = 0.18f
private const val AREA_STROKE_DP = 2f
private const val AREA_FILL_ALPHA = 0.22f
private const val CHART_MAX_LABELS = 6
private const val CHART_LABEL_GAP_DP = 6f
private const val CHART_LABEL_SP = 11
private const val STAR_POINTS = 5
private const val STAR_INNER_RATIO = 0.382f
private const val STAR_GAP_RATIO = 0.2f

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
        if (node.segments > 1) {
            val gap = segmentGap()
            val width = segmentWidth(node.segments, gap)
            for (i in 0 until node.segments) {
                val left = ((width + gap) * i.toFloat()).flush()
                drawRoundRect(left, zero, left + width, h, radius, radius)
            }
        } else {
            drawRoundRect(zero, zero, w, h, radius, radius)
        }
        val fraction = when {
            // A segmented indicator steps through few values: each step fills in, like Wear's
            // (an expression, so anim() works, behavior 33). A plain one follows a dragged slider.
            liveValue != null && node.segments > 1 ->
                (min(max((liveValue - node.min) / range, 0f), 1f) * 1f + 0f).anim(SEGMENT_STEP_ANIMATION_S)
            liveValue != null -> min(max((liveValue - node.min) / range, 0f), 1f)
            staticFraction > 0f -> remoteFloat(staticFraction).anim(PROGRESS_ANIMATION_S)
            else -> null
        } ?: return@Canvas
        paint { useColor(env, node.color, env.theme.primary) }
        if (node.segments > 1) {
            drawSegmentFills(node.segments, fraction)
            return@Canvas
        }
        drawPillFill(zero, w * fraction, h)
    }
}

/** A pill `max(fill, height)` wide clipped to [fill]: a rounded start, then a rounded end, 0 = nothing. */
private fun RcCanvasScope.drawPillFill(left: RcFloat, fill: RcFloat, h: RcFloat) {
    val zero = remoteFloat(0f)
    val radius = h / 2f
    save()
    clipRect(left, zero, left + fill, h)
    drawRoundRect(left, zero, left + max(fill, h), h, radius, radius)
    restore()
}

/** Width of one segment of a bar with [segments] pills and [gap] between them. */
private fun RcCanvasScope.segmentWidth(segments: Int, gap: RcFloat): RcFloat =
    ((componentWidth() - gap * (segments - 1).toFloat()) / segments.toFloat()).flush()

private fun RcCanvasScope.segmentGap(): RcFloat = (density() * PROGRESS_SEGMENT_GAP_DP).flush()

/** Segment `i` filled to `clamp(fraction * segments - i, 0, 1)`, like the segmented ring. */
private fun RcCanvasScope.drawSegmentFills(segments: Int, fraction: RcFloat) {
    val gap = segmentGap()
    val width = segmentWidth(segments, gap)
    val h = componentHeight()
    for (i in 0 until segments) {
        val left = ((width + gap) * i.toFloat()).flush()
        val filled = min(max(fraction * segments.toFloat() - i.toFloat(), 0f), 1f)
        drawPillFill(left, width * filled, h)
    }
}

/**
 * Bar or area chart of [Component.Chart.values], normalized to 0..1 on the server into one
 * `remoteFloatArray` (so live data updates replace the array by id while keeping the bar count
 * fixed). Optional [Component.Chart.labels] are sampled to at most [CHART_MAX_LABELS] evenly
 * spaced muted texts below the canvas.
 */
internal fun RcScope.renderChart(env: RenderEnv, node: Component.Chart, slot: Slot) {
    val values = NumberList.parse(node.values)
    val low = node.min ?: when (node.kind) {
        ChartKind.Bar -> minOf(0f, values.minOrNull() ?: 0f)
        ChartKind.Area -> values.minOrNull() ?: 0f
    }
    val high = node.max ?: values.maxOrNull() ?: 1f
    val range = (high - low).takeIf { it > 0f } ?: 1f
    val normalized = values.map { ((it - low) / range).coerceIn(0f, 1f) }.toFloatArray()
    val shownLabels = sampleChartLabels(node.labels, CHART_MAX_LABELS)

    if (shownLabels.isEmpty()) {
        Canvas(
            boxModel(
                env,
                node.modifier,
                slot,
                defaultWidth = Dimension.Fill,
                defaultHeight = Dimension.Dp(node.height),
            ),
        ) {
            drawChartCanvas(env, node, normalized)
        }
    } else {
        Column(boxModel(env, node.modifier, slot, defaultWidth = Dimension.Fill)) {
            Canvas(Modifier.fillMaxWidth().height(node.height.toFloat())) {
                drawChartCanvas(env, node, normalized)
            }
            Spacer(Modifier.height(CHART_LABEL_GAP_DP))
            Row(Modifier.fillMaxWidth(), horizontal = RcRowHorizontalPositioning.SpaceBetween) {
                for (label in shownLabels) {
                    Text(
                        label,
                        color = env.theme.mutedText,
                        fontSize = sp(CHART_LABEL_SP),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

private fun RcCanvasScope.drawChartCanvas(env: RenderEnv, node: Component.Chart, normalized: FloatArray) {
    if (normalized.size < 2) return
    when (node.kind) {
        ChartKind.Bar -> drawBarChart(env, node, normalized)
        ChartKind.Area -> drawAreaChart(env, node, normalized)
    }
}

private fun RcCanvasScope.drawBarChart(env: RenderEnv, node: Component.Chart, normalized: FloatArray) {
    val points = remoteFloatArray(normalized)
    val w = componentWidth()
    val h = componentHeight()
    val slotW = w / normalized.size.toFloat()
    val gap = slotW * BAR_GAP_FRACTION
    val barW = slotW - gap
    val radius = barW * BAR_CORNER_FRACTION
    paint {
        useColor(env, node.color, env.theme.primary)
        style(RcPaintStyle.Fill)
    }
    for (i in normalized.indices) {
        val left = slotW * i.toFloat() + gap / 2f
        val top = h - points[i] * h
        drawRoundRect(left, top, left + barW, h, radius, radius)
    }
}

private fun RcCanvasScope.drawAreaChart(env: RenderEnv, node: Component.Chart, normalized: FloatArray) {
    val points = remoteFloatArray(normalized)
    val stroke = strokePx(AREA_STROKE_DP)
    val w = componentWidth() - stroke
    val h = componentHeight() - stroke
    val inset = (stroke / 2f).flush()
    val last = normalized.size - 1f
    val bottom = (h + inset).toFloat()
    val areaPath = remotePathData {
        moveTo(inset.toFloat(), bottom)
        for (i in normalized.indices) {
            lineTo((w * (i / last) + inset).toFloat(), (h - points[i] * h + inset).toFloat())
        }
        lineTo((w + inset).toFloat(), bottom)
        close()
    }
    paint {
        useColor(env, node.color, env.theme.primary)
        alpha(AREA_FILL_ALPHA)
        style(RcPaintStyle.Fill)
    }
    drawPath(areaPath)
    // Reset alpha to 1f so paint state does not leak to the line or later nodes (behavior 22).
    paint {
        useColor(env, node.color, env.theme.primary)
        alpha(1f)
        style(RcPaintStyle.Stroke)
        strokeWidth(stroke)
        strokeCap(RcStrokeCap.Round)
    }
    for (i in 0 until normalized.size - 1) {
        drawLine(
            w * (i / last) + inset,
            h - points[i] * h + inset,
            w * ((i + 1) / last) + inset,
            h - points[i + 1] * h + inset,
        )
    }
}

/** At most [maxCount] evenly spaced labels (e.g. 24 labels with maxCount 6 → every 4th). */
internal fun sampleChartLabels(labels: List<String>, maxCount: Int = CHART_MAX_LABELS): List<String> {
    if (labels.size <= maxCount) return labels
    val step = (labels.size + maxCount - 1) / maxCount
    return labels.indices.step(step).map { labels[it] }
}

/**
 * Row of [Component.Rating.max] 5-point stars drawn on one canvas, reusing a single unit star
 * path. Fractional values (e.g. `4.5`) draw the track star underneath and clip the filled star to
 * its fraction.
 */
internal fun RcScope.renderRating(env: RenderEnv, node: Component.Rating, slot: Slot) {
    val count = node.max
    val rating = (NumberList.single(node.value) ?: 0f).coerceIn(0f, count.toFloat())
    val defaultWidthDp = ((count + (count - 1) * STAR_GAP_RATIO) * node.size).toInt().coerceAtLeast(node.size)
    Canvas(
        boxModel(
            env,
            node.modifier,
            slot,
            defaultWidth = Dimension.Dp(defaultWidthDp),
            defaultHeight = Dimension.Dp(node.size),
        ),
    ) {
        val w = componentWidth()
        val h = componentHeight()
        val starPx = min(h, w / (count + (count - 1) * STAR_GAP_RATIO))
        val stepPx = starPx * (1f + STAR_GAP_RATIO)
        val topPx = (h - starPx) / 2f
        val starPath = remotePathData {
            val vertices = STAR_POINTS * 2
            for (v in 0 until vertices) {
                val radius = if (v % 2 == 0) 0.5 else 0.5 * STAR_INNER_RATIO
                val angle = -PI / 2.0 + v * PI / STAR_POINTS
                val px = (0.5 + radius * cos(angle)).toFloat()
                val py = (0.5 + radius * sin(angle)).toFloat()
                if (v == 0) moveTo(px, py) else lineTo(px, py)
            }
            close()
        }
        for (i in 0 until count) {
            val x = stepPx * i.toFloat()
            val fillFraction = (rating - i).coerceIn(0f, 1f)
            if (fillFraction < 1f) {
                paint {
                    useColor(env, node.trackColor, env.theme.outline)
                    style(RcPaintStyle.Fill)
                }
                save()
                translate(x, topPx)
                scale(starPx, starPx)
                drawPath(starPath)
                restore()
            }
            if (fillFraction > 0f) {
                paint {
                    useColor(env, node.color, env.theme.primary)
                    style(RcPaintStyle.Fill)
                }
                save()
                if (fillFraction < 1f) {
                    clipRect(x, topPx, x + starPx * fillFraction, topPx + starPx)
                }
                translate(x, topPx)
                scale(starPx, starPx)
                drawPath(starPath)
                restore()
            }
        }
    }
}

/** Paints a linear or radial [gradient] across the enclosing component with themed [RcColor] stops. */
internal fun RcScope.renderGradientCanvas(env: RenderEnv, gradient: Gradient) {
    val stops = gradient.colors.map { raw -> env.brandColor(raw) ?: remoteColor(parseColor(raw)) }
    canvasOperations(env.writer) {
        val w = componentWidth()
        val h = componentHeight()
        val zero = remoteFloat(0f)
        val cx = w / 2f
        val cy = h / 2f
        paint {
            color(0xFFFFFFFF.toInt())
            alpha(1f)
            style(RcPaintStyle.Fill)
            when (gradient.kind) {
                GradientKind.Linear -> {
                    val rad = Math.toRadians(gradient.angle.toDouble())
                    val dx = w * (cos(rad) / 2.0).toFloat()
                    val dy = h * (sin(rad) / 2.0).toFloat()
                    linearGradient(cx - dx, cy - dy, cx + dx, cy + dy, stops)
                }
                GradientKind.Radial -> {
                    val radius = max((cx * cx + cy * cy).sqrt(), 1f)
                    radialGradient(cx, cy, radius, stops)
                }
            }
        }
        drawRect(zero, zero, w, h)
        // Clear shader so gradient paint state does not leak to children or later nodes (behavior 22).
        paint { clearShader() }
        drawComponentContent()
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
