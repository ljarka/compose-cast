package io.composecast.server.sdk.render

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcCanvasScope
import androidx.compose.remote.creation.dsl.RcColumnVerticalPositioning
import androidx.compose.remote.creation.dsl.RcFloat
import androidx.compose.remote.creation.dsl.RcFontWeight
import androidx.compose.remote.creation.dsl.RcHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcPaintStyle
import androidx.compose.remote.creation.dsl.RcScope
import androidx.compose.remote.creation.dsl.RcStrokeCap
import androidx.compose.remote.creation.dsl.RcText
import androidx.compose.remote.creation.dsl.RcTextAlign
import androidx.compose.remote.creation.dsl.RcVerticalPositioning
import androidx.compose.remote.creation.dsl.fillMaxSize
import androidx.compose.remote.creation.dsl.fillMaxWidth
import androidx.compose.remote.creation.dsl.max
import io.composecast.protocol.Component
import io.composecast.protocol.Dimension
import io.composecast.protocol.NumberList
import io.composecast.server.sdk.render.RemoteComposeRenderer.Companion.parseColor
import kotlin.math.roundToInt

/**
 * Ring of arcs sized by their share (T-096). A segment bound to `{{values.x}}`/`{{host.x}}` is an
 * on-device float, so the arcs and the total follow a slider with no round trip; the shares and
 * the total are then expressions, each committed on its own (RC expressions have a length limit).
 * With only static values everything is computed here and written as constants.
 */
internal fun RcScope.renderDonut(env: RenderEnv, node: Component.Donut, slot: Slot) {
    val live = node.segments.map { resolveValueRef(env, it.value) }
    val static = node.segments.map { NumberList.single(it.value)?.coerceAtLeast(0f) ?: 0f }
    val anyLive = live.any { it != null }
    val staticSum = node.segments.indices.filter { live[it] == null }.sumOf { static[it].toDouble() }.toFloat()
    // On-device sum of the bound values plus the static ones (null when nothing is bound).
    val liveSum: RcFloat? = if (!anyLive) {
        null
    } else {
        live.filterNotNull().reduce { acc, v -> (acc + max(v, 0f)).flush() }.let { (it + staticSum).flush() }
    }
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
        Canvas(Modifier.fillMaxSize()) { drawDonutRing(env, node, live, static, staticSum, liveSum) }
        val center: RcText? = when {
            node.showTotal && liveSum != null -> roundedText(liveSum) + remoteText(node.unit)
            node.showTotal -> remoteText("${staticSum.roundToInt()}${node.unit}")
            node.label.isNotBlank() -> resolveDynamicText(env, node.label) ?: remoteText(node.label)
            else -> null
        }
        val caption = node.caption.takeIf { it.isNotBlank() }?.let { resolveDynamicText(env, it) ?: remoteText(it) }
        if (center != null || caption != null) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontal = RcHorizontalPositioning.Center,
                vertical = RcColumnVerticalPositioning.Center,
            ) {
                center?.let {
                    donutText(
                        env,
                        node.labelColor,
                        it,
                        sp((node.size / LABEL_DIVISOR).coerceAtLeast(MIN_LABEL_SP)),
                        RcFontWeight.W700,
                    )
                }
                caption?.let { donutText(env, node.labelColor, it, sp(CAPTION_SP), RcFontWeight.W400) }
            }
        }
    }
}

/** The frame rings, the track and one arc per segment, from 12 o'clock clockwise. */
private fun RcCanvasScope.drawDonutRing(
    env: RenderEnv,
    node: Component.Donut,
    live: List<RcFloat?>,
    static: List<Float>,
    staticSum: Float,
    liveSum: RcFloat?,
) {
    val stroke = node.thickness.toFloat()
    // Everything in pixels: thickness is dp, so it is scaled by the density on the device.
    val px = (density() * stroke).flush()
    val cx = (componentWidth() / 2f).flush()
    val cy = (componentHeight() / 2f).flush()
    val outer = (componentWidth().min(componentHeight()) / 2f).flush()
    val frameColor = node.frameColor
    val arcRadius: RcFloat
    if (frameColor != null) {
        // Thin rings outside and inside the arcs, with some air between them and the arcs.
        val frame = (px * FRAME_OF_STROKE).flush()
        val air = (px * FRAME_GAP_OF_STROKE).flush()
        arcRadius = (outer - frame - air - px / 2f).flush()
        paint {
            useColor(env, frameColor)
            style(RcPaintStyle.Stroke)
            strokeWidth(frame)
        }
        drawCircle(cx, cy, (outer - frame / 2f).flush())
        drawCircle(cx, cy, (arcRadius - px / 2f - air - frame / 2f).flush())
    } else {
        arcRadius = (outer - px / 2f).flush()
    }
    val left = (cx - arcRadius).flush()
    val top = (cy - arcRadius).flush()
    val right = (cx + arcRadius).flush()
    val bottom = (cy + arcRadius).flush()
    val track = node.trackColor
    // Under the arcs: the given track, or the outline color when there is no frame.
    if (track != null || frameColor == null) {
        paint {
            if (track != null) useColor(env, track) else color(env.theme.outline)
            style(RcPaintStyle.Stroke)
            strokeWidth(px)
        }
        drawCircle(cx, cy, arcRadius)
    }
    // Degrees left between neighbors: the round caps (half a stroke each) plus the gap.
    val gap = if (node.segments.size > 1) {
        (px * ((1f + GAP_OF_STROKE) * DEGREES_PER_RADIAN) / arcRadius).flush()
    } else {
        remoteFloat(0f)
    }
    val total = node.total
    val denominator: RcFloat = when {
        liveSum != null && total != null -> max(liveSum, total).flush()
        liveSum != null -> max(liveSum, MIN_SUM).flush()
        else -> remoteFloat(maxOf(staticSum, total ?: MIN_SUM, MIN_SUM))
    }
    val degreesPerUnit = (remoteFloat(FULL_CIRCLE) / denominator).flush()
    var before: RcFloat = remoteFloat(0f)
    node.segments.forEachIndexed { i, segment ->
        val value: RcFloat = live[i]?.let { max(it, 0f).flush() } ?: remoteFloat(static[i])
        val start = (before * degreesPerUnit + gap / 2f + START_ANGLE).flush()
        val sweep = max(value * degreesPerUnit - gap, 0f).flush()
        paint {
            val themed = env.brandColor(segment.color)
            if (themed != null) color(themed) else color(parseColor(segment.color))
            style(RcPaintStyle.Stroke)
            strokeWidth(px)
            strokeCap(RcStrokeCap.Round)
        }
        drawArc(left, top, right, bottom, start, sweep)
        before = (before + value).flush()
    }
}

private fun RcScope.donutText(
    env: RenderEnv,
    raw: String?,
    text: RcText,
    size: androidx.compose.remote.creation.dsl.RcSp,
    weight: RcFontWeight,
) {
    val themed = raw?.let(env::brandColor)
    val modifier = Modifier.fillMaxWidth()
    if (raw != null && themed == null) {
        Text(
            text,
            modifier = modifier,
            color = parseColor(raw),
            fontSize = size,
            fontWeight = weight,
            textAlign = RcTextAlign.Center,
            maxLines = 1,
        )
    } else {
        Text(
            text,
            modifier = modifier,
            color = themed ?: env.theme.text,
            fontSize = size,
            fontWeight = weight,
            textAlign = RcTextAlign.Center,
            maxLines = 1,
        )
    }
}

private const val FULL_CIRCLE = 360f
private const val START_ANGLE = -90f
private const val GAP_OF_STROKE = 1.2f
private const val FRAME_OF_STROKE = 0.55f
private const val FRAME_GAP_OF_STROKE = 0.8f
private const val DEGREES_PER_RADIAN = 57.29578f
private const val MIN_SUM = 0.0001f
private const val LABEL_DIVISOR = 5
private const val MIN_LABEL_SP = 12
private const val CAPTION_SP = 14

private fun androidx.compose.remote.creation.dsl.RcPaintScope.useColor(env: RenderEnv, raw: String) {
    val themed = env.brandColor(raw)
    if (themed != null) color(themed) else color(parseColor(raw))
}
