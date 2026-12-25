package io.composecast.server.sdk.render

import androidx.compose.remote.core.operations.Utils
import androidx.compose.remote.core.operations.layout.managers.BoxLayout
import androidx.compose.remote.core.operations.layout.modifiers.ScrollModifierOperation
import androidx.compose.remote.creation.Rc
import androidx.compose.remote.creation.RemoteComposeWriter
import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcFloat
import androidx.compose.remote.creation.dsl.RcPaintStyle
import androidx.compose.remote.creation.dsl.RcScope
import androidx.compose.remote.creation.dsl.ceil
import androidx.compose.remote.creation.dsl.computePosition
import androidx.compose.remote.creation.dsl.fillMaxWidth
import androidx.compose.remote.creation.dsl.floor
import androidx.compose.remote.creation.dsl.height
import androidx.compose.remote.creation.dsl.ifElse
import androidx.compose.remote.creation.dsl.max
import androidx.compose.remote.creation.dsl.min
import androidx.compose.remote.creation.dsl.touchPosX
import androidx.compose.remote.creation.dsl.width
import androidx.compose.remote.creation.modifiers.RecordingModifier
import androidx.compose.remote.creation.modifiers.RectShape
import io.composecast.protocol.Component
import io.composecast.server.sdk.render.RemoteComposeRenderer.Companion.parseColor

/**
 * Pages next to each other in a horizontal scroll that comes to rest on a page, with dots below (T-106, ADR 0071).
 *
 * The pages are not a row: a scrolling row takes its height from pages squeezed into the visible width, so their
 * texts wrap into more lines than they are drawn with (docs/remote-compose.md, behavior 21). A box measures
 * every page at its own width, and `computePosition` puts it in its place, for touches too.
 */
internal fun RcScope.renderCarousel(env: RenderEnv, node: Component.Carousel, slot: Slot) = Column(
    modifier = boxModel(env, node.modifier, slot),
) {
    val pages = node.children
    if (pages.size < 2) {
        renderChildren(env, pages, Slot(Axis.Vertical))
        return@Column
    }
    val pageWidth = pageWidth(env, node.pageFraction)
    val scroll = PageScroll(this, env.writer, pageWidth, node.spacing)
    env.writer.startBox(
        recordingModifier(Modifier.fillMaxWidth()).clip(RectShape(0f, 0f, 0f, 0f)).then(scroll),
        BoxLayout.START,
        BoxLayout.TOP,
    )
    pages.forEachIndexed { i, page ->
        val place = if (i == 0) Modifier else Modifier.computePosition { x = scroll.step * i.toFloat() }
        Box(place.width(written(pageWidth))) { renderNode(env, page, Slot(Axis.Vertical)) }
    }
    // Gives the scroll its length. It comes last: the player scrolls no further than to the last child's x.
    val length = (pageWidth + node.spacing.toFloat()) * pages.size.toFloat() - node.spacing.toFloat()
    Box(Modifier.width(written(length)).height(0f)) {}
    env.writer.endBox()
    if (node.indicator) renderIndicator(env, node, scroll)
}

/**
 * The width of a page in dp, measured by an empty box as wide as the carousel. RC's `fillParentMaxWidth` gives
 * a page the right width, but its content is measured without a limit: a card or a button inside is as wide
 * as the whole row and gets cut (docs/remote-compose.md, behavior 42).
 *
 * The measured width reaches the pages a few frames late, so until then they take the width of the screen's
 * content, which is the right one unless the carousel is in a narrower container.
 */
private fun RcScope.pageWidth(env: RenderEnv, fraction: Float): RcFloat {
    lateinit var width: RcFloat
    Box(Modifier.fillMaxWidth().height(0f)) { width = RcFloat(env.writer.addComponentWidthValue()) }
    lateinit var result: RcFloat
    global {
        // The player starts the value at 0 or 1 pixel.
        val content = windowWidth() - density() * env.screenPaddingX
        result = (ifElse(width - 1f, width, content) * fraction / density()).flush()
    }
    return result
}

/**
 * A horizontal scroll that comes to rest on a page. The finger may take it only to the nearest page on either
 * side of where it is now, and those bounds move along with it: a swipe, however fast, ends on the next page,
 * and a page caught while it still moves ends on one too. RC's own stop modes do one or the other
 * (docs/remote-compose.md, behavior 42).
 *
 * The finger moves [travel], [PAGE] units per page, and not pixels: the player settles in `distance / 14`
 * seconds and at most 2, so 500 pixels would take 2 s, and the web player refuses another easing.
 */
private class PageScroll(scope: RcScope, writer: RemoteComposeWriter, pageWidth: RcFloat, spacing: Int) :
    RecordingModifier.Element {
    private val travel = RcFloat(writer.addFloatConstant(0f))

    /** Set by the player, which needs a place for it. */
    private val contentWidth = RcFloat(writer.reserveFloatVariable())

    /** The largest [position]: the last page ends at the right edge. */
    val end = RcFloat(writer.reserveFloatVariable())

    /** Pixels from one page to the next. */
    lateinit var step: RcFloat
        private set

    /** Pixels the pages have moved to the left. */
    lateinit var position: RcFloat
        private set

    private lateinit var previous: RcFloat
    private lateinit var next: RcFloat
    private lateinit var afterPrevious: RcFloat

    init {
        scope.global {
            step = max((pageWidth + spacing.toFloat()) * density(), 1f).flush()
            // `step` first: an expression of bare ids has no writer and is lost without an error.
            position = (step * travel / PAGE).flush()
            previous = max((ceil(position / step - ON_PAGE) - 1f) * PAGE, 0f).flush()
            next = min((floor(position / step + ON_PAGE) + 1f) * PAGE, end / step * PAGE).flush()
            afterPrevious = (previous + PAGE).flush()
        }
    }

    override fun write(writer: RemoteComposeWriter) {
        ScrollModifierOperation.apply(
            writer.buffer.buffer,
            HORIZONTAL,
            position.toFloat(),
            end.toFloat(),
            contentWidth.toFloat(),
        )
        writer.buffer.addTouchExpression(
            Utils.idFromNan(travel.toFloat()),
            0f,
            previous.toFloat(),
            next.toFloat(),
            0f,
            Rc.Haptic.NO_HAPTICS,
            floatArrayOf(touchPosX().toFloat(), -PAGE, Rc.FloatExpression.MUL, step.toFloat(), Rc.FloatExpression.DIV),
            Rc.Touch.STOP_NOTCHES_EVEN,
            // Notches from `previous` on, one page apart.
            floatArrayOf(1f, afterPrevious.toFloat()),
            null,
        )
        writer.buffer.addContainerEnd()
    }
}

/** A dot per page and one that slides along them; for many pages a bar, which stays narrow. */
private fun RcScope.renderIndicator(env: RenderEnv, node: Component.Carousel, scroll: PageScroll) {
    val themed = node.color?.let(env::brandColor) ?: env.theme.primary
    val explicit = node.color?.takeIf { env.brandColor(it) == null }?.let(::parseColor)
    val count = node.children.size
    Canvas(Modifier.fillMaxWidth().height(INDICATOR_HEIGHT_DP)) {
        val d = density()
        val cy = componentHeight() - d * DOT_RADIUS_DP
        val radius = d * DOT_RADIUS_DP
        val slots = count.coerceAtMost(MAX_DOTS)
        val length = d * (DOT_STEP_DP * (slots - 1))
        val start = (componentWidth() - length) / 2f
        val progress = min(max(scroll.position / max(scroll.end, 1f), 0f), 1f)
        paint {
            color(env.theme.outline)
            style(RcPaintStyle.Fill)
        }
        if (count <= MAX_DOTS) {
            for (i in 0 until count) drawCircle(start + d * (DOT_STEP_DP * i), cy, radius)
        } else {
            drawRoundRect(
                start - radius,
                cy - radius / 2f,
                start + length + radius,
                cy + radius / 2f,
                radius / 2f,
                radius / 2f,
            )
        }
        paint {
            if (explicit != null) color(explicit) else color(themed)
            style(RcPaintStyle.Fill)
        }
        drawCircle(start + progress * length, cy, radius)
    }
}

private const val HORIZONTAL = 1

/** Closer to a page than this part of it counts as resting on it (float rounding). */
private const val ON_PAGE = 0.001f
private const val INDICATOR_HEIGHT_DP = 20f
private const val DOT_RADIUS_DP = 4f
private const val DOT_STEP_DP = 16f
private const val MAX_DOTS = 12

/** Units of `travel` per page: half a page settles in 0.3 s. */
private const val PAGE = 8.4f
