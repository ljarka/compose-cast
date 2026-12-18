package io.composecast.server.sdk.render

import androidx.compose.remote.core.operations.Utils
import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcBorderShape
import androidx.compose.remote.creation.dsl.RcColor
import androidx.compose.remote.creation.dsl.RcFontWeight
import androidx.compose.remote.creation.dsl.RcHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcPaintStyle
import androidx.compose.remote.creation.dsl.RcRole
import androidx.compose.remote.creation.dsl.RcScope
import androidx.compose.remote.creation.dsl.RcShape
import androidx.compose.remote.creation.dsl.RcStrokeCap
import androidx.compose.remote.creation.dsl.RcTextAlign
import androidx.compose.remote.creation.dsl.RcTextOverflow
import androidx.compose.remote.creation.dsl.RcVerticalPositioning
import androidx.compose.remote.creation.dsl.animationSpec
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.border
import androidx.compose.remote.creation.dsl.clip
import androidx.compose.remote.creation.dsl.fillMaxSize
import androidx.compose.remote.creation.dsl.fillMaxWidth
import androidx.compose.remote.creation.dsl.height
import androidx.compose.remote.creation.dsl.onClick
import androidx.compose.remote.creation.dsl.padding
import androidx.compose.remote.creation.dsl.ripple
import androidx.compose.remote.creation.dsl.semantics
import androidx.compose.remote.creation.dsl.width
import io.composecast.protocol.Component
import io.composecast.protocol.Dimension
import io.composecast.server.sdk.render.RemoteComposeRenderer.Companion.parseColor

// On-device stateful components (T-017): tabs, switch, checkbox, radioGroup, segmented.
// Every control allocates a `remoteInteger(0)` in its enclosing Box and emits the initial state as
// branch 0 of `StateLayout` (remote-compose.md behavior 8), so frame 1 paints without a flash and
// toggling needs zero server round-trips. When `controls` names a `screen.values` entry, clicking
// also calls `setValue(boundValue.rcFloat, ...)` so dynamic texts and `Action.Event` observe it.

private const val TAB_PADDING_V = 10f
private const val TAB_PADDING_H = 8f
private const val TAB_INDICATOR_ACTIVE_DP = 2f
private const val TAB_INDICATOR_IDLE_DP = 1f
private const val TAB_BODY_GAP_DP = 12f
private const val TAB_LABEL_SP = 14
private const val CONTROL_ROW_PADDING_V = 8f
private const val CONTROL_GAP_DP = 12f
private const val CONTROL_LABEL_SP = 16
private const val SWITCH_TRACK_W = 48f
private const val SWITCH_TRACK_H = 28f
private const val SWITCH_TRACK_PAD = 3f
private const val SWITCH_THUMB_DP = 22f

/** Thumb slide + track color, in seconds (RC `CubicStandard` curve). */
private const val SWITCH_ANIMATION_S = 0.2f
private const val SWITCH_VAR_PREFIX = "switch:"
private const val CHECKBOX_SIZE_DP = 22f
private const val CHECKBOX_RADIUS_DP = 5f
private const val CHECKBOX_STROKE_DP = 2f
private const val RADIO_OUTER_DP = 22f
private const val RADIO_INNER_DP = 10f
private const val RADIO_STROKE_DP = 2f
private const val SEGMENT_OUTER_RADIUS = 10f
private const val SEGMENT_INNER_RADIUS = 8f
private const val SEGMENT_PAD_DP = 3f
private const val SEGMENT_ITEM_PAD_V = 8f
private const val SEGMENT_ITEM_PAD_H = 6f
private const val SEGMENT_LABEL_SP = 14

/**
 * Tabbed container switching locally via `StateLayout`: branch 0 is [Component.Tabs.selected],
 * remaining branches hold the other tabs. Each branch renders the full tab bar (with active color
 * and 2 dp indicator) plus that tab's body.
 */
internal fun RcScope.renderTabs(env: RenderEnv, node: Component.Tabs, slot: Slot) {
    if (node.tabs.isEmpty()) return
    val state = remoteInteger(0)
    val boundValue = node.controls?.let { env.values[it]?.rcFloat }
    val initial = node.selected.coerceIn(node.tabs.indices)
    val order = branchOrder(node.tabs.size, initial)
    val branchOf = IntArray(node.tabs.size).also { map -> order.forEachIndexed { branch, idx -> map[idx] = branch } }

    Box(modifier = boxModel(env, node.modifier, slot, defaultWidth = Dimension.Fill)) {
        StateLayout(state, modifier = Modifier.fillMaxWidth()) {
            for (activeIndex in order) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        node.tabs.forEachIndexed { i, tab ->
                            val isSelected = i == activeIndex
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .ripple()
                                    .onClick {
                                        setValue(state, branchOf[i])
                                        boundValue?.let { setValue(it, i.toFloat()) }
                                    }
                                    .semantics {
                                        contentDescription(tab.label)
                                        role(RcRole.Tab)
                                        clickable(true)
                                    },
                                horizontal = RcHorizontalPositioning.Center,
                            ) {
                                Text(
                                    tab.label,
                                    modifier = Modifier.padding(
                                        start = TAB_PADDING_H,
                                        top = TAB_PADDING_V,
                                        end = TAB_PADDING_H,
                                        bottom = TAB_PADDING_V,
                                    ),
                                    color = if (isSelected) env.theme.primary else env.theme.mutedText,
                                    fontSize = sp(TAB_LABEL_SP),
                                    fontWeight = if (isSelected) RcFontWeight.W700 else RcFontWeight.W500,
                                    textAlign = RcTextAlign.Center,
                                    maxLines = 1,
                                    overflow = RcTextOverflow.Ellipsis,
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(if (isSelected) TAB_INDICATOR_ACTIVE_DP else TAB_INDICATOR_IDLE_DP)
                                        .background(if (isSelected) env.theme.primary else env.theme.outline),
                                ) {}
                            }
                        }
                    }
                    Spacer(Modifier.height(TAB_BODY_GAP_DP))
                    Column(modifier = Modifier.fillMaxWidth()) {
                        renderChildren(
                            env,
                            node.tabs[activeIndex].children,
                            Slot(Axis.Vertical) { m, w -> m.weight(w) },
                        )
                    }
                }
            }
        }
    }
}

/**
 * Marks a child as the same component in every `StateLayout` branch: RC keys shared elements by
 * `animationId` (`StateLayout.findAnimatedComponents`, `Component.paint` → `getSharedComponent`),
 * so the child is painted once and never cross-faded. [id] must be unique in the document and the
 * same in each branch: `MeasurePass` also looks measures up by it.
 */
private fun Modifier.sharedAcrossStates(id: Int): Modifier = animationSpec(animationId = id)

/** A fresh positive id for [sharedAcrossStates] (generated component ids are negative). */
private fun RenderEnv.newSharedId(): Int = Utils.idFromNan(writer.reserveFloatVariable())

/**
 * On-device toggle switch: label on the start, pill track + circular thumb on the end, animated
 * like a Compose `Switch`: the thumb slides and the track color cross-fades on every toggle.
 *
 * Same technique as Wear's `RemoteSwitchControl` (remote-material3 alpha18): a progress float
 * `0..1` animated by RC (`anim()`) drives a canvas (thumb x = lerp, track color = `ColorExpression`
 * interpolating the theme ids). The `StateLayout` branches only carry the click and the semantics
 * (`On`/`Off`); the track is ONE canvas drawn over them: a copy per branch would be a separate
 * expression whose animation starts at the target when its branch appears (docs/remote-compose.md
 * behavior 33).
 */
internal fun RcScope.renderSwitch(env: RenderEnv, node: Component.Switch, slot: Slot) {
    val state = remoteInteger(0)
    val boundValue = node.controls?.let { env.values[it]?.rcFloat }
    val activeColorId = rcColorId(resolveControlColor(env, node.color))
    val outlineColorId = rcColorId(env.theme.outline)
    val order = branchOrder(2, if (node.checked) 1 else 0)
    val branchOf = IntArray(2).also { map -> order.forEachIndexed { branch, idx -> map[idx] = branch } }
    // Painted once in both branches instead of cross-faded (behavior 32).
    val labelId = env.newSharedId()
    val gapId = env.newSharedId()
    // Named, not remoteFloat(): equal constants are deduplicated (behavior 24) and every switch needs
    // its own variable; Global, because named variables inside a layout lose their name (behavior 18).
    val on = global { remoteNamedFloat("$SWITCH_VAR_PREFIX${env.newSharedId()}", if (node.checked) 1f else 0f) }

    Box(
        modifier = boxModel(env, node.modifier, slot, defaultWidth = Dimension.Fill),
        horizontal = RcHorizontalPositioning.End,
        vertical = RcVerticalPositioning.Center,
    ) {
        StateLayout(state, modifier = Modifier.fillMaxWidth()) {
            for (isOn in order) {
                val next = 1 - isOn
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .ripple()
                        .onClick {
                            setValue(state, branchOf[next])
                            setValue(on, next.toFloat())
                            boundValue?.let { setValue(it, next.toFloat()) }
                        }
                        .semantics {
                            contentDescription(node.label)
                            stateDescription(if (isOn == 1) "On" else "Off")
                            role(RcRole.Switch)
                            clickable(true)
                        }
                        .padding(top = CONTROL_ROW_PADDING_V, bottom = CONTROL_ROW_PADDING_V),
                    vertical = RcVerticalPositioning.Center,
                ) {
                    Text(
                        node.label,
                        modifier = Modifier.weight(1f).sharedAcrossStates(labelId),
                        color = env.theme.text,
                        fontSize = sp(CONTROL_LABEL_SP),
                    )
                    // Room for the track canvas drawn over the row.
                    Spacer(
                        Modifier.width(
                            CONTROL_GAP_DP + SWITCH_TRACK_W,
                        ).height(SWITCH_TRACK_H).sharedAcrossStates(gapId),
                    )
                }
            }
        }
        Canvas(Modifier.width(SWITCH_TRACK_W).height(SWITCH_TRACK_H)) {
            // `on * 1 + 0`, not `on`: a bare variable with anim() jumps straight to the new value
            // (behavior 33); spring() also jumps on the first toggle, so a tween it is.
            val progress = (on * 1f + 0f).anim(SWITCH_ANIMATION_S)
            val w = componentWidth()
            val h = componentHeight()
            val d = density()
            val zero = remoteFloat(0f)
            val radius = h / 2f
            val trackColor = env.writer.addColorExpression(
                outlineColorId.toShort(),
                activeColorId.toShort(),
                progress.toFloat(),
            )
            paint {
                color(rcColorOf(trackColor.toInt()))
                style(RcPaintStyle.Fill)
            }
            drawRoundRect(zero, zero, w, h, radius, radius)

            val thumbRadius = d * (SWITCH_THUMB_DP / 2f)
            val inset = d * SWITCH_TRACK_PAD + thumbRadius
            val thumbX = inset + progress * (w - inset * 2f)
            paint {
                color(ON_PRIMARY)
                style(RcPaintStyle.Fill)
            }
            drawCircle(thumbX, radius, thumbRadius)
        }
    }
}

/** On-device checkbox: rounded square with drawn checkmark when checked + label. */
internal fun RcScope.renderCheckbox(env: RenderEnv, node: Component.Checkbox, slot: Slot) {
    val state = remoteInteger(0)
    val boundValue = node.controls?.let { env.values[it]?.rcFloat }
    val activeColor = resolveControlColor(env, node.color)
    val order = branchOrder(2, if (node.checked) 1 else 0)
    val branchOf = IntArray(2).also { map -> order.forEachIndexed { branch, idx -> map[idx] = branch } }
    val boxShape = RcShape.roundedCorner(
        CHECKBOX_RADIUS_DP,
        CHECKBOX_RADIUS_DP,
        CHECKBOX_RADIUS_DP,
        CHECKBOX_RADIUS_DP,
    )

    val gapId = env.newSharedId()
    val labelId = env.newSharedId()

    Box(modifier = boxModel(env, node.modifier, slot, defaultWidth = Dimension.Fill)) {
        StateLayout(state, modifier = Modifier.fillMaxWidth()) {
            for (isChecked in order) {
                val next = 1 - isChecked
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .ripple()
                        .onClick {
                            setValue(state, branchOf[next])
                            boundValue?.let { setValue(it, next.toFloat()) }
                        }
                        .semantics {
                            contentDescription(node.label)
                            stateDescription(if (isChecked == 1) "Checked" else "Unchecked")
                            role(RcRole.Checkbox)
                            clickable(true)
                        }
                        .padding(top = CONTROL_ROW_PADDING_V, bottom = CONTROL_ROW_PADDING_V),
                    vertical = RcVerticalPositioning.Center,
                ) {
                    if (isChecked == 1) {
                        Box(
                            modifier = Modifier
                                .width(CHECKBOX_SIZE_DP)
                                .height(CHECKBOX_SIZE_DP)
                                .clip(boxShape)
                                .background(activeColor),
                        ) {
                            Canvas(Modifier.fillMaxSize()) {
                                val w = componentWidth()
                                val h = componentHeight()
                                paint {
                                    color(ON_PRIMARY)
                                    alpha(1f)
                                    style(RcPaintStyle.Stroke)
                                    strokeWidth(w * 0.14f)
                                    strokeCap(RcStrokeCap.Round)
                                }
                                drawLine(w * 0.22f, h * 0.52f, w * 0.42f, h * 0.72f)
                                drawLine(w * 0.42f, h * 0.72f, w * 0.78f, h * 0.30f)
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .width(CHECKBOX_SIZE_DP)
                                .height(CHECKBOX_SIZE_DP)
                                .clip(boxShape)
                                .border(
                                    CHECKBOX_STROKE_DP,
                                    CHECKBOX_RADIUS_DP,
                                    env.theme.outline,
                                    RcBorderShape.RoundedRectangle,
                                ),
                        ) {}
                    }
                    Spacer(Modifier.width(CONTROL_GAP_DP).sharedAcrossStates(gapId))
                    Text(
                        node.label,
                        modifier = Modifier.weight(1f).sharedAcrossStates(labelId),
                        color = env.theme.text,
                        fontSize = sp(CONTROL_LABEL_SP),
                    )
                }
            }
        }
    }
}

/** On-device single-choice radio group: circular ring + filled dot for the selected option. */
internal fun RcScope.renderRadioGroup(env: RenderEnv, node: Component.RadioGroup, slot: Slot) {
    if (node.options.isEmpty()) return
    val state = remoteInteger(0)
    val boundValue = node.controls?.let { env.values[it]?.rcFloat }
    val activeColor = resolveControlColor(env, node.color)
    val initial = node.selected.coerceIn(node.options.indices)
    val order = branchOrder(node.options.size, initial)
    val branchOf = IntArray(node.options.size).also { map -> order.forEachIndexed { branch, idx -> map[idx] = branch } }
    val circle = RcShape.roundedCorner(CIRCLE_RADIUS, CIRCLE_RADIUS, CIRCLE_RADIUS, CIRCLE_RADIUS)

    val gapIds = node.options.map { env.newSharedId() }
    val labelIds = node.options.map { env.newSharedId() }

    Box(modifier = boxModel(env, node.modifier, slot, defaultWidth = Dimension.Fill)) {
        StateLayout(state, modifier = Modifier.fillMaxWidth()) {
            for (activeIndex in order) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    node.options.forEachIndexed { i, option ->
                        val isSelected = i == activeIndex
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .ripple()
                                .onClick {
                                    setValue(state, branchOf[i])
                                    boundValue?.let { setValue(it, i.toFloat()) }
                                }
                                .semantics {
                                    contentDescription(option)
                                    stateDescription(if (isSelected) "Selected" else "Not selected")
                                    role(RcRole.RadioButton)
                                    clickable(true)
                                }
                                .padding(top = CONTROL_ROW_PADDING_V, bottom = CONTROL_ROW_PADDING_V),
                            vertical = RcVerticalPositioning.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(RADIO_OUTER_DP)
                                    .height(RADIO_OUTER_DP)
                                    .clip(circle)
                                    .border(
                                        RADIO_STROKE_DP,
                                        CIRCLE_RADIUS,
                                        if (isSelected) activeColor else env.theme.outline,
                                        RcBorderShape.Circle,
                                    ),
                                horizontal = RcHorizontalPositioning.Center,
                                vertical = RcVerticalPositioning.Center,
                            ) {
                                if (isSelected) {
                                    Box(
                                        modifier = Modifier
                                            .width(RADIO_INNER_DP)
                                            .height(RADIO_INNER_DP)
                                            .clip(circle)
                                            .background(activeColor),
                                    ) {}
                                }
                            }
                            Spacer(Modifier.width(CONTROL_GAP_DP).sharedAcrossStates(gapIds[i]))
                            Text(
                                option,
                                modifier = Modifier.weight(1f).sharedAcrossStates(labelIds[i]),
                                color = env.theme.text,
                                fontSize = sp(CONTROL_LABEL_SP),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** On-device segmented control: rounded track with an active pill segment. */
internal fun RcScope.renderSegmented(env: RenderEnv, node: Component.Segmented, slot: Slot) {
    if (node.options.isEmpty()) return
    val state = remoteInteger(0)
    val boundValue = node.controls?.let { env.values[it]?.rcFloat }
    val activeColor = resolveControlColor(env, node.color)
    val initial = node.selected.coerceIn(node.options.indices)
    val order = branchOrder(node.options.size, initial)
    val branchOf = IntArray(node.options.size).also { map -> order.forEachIndexed { branch, idx -> map[idx] = branch } }
    val outerShape = RcShape.roundedCorner(
        SEGMENT_OUTER_RADIUS,
        SEGMENT_OUTER_RADIUS,
        SEGMENT_OUTER_RADIUS,
        SEGMENT_OUTER_RADIUS,
    )
    val innerShape = RcShape.roundedCorner(
        SEGMENT_INNER_RADIUS,
        SEGMENT_INNER_RADIUS,
        SEGMENT_INNER_RADIUS,
        SEGMENT_INNER_RADIUS,
    )

    Box(modifier = boxModel(env, node.modifier, slot, defaultWidth = Dimension.Fill)) {
        StateLayout(state, modifier = Modifier.fillMaxWidth()) {
            for (activeIndex in order) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(outerShape)
                        .background(env.theme.surface)
                        .border(1f, SEGMENT_OUTER_RADIUS, env.theme.outline, RcBorderShape.RoundedRectangle)
                        .padding(SEGMENT_PAD_DP),
                    vertical = RcVerticalPositioning.Center,
                ) {
                    node.options.forEachIndexed { i, option ->
                        val isSelected = i == activeIndex
                        var segMod = Modifier
                            .weight(1f)
                            .clip(innerShape)
                        if (isSelected) segMod = segMod.background(activeColor)
                        segMod = segMod
                            .ripple()
                            .onClick {
                                setValue(state, branchOf[i])
                                boundValue?.let { setValue(it, i.toFloat()) }
                            }
                            .semantics {
                                contentDescription(option)
                                stateDescription(if (isSelected) "Selected" else "Not selected")
                                role(RcRole.Tab)
                                clickable(true)
                            }
                            .padding(
                                start = SEGMENT_ITEM_PAD_H,
                                top = SEGMENT_ITEM_PAD_V,
                                end = SEGMENT_ITEM_PAD_H,
                                bottom = SEGMENT_ITEM_PAD_V,
                            )
                        Box(
                            modifier = segMod,
                            horizontal = RcHorizontalPositioning.Center,
                            vertical = RcVerticalPositioning.Center,
                        ) {
                            Text(
                                option,
                                color = if (isSelected) env.theme.onPrimary else env.theme.text,
                                fontSize = sp(SEGMENT_LABEL_SP),
                                fontWeight = if (isSelected) RcFontWeight.W700 else RcFontWeight.W500,
                                textAlign = RcTextAlign.Center,
                                maxLines = 1,
                                overflow = RcTextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun RcScope.resolveControlColor(env: RenderEnv, raw: String?): RcColor = when {
    raw == null -> env.theme.primary
    else -> env.brandColor(raw) ?: remoteColor(parseColor(raw))
}

/**
 * Orders option indices `0 until count` so [initial] is branch `0` of `StateLayout`
 * (remote-compose.md behavior 8: `StateLayout` always measures/paints branch 0 on frame 1).
 */
internal fun branchOrder(count: Int, initial: Int): List<Int> =
    listOf(initial) + (0 until count).filter { it != initial }
