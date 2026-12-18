package io.composecast.server.sdk.render

import androidx.compose.remote.core.operations.Utils
import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcBorderShape
import androidx.compose.remote.creation.dsl.RcCanvasScope
import androidx.compose.remote.creation.dsl.RcColor
import androidx.compose.remote.creation.dsl.RcFloat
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
import androidx.compose.remote.creation.dsl.max
import androidx.compose.remote.creation.dsl.min
import androidx.compose.remote.creation.dsl.onClick
import androidx.compose.remote.creation.dsl.onTouchCancel
import androidx.compose.remote.creation.dsl.onTouchDown
import androidx.compose.remote.creation.dsl.onTouchUp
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
private const val SWITCH_PRESS_PREFIX = "switch-press:"

/** Thumb radius growth while pressed (22 → 26 dp, 1 dp left to the track edge). */
private const val SWITCH_THUMB_PRESS_GROW_DP = 2f
private const val SWITCH_PRESS_ANIMATION_S = 0.1f
private const val CHECKBOX_SIZE_DP = 22f
private const val CHECKBOX_RADIUS_DP = 5f
private const val CHECKBOX_STROKE_DP = 2f
private const val RADIO_OUTER_DP = 22f
private const val RADIO_INNER_DP = 10f
private const val RADIO_STROKE_DP = 2f

/** Checkbox fill + tick and radio dot, in seconds (RC `CubicStandard` curve). */
private const val SELECTION_ANIMATION_S = 0.2f
private const val CHECKBOX_VAR_PREFIX = "checkbox:"
private const val RADIO_VAR_PREFIX = "radio:"
private const val TABS_VAR_PREFIX = "tabs:"

/** Label color switch: idle from this distance (in segments) to the indicator ... */
private const val LABEL_SWITCH_FAR = 0.6f

/** ... fully active this much closer (0.4). */
private const val LABEL_SWITCH_WIDTH = 0.2f

/** A cross-fade short enough to be an instant swap (milliseconds, `AnimationSpec` units). */
private const val INSTANT_FADE_MS = 1f
private const val SEGMENTED_VAR_PREFIX = "segmented:"

// Tick in the checkbox, as fractions of its size: A (start) → B (corner) → C (end).
private const val TICK_A_X = 0.22f
private const val TICK_A_Y = 0.52f
private const val TICK_B_X = 0.42f
private const val TICK_B_Y = 0.72f
private const val TICK_C_X = 0.78f
private const val TICK_C_Y = 0.30f
private const val TICK_STROKE = 0.14f

/** Length of A→B over the whole tick (0.28 of 0.84): the share of the tick's progress it takes. */
private const val TICK_SHORT_SHARE = 0.34f

/** The tick and the radio dot reach full opacity at a quarter of their progress (no stray dot at 0). */
private const val TICK_FADE_IN = 4f
private const val DOT_FADE_IN = 4f
private const val SEGMENT_OUTER_RADIUS = 10f
private const val SEGMENT_INNER_RADIUS = 8f
private const val SEGMENT_PAD_DP = 3f
private const val SEGMENT_ITEM_PAD_V = 8f
private const val SEGMENT_ITEM_PAD_H = 6f
private const val SEGMENT_LABEL_SP = 14

/**
 * Tabbed container switching locally via `StateLayout`: branch 0 is [Component.Tabs.selected],
 * remaining branches hold the other tabs. Each branch renders the tab labels (active color) plus
 * that tab's body; the line under the labels is one shared canvas (behavior 32) whose indicator
 * slides to the selected tab like Compose's `TabRow`: an animated index in `Global { }` (an
 * expression, behavior 33). Label colors follow the same position ([labelColors]); the body swaps at
 * once.
 */
internal fun RcScope.renderTabs(env: RenderEnv, node: Component.Tabs, slot: Slot) {
    if (node.tabs.isEmpty()) return
    val state = remoteInteger(0)
    val boundValue = node.controls?.let { env.values[it]?.rcFloat }
    val initial = node.selected.coerceIn(node.tabs.indices)
    val order = branchOrder(node.tabs.size, initial)
    val branchOf = IntArray(node.tabs.size).also { map -> order.forEachIndexed { branch, idx -> map[idx] = branch } }
    val lineId = env.newSharedId()
    val labelIds = node.tabs.map { env.newSharedId() }
    val (selected, position) = selectionIndex(env, TABS_VAR_PREFIX, initial)
    val labelColor = labelColors(env, node.tabs.size, position, env.theme.mutedText, env.theme.primary)
    val count = node.tabs.size.toFloat()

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
                                        setValue(selected, i.toFloat())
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
                                    ).sharedAcrossStates(labelIds[i]),
                                    color = labelColor[i],
                                    fontSize = sp(TAB_LABEL_SP),
                                    fontWeight = RcFontWeight.W600,
                                    textAlign = RcTextAlign.Center,
                                    maxLines = 1,
                                    overflow = RcTextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    Canvas(Modifier.fillMaxWidth().height(TAB_INDICATOR_ACTIVE_DP).sharedAcrossStates(lineId)) {
                        val w = componentWidth()
                        val d = density()
                        val zero = remoteFloat(0f)
                        paint {
                            color(env.theme.outline)
                            alpha(1f)
                            style(RcPaintStyle.Fill)
                        }
                        drawRect(zero, zero, w, d * TAB_INDICATOR_IDLE_DP)
                        val tabWidth = w / count
                        val left = position * tabWidth
                        paint {
                            color(env.theme.primary)
                            style(RcPaintStyle.Fill)
                        }
                        drawRect(left, zero, left + tabWidth, d * TAB_INDICATOR_ACTIVE_DP)
                    }
                    Spacer(Modifier.height(TAB_BODY_GAP_DP))
                    // The body swaps at once, like Compose: a default 300 ms cross-fade drew both
                    // bodies over each other. RC has no "no animation" (animationId 0 breaks layout,
                    // behavior 32), so the fade lasts 1 ms.
                    Column(modifier = Modifier.fillMaxWidth().animationSpec(visibilityDuration = INSTANT_FADE_MS)) {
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
 * Per-option label colors that follow the animated [position]: `tween(idle, active, near)`, where
 * `near` switches quickly as the indicator passes the label's middle. In `Global { }` (one
 * expression for every branch; it listens to the theme colors, which load later, and to the
 * position, so it re-applies on each change).
 */
private fun RcScope.labelColors(
    env: RenderEnv,
    count: Int,
    position: RcFloat,
    idle: RcColor,
    active: RcColor,
): List<RcColor> = global {
    (0 until count).map { i ->
        // Active while the indicator covers the label's middle: full at <= 0.4 of a segment from
        // it, idle from 0.6. A linear 0..1 ramp left a label grey after the pill had already left
        // it ("Month flashes" when picking Day, owner 2026-12-18).
        val distance = (position - i.toFloat()).abs()
        val near = min(max((distance * -1f + LABEL_SWITCH_FAR) / LABEL_SWITCH_WIDTH, 0f), 1f)
        rcColorOf(
            env.writer.addColorExpression(rcColorId(idle).toShort(), rcColorId(active).toShort(), near.toFloat())
                .toInt(),
        )
    }
}

/**
 * A named float holding the selected index (Global: named variables inside a layout lose their name,
 * behavior 18) and its animated copy for drawing: an expression, never the bare variable, so it
 * animates and keeps animating in Global (behavior 33).
 */
private fun RcScope.selectionIndex(env: RenderEnv, prefix: String, initial: Int): Pair<RcFloat, RcFloat> = global {
    val selected = remoteNamedFloat("$prefix${env.newSharedId()}", initial.toFloat())
    selected to (selected * 1f + 0f).anim(SELECTION_ANIMATION_S)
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
 * (`On`/`Off`) and the press feedback; the track is one canvas drawn over them, with its own
 * `anim()` (docs/remote-compose.md behavior 33). No row ripple (owner 2026-12-18): the thumb grows
 * while pressed instead.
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
    // Press feedback instead of a row ripple (owner 2026-12-18): the thumb grows while pressed, like
    // Compose M3. Its animated change on touch down also restarts the player's frame clock before
    // the click, which the slide needs (behavior 33c). An expression in Global keeps animating.
    val (pressed, pressGrowth) = global {
        val pressed = remoteNamedFloat("$SWITCH_PRESS_PREFIX${env.newSharedId()}", 0f)
        pressed to (pressed * 1f + 0f).anim(SWITCH_PRESS_ANIMATION_S)
    }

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
                        .onTouchDown { setValue(pressed, 1f) }
                        .onTouchUp { setValue(pressed, 0f) }
                        .onTouchCancel { setValue(pressed, 0f) }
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

            val inset = d * (SWITCH_TRACK_PAD + SWITCH_THUMB_DP / 2f)
            val thumbRadius = d * (SWITCH_THUMB_DP / 2f) + pressGrowth * (d * SWITCH_THUMB_PRESS_GROW_DP)
            val thumbX = inset + progress * (w - inset * 2f)
            paint {
                color(ON_PRIMARY)
                style(RcPaintStyle.Fill)
            }
            drawCircle(thumbX, radius, thumbRadius)
        }
    }
}

/**
 * On-device checkbox, animated like Compose's: the box fills (alpha) while its border takes the
 * active color, then the tick draws itself from the short stroke to the long one. Same technique as
 * the switch and Wear `remote-material3` `RemoteSelectionButton`: one progress float `0..1`.
 *
 * The progress is an expression in `Global { }` (`on * 1 + 0`, never a bare variable: behavior
 * 33), so it keeps animating there and every `StateLayout` branch's canvas draws the same running
 * value; the canvas, gap and label are shared elements (behavior 32), the branches only switch
 * the click and the semantics.
 */
internal fun RcScope.renderCheckbox(env: RenderEnv, node: Component.Checkbox, slot: Slot) {
    val state = remoteInteger(0)
    val boundValue = node.controls?.let { env.values[it]?.rcFloat }
    val activeColor = resolveControlColor(env, node.color)
    val order = branchOrder(2, if (node.checked) 1 else 0)
    val branchOf = IntArray(2).also { map -> order.forEachIndexed { branch, idx -> map[idx] = branch } }
    val boxId = env.newSharedId()
    val gapId = env.newSharedId()
    val labelId = env.newSharedId()
    val (on, progress) = global {
        val on = remoteNamedFloat("$CHECKBOX_VAR_PREFIX${env.newSharedId()}", if (node.checked) 1f else 0f)
        on to (on * 1f + 0f).anim(SELECTION_ANIMATION_S)
    }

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
                            setValue(on, next.toFloat())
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
                    Canvas(
                        Modifier.width(CHECKBOX_SIZE_DP).height(CHECKBOX_SIZE_DP).sharedAcrossStates(boxId),
                    ) {
                        drawCheckbox(env, activeColor, progress)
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

/** Box fill + border + tick for [renderCheckbox] at [progress] (0 = unchecked, 1 = checked). */
private fun RcCanvasScope.drawCheckbox(env: RenderEnv, activeColor: RcColor, progress: RcFloat) {
    val w = componentWidth()
    val d = density()
    val radius = d * CHECKBOX_RADIUS_DP
    val stroke = d * CHECKBOX_STROKE_DP
    val zero = remoteFloat(0f)

    paint {
        color(activeColor)
        alpha(progress)
        style(RcPaintStyle.Fill)
    }
    drawRoundRect(zero, zero, w, w, radius, radius)

    val half = stroke / 2f
    val borderColor = colorBetween(env, env.theme.outline, activeColor, progress)
    paint {
        color(borderColor)
        alpha(1f)
        style(RcPaintStyle.Stroke)
        strokeWidth(stroke)
    }
    drawRoundRect(half, half, w - half, w - half, radius - half, radius - half)

    // The tick draws in the second half: the short stroke first, then the long one, each in
    // proportion to its length (like Wear's AnimateTick).
    val tick = min(max(progress * 2f - 1f, 0f), 1f)
    val first = min(tick / TICK_SHORT_SHARE, 1f)
    val second = max((tick - TICK_SHORT_SHARE) / (1f - TICK_SHORT_SHARE), 0f)
    paint {
        color(ON_PRIMARY)
        alpha(min(tick * TICK_FADE_IN, 1f))
        style(RcPaintStyle.Stroke)
        strokeWidth(w * TICK_STROKE)
        strokeCap(RcStrokeCap.Round)
    }
    val ax = w * TICK_A_X
    val ay = w * TICK_A_Y
    val bx = w * TICK_B_X
    val by = w * TICK_B_Y
    drawLine(ax, ay, ax + (bx - ax) * first, ay + (by - ay) * first)
    drawLine(bx, by, bx + (w * TICK_C_X - bx) * second, by + (w * TICK_C_Y - by) * second)
}

/**
 * On-device single-choice radio group, animated like Compose's: the selected ring takes the active
 * color while its dot grows from the center, the previous one shrinks back. One `0..1` progress
 * per option in `Global { }`, `1 - min(|selected - i|, 1)` animated (an expression, behavior 33),
 * drawn by the option's canvas in every branch (shared element, behavior 32).
 */
internal fun RcScope.renderRadioGroup(env: RenderEnv, node: Component.RadioGroup, slot: Slot) {
    if (node.options.isEmpty()) return
    val state = remoteInteger(0)
    val boundValue = node.controls?.let { env.values[it]?.rcFloat }
    val activeColor = resolveControlColor(env, node.color)
    val initial = node.selected.coerceIn(node.options.indices)
    val order = branchOrder(node.options.size, initial)
    val branchOf = IntArray(node.options.size).also { map -> order.forEachIndexed { branch, idx -> map[idx] = branch } }
    val ringIds = node.options.map { env.newSharedId() }
    val gapIds = node.options.map { env.newSharedId() }
    val labelIds = node.options.map { env.newSharedId() }
    val (selected, progress) = global {
        val selected = remoteNamedFloat("$RADIO_VAR_PREFIX${env.newSharedId()}", initial.toFloat())
        selected to node.options.indices.map { i ->
            (min((selected - i.toFloat()).abs(), 1f) * -1f + 1f).anim(SELECTION_ANIMATION_S)
        }
    }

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
                                    setValue(selected, i.toFloat())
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
                            Canvas(
                                Modifier.width(RADIO_OUTER_DP).height(RADIO_OUTER_DP).sharedAcrossStates(ringIds[i]),
                            ) {
                                drawRadio(env, activeColor, progress[i])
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

/** Ring + dot for [renderRadioGroup] at [progress] (0 = not selected, 1 = selected). */
private fun RcCanvasScope.drawRadio(env: RenderEnv, activeColor: RcColor, progress: RcFloat) {
    val w = componentWidth()
    val d = density()
    val c = w / 2f
    val stroke = d * RADIO_STROKE_DP
    val ringColor = colorBetween(env, env.theme.outline, activeColor, progress)
    paint {
        color(ringColor)
        alpha(1f)
        style(RcPaintStyle.Stroke)
        strokeWidth(stroke)
    }
    drawCircle(c, c, c - stroke / 2f)
    paint {
        color(activeColor)
        alpha(min(progress * DOT_FADE_IN, 1f))
        style(RcPaintStyle.Fill)
    }
    drawCircle(c, c, d * (RADIO_INNER_DP / 2f) * progress)
}

/**
 * `ColorExpression` `tween(from, to, progress)`: RGB interpolation of two writer colors, themed ones
 * included (it reads them by id each time it is applied). Written inside the canvas: a `Global` op
 * would run before the `ColorTheme` ops it reads.
 */
private fun colorBetween(env: RenderEnv, from: RcColor, to: RcColor, progress: RcFloat): RcColor = rcColorOf(
    env.writer.addColorExpression(
        rcColorId(from).toShort(),
        rcColorId(to).toShort(),
        progress.toFloat(),
    ).toInt(),
)

/**
 * On-device segmented control: rounded track with an active pill that slides to the selected
 * segment (one shared canvas under the labels, animated index in `Global { }`, behaviors 32/33);
 * each label's color follows the pill ([labelColors]).
 */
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
    val labelIds = node.options.map { env.newSharedId() }
    val (selected, position) = selectionIndex(env, SEGMENTED_VAR_PREFIX, initial)
    val labelColor = labelColors(env, node.options.size, position, env.theme.text, env.theme.onPrimary)
    val count = node.options.size.toFloat()

    Box(modifier = boxModel(env, node.modifier, slot, defaultWidth = Dimension.Fill)) {
        StateLayout(state, modifier = Modifier.fillMaxWidth()) {
            for (activeIndex in order) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(outerShape)
                        .background(env.theme.surface)
                        .border(1f, SEGMENT_OUTER_RADIUS, env.theme.outline, RcBorderShape.RoundedRectangle),
                ) {
                    // The active pill slides under the labels. Drawn in the Box itself, not by a
                    // child Canvas(fillMaxSize), which stretches a wrap-height Box to the screen.
                    // Every branch draws it from the same running position, so their cross-fade
                    // is invisible.
                    canvasOperations(env.writer) {
                        val w = componentWidth()
                        val h = componentHeight()
                        val d = density()
                        val pad = d * SEGMENT_PAD_DP
                        val radius = d * SEGMENT_INNER_RADIUS
                        val segment = (w - pad * 2f) / count
                        val left = pad + position * segment
                        paint {
                            color(activeColor)
                            alpha(1f)
                            style(RcPaintStyle.Fill)
                        }
                        drawRoundRect(left, pad, left + segment, h - pad, radius, radius)
                        // Inside canvasOperations the children are drawn only on request.
                        drawComponentContent()
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(SEGMENT_PAD_DP),
                        vertical = RcVerticalPositioning.Center,
                    ) {
                        node.options.forEachIndexed { i, option ->
                            val isSelected = i == activeIndex
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(innerShape)
                                    .ripple()
                                    .onClick {
                                        setValue(state, branchOf[i])
                                        setValue(selected, i.toFloat())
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
                                    ),
                                horizontal = RcHorizontalPositioning.Center,
                                vertical = RcVerticalPositioning.Center,
                            ) {
                                Text(
                                    option,
                                    modifier = Modifier.sharedAcrossStates(labelIds[i]),
                                    color = labelColor[i],
                                    fontSize = sp(SEGMENT_LABEL_SP),
                                    fontWeight = RcFontWeight.W600,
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
}

internal fun RcScope.resolveControlColor(env: RenderEnv, raw: String?): RcColor = when {
    raw == null -> env.theme.primary
    else -> env.brandColor(raw) ?: remoteColor(parseColor(raw))
}

/**
 * Orders option indices `0 until count` so [initial] is branch `0` of `StateLayout`
 * (remote-compose.md behavior 8: `StateLayout` always measures/paints branch 0 on frame 1).
 */
internal fun branchOrder(count: Int, initial: Int): List<Int> =
    listOf(initial) + (0 until count).filter { it != initial }
