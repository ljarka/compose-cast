package io.composecast.server.sdk.render

import androidx.compose.remote.core.operations.layout.managers.RowLayout
import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcScope
import androidx.compose.remote.creation.dsl.fillMaxWidth
import androidx.compose.remote.creation.dsl.height
import androidx.compose.remote.creation.dsl.width
import io.composecast.protocol.Alignment
import io.composecast.protocol.Arrangement
import io.composecast.protocol.Component
import io.composecast.protocol.Dimension
import io.composecast.protocol.Padding
import io.composecast.protocol.Modifier as CcModifier

// Layout containers (T-012), adaptive containers (T-015), Flow and Grid (T-014), Card (T-013).
// `weight` is a member of the Row/Column scope in RC, so each Slot captures it in that scope.

internal fun RcScope.renderCard(env: RenderEnv, node: Component.Card, slot: Slot) = Column(
    modifier = boxModel(
        env,
        node.modifier,
        slot,
        defaultPadding = Padding(CARD_PADDING),
        defaultBackground = env.theme.surface,
        defaultCornerRadius = CARD_RADIUS,
    ),
) {
    renderChildren(env, node.children, Slot(Axis.Vertical) { m, w -> m.weight(w) }, node.spacing)
}

internal fun RcScope.renderColumn(env: RenderEnv, node: Component.Column, slot: Slot) = if (node.collapsible) {
    CollapsibleColumn(
        modifier = boxModel(env, node.modifier, slot),
        horizontal = node.horizontalAlignment.horizontal(),
        vertical = node.verticalArrangement.vertical(),
    ) {
        val children = childSlot(node.modifier, node.children, slot) { m, w -> m.weight(w) }
        renderChildren(env, node.children, children, node.spacing)
    }
} else if (usesSpacedBy(node.spacing, node.verticalArrangement, node.children)) {
    env.writer.startColumn(
        recordingModifier(boxModel(env, node.modifier, slot)).spacedBy(node.spacing.toFloat()),
        node.horizontalAlignment.code(vertical = false),
        node.verticalArrangement.code(vertical = true),
    )
    renderChildren(env, node.children, childSlot(node.modifier, node.children, slot))
    env.writer.endColumn()
} else {
    Column(
        modifier = boxModel(env, node.modifier, slot),
        horizontal = node.horizontalAlignment.horizontal(),
        vertical = node.verticalArrangement.vertical(),
    ) {
        val children = childSlot(node.modifier, node.children, slot) { m, w -> m.weight(w) }
        renderChildren(env, node.children, children, node.spacing)
    }
}

/**
 * The slot of a column's children. In a row, a column without a width is as wide as its content, so its
 * content-sized children wrap too: "fill" inside "wrap" has no answer there, and players disagree (AndroidX
 * leaves room for a `weight` sibling, rc-players gives the column all of the row). Other children (divider,
 * image, slider, …) need "fill". In a `box`/`fitBox` such a column still fills, as cards there expect.
 */
private fun childSlot(
    m: CcModifier,
    children: List<Component>,
    slot: Slot,
    weigh: ((Modifier, Float) -> Modifier)? = null,
): Slot {
    val weighted = m.weight != null && slot.axis == Axis.Horizontal
    val wraps = when (m.width) {
        null -> slot.wrapWidth && slot.axis != Axis.Stack && !weighted && m.fillFraction == null
        else -> m.width == Dimension.Wrap
    }
    return Slot(Axis.Vertical, wrapWidth = wraps && children.all(::isContentSized), weigh = weigh)
}

private fun isContentSized(node: Component): Boolean = when (node) {
    is Component.Text, is Component.Column, is Component.Row, is Component.Box, is Component.Spacer -> true
    else -> false
}

internal fun RcScope.renderRow(env: RenderEnv, node: Component.Row, slot: Slot) = if (node.collapsible) {
    CollapsibleRow(
        modifier = boxModel(env, node.modifier, slot),
        horizontal = node.horizontalAlignment(),
        vertical = node.verticalAlignment.vertical(),
    ) {
        renderChildren(env, node.children, Slot(Axis.Horizontal) { m, w -> m.weight(w) }, node.spacing)
    }
} else if (usesSpacedBy(node.spacing, node.horizontalArrangement, node.children)) {
    env.writer.startRow(
        recordingModifier(boxModel(env, node.modifier, slot)).spacedBy(node.spacing.toFloat()),
        node.horizontalArrangement.code(vertical = false),
        node.verticalAlignment.code(vertical = true),
    )
    renderChildren(env, node.children, Slot(Axis.Horizontal))
    env.writer.endRow()
} else {
    Row(
        modifier = boxModel(env, node.modifier, slot),
        horizontal = node.horizontalAlignment(),
        vertical = node.verticalAlignment.vertical(),
    ) {
        renderChildren(env, node.children, Slot(Axis.Horizontal) { m, w -> m.weight(w) }, node.spacing)
    }
}

/**
 * `spacing` as RC's own `spacedBy` instead of spacer boxes between the children
 * (docs/remote-compose.md, "Behaviors that bit us" 21): while measuring
 * a wrap-height row (wrap-width column) RC gives each child only the space the earlier ones left of
 * the *visible* size, and spacers use it up too; in a scrolling row the children past the edge were
 * then measured too narrow and made the row taller. `spacedBy` is added only after that loop and
 * places children exactly like a spacer. RC ignores it when sharing space among `weight` children
 * and adds it to the gap of the `space*` arrangements, so those keep the spacers.
 *
 * The DSL has no `spacedBy` (alpha25: `Modifier.Element.applyTo` and positioning values are internal),
 * so these rows/columns are written the way `Row { }` writes them: `startRow(recordingModifier, h, v)`.
 * Without weights the children need no row/column scope.
 */
private fun usesSpacedBy(spacing: Int, arrangement: Arrangement, children: List<Component>) = spacing > 0 &&
    arrangement in SPACED_BY_ARRANGEMENTS &&
    children.none { it.modifier.weight != null }

private val SPACED_BY_ARRANGEMENTS = setOf(Arrangement.Start, Arrangement.Center, Arrangement.End)

/** RC layout codes (`RowLayout`/`ColumnLayout` START…BOTTOM) for start/center/end along an axis. */
private fun Arrangement.code(vertical: Boolean): Int = when (this) {
    Arrangement.Start -> if (vertical) RowLayout.TOP else RowLayout.START
    Arrangement.Center -> RowLayout.CENTER
    Arrangement.End -> if (vertical) RowLayout.BOTTOM else RowLayout.END
    else -> error("spacedBy is only used with start/center/end, not $this")
}

private fun Alignment.code(vertical: Boolean): Int = when (this) {
    Alignment.Start -> if (vertical) RowLayout.TOP else RowLayout.START
    Alignment.Center -> RowLayout.CENTER
    Alignment.End -> if (vertical) RowLayout.BOTTOM else RowLayout.END
}

internal fun RcScope.renderBox(env: RenderEnv, node: Component.Box, slot: Slot) = Box(
    modifier = boxModel(env, node.modifier, slot),
    horizontal = node.horizontalAlignment.horizontal(),
    vertical = node.verticalAlignment.vertical(),
) {
    renderChildren(env, node.children, Slot(Axis.Stack, wrapWidth = true))
}

internal fun RcScope.renderFitBox(env: RenderEnv, node: Component.FitBox, slot: Slot) = FitBox(
    modifier = boxModel(env, node.modifier, slot),
    horizontal = node.horizontalAlignment.horizontal(),
    vertical = node.verticalAlignment.vertical(),
) {
    renderChildren(env, node.children, Slot(Axis.Stack, wrapWidth = true))
}

internal fun RcScope.renderFlow(env: RenderEnv, node: Component.Flow, slot: Slot) = Flow(
    modifier = boxModel(env, node.modifier, slot),
    horizontal = node.horizontalAlignment.horizontal(),
    vertical = node.verticalAlignment.vertical(),
    maxItemsInEachRow = node.maxItemsInEachRow ?: Int.MAX_VALUE,
    maxLines = node.maxLines ?: Int.MAX_VALUE,
) {
    renderChildren(env, node.children, Slot(Axis.Horizontal) { m, w -> m.weight(w) })
}

/** A grid is rows of `columns` equal-weight cells; missing cells of the last row are spacers. */
internal fun RcScope.renderGrid(env: RenderEnv, node: Component.Grid, slot: Slot) = Column(
    modifier = boxModel(env, node.modifier, slot),
) {
    val rows = node.children.chunked(node.columns)
    rows.forEachIndexed { rowIndex, rowItems ->
        if (rowIndex > 0 && node.spacing > 0) {
            Spacer(Modifier.height(node.spacing.toFloat()))
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            for (col in 0 until node.columns) {
                if (col > 0 && node.spacing > 0) {
                    Spacer(Modifier.width(node.spacing.toFloat()))
                }
                if (col < rowItems.size) {
                    Box(modifier = Modifier.weight(1f)) {
                        renderNode(env, rowItems[col], Slot(Axis.Vertical))
                    }
                } else {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}
