package io.composecast.server.sdk.render

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcFontWeight
import androidx.compose.remote.creation.dsl.RcMarqueeAnimationMode
import androidx.compose.remote.creation.dsl.RcScope
import androidx.compose.remote.creation.dsl.RcTextAlign
import androidx.compose.remote.creation.dsl.RcTextOverflow
import androidx.compose.remote.creation.dsl.height
import androidx.compose.remote.creation.dsl.marquee
import androidx.compose.remote.creation.dsl.visibility
import androidx.compose.remote.creation.dsl.width
import io.composecast.protocol.Component
import io.composecast.protocol.Dimension
import io.composecast.protocol.Padding
import io.composecast.protocol.TextStyle
import io.composecast.server.sdk.render.RemoteComposeRenderer.Companion.parseColor
import io.composecast.protocol.Modifier as CcModifier

/** Renders [children] in order, with [spacing] dp spacers between them along the slot's axis. */
internal fun RcScope.renderChildren(env: RenderEnv, children: List<Component>, slot: Slot, spacing: Int = 0) {
    children.forEachIndexed { i, child ->
        if (i > 0 && spacing > 0) {
            val baseSpacer = when (slot.axis) {
                Axis.Horizontal -> Modifier.width(spacing.toFloat())
                Axis.Vertical, Axis.Stack -> Modifier.height(spacing.toFloat())
            }
            val visState = combinedVisibility(env, child.modifier)
            Spacer(if (visState != null) baseSpacer.visibility(visState) else baseSpacer)
        }
        renderNode(env, child, slot)
    }
}

/** One component → RC operations. Groups live in Containers.kt, Images.kt and Interactive.kt. */
internal fun RcScope.renderNode(env: RenderEnv, node: Component, slot: Slot) {
    if (node.modifier.gradient != null) {
        renderWithGradient(env, node, slot)
        return
    }
    when (node) {
        is Component.Text -> renderText(env, node, slot)
        is Component.Image -> renderImage(env, node, slot)
        is Component.Icon -> renderIcon(env, node, slot)
        is Component.Divider -> Box(
            modifier = boxModel(
                env,
                node.modifier.let {
                    if (it.background == null &&
                        node.color != null
                    ) {
                        it.copy(background = node.color)
                    } else {
                        it
                    }
                },
                slot,
                defaultWidth = Dimension.Fill,
                defaultHeight = Dimension.Dp(node.thickness),
                defaultBackground = env.theme.outline,
            ),
        ) {}
        is Component.Spacer -> {
            val size = Dimension.Dp(node.height)
            Spacer(
                if (slot.axis == Axis.Horizontal) {
                    boxModel(env, node.modifier, slot, defaultWidth = size)
                } else {
                    boxModel(env, node.modifier, slot, defaultWidth = null, defaultHeight = size)
                },
            )
        }
        is Component.Button -> renderButton(env, node, slot)
        is Component.Expandable -> renderExpandable(env, node, slot)
        is Component.Tabs -> renderTabs(env, node, slot)
        is Component.Switch -> renderSwitch(env, node, slot)
        is Component.Checkbox -> renderCheckbox(env, node, slot)
        is Component.RadioGroup -> renderRadioGroup(env, node, slot)
        is Component.Segmented -> renderSegmented(env, node, slot)
        is Component.Card -> renderCard(env, node, slot)
        is Component.Column -> renderColumn(env, node, slot)
        is Component.Row -> renderRow(env, node, slot)
        is Component.ButtonGroup -> renderButtonGroup(env, node, slot)
        is Component.Box -> renderBox(env, node, slot)
        is Component.FitBox -> renderFitBox(env, node, slot)
        is Component.Flow -> renderFlow(env, node, slot)
        is Component.Grid -> renderGrid(env, node, slot)
        is Component.Gauge -> renderGauge(env, node, slot)
        is Component.Sparkline -> renderSparkline(env, node, slot)
        is Component.Progress -> renderProgress(env, node, slot)
        is Component.Chart -> renderChart(env, node, slot)
        is Component.Rating -> renderRating(env, node, slot)
        is Component.Kpi -> renderKpi(env, node, slot)
        is Component.Slider -> renderSlider(env, node, slot)
        is Component.Stepper -> renderStepper(env, node, slot)
        is Component.TextField -> renderTextField(env, node, slot)
        is Component.Custom -> RcJsonComponents.render(this, env, node, slot)
        // BoundScreen expands repeats before rendering (T-006).
        is Component.Repeat -> error("repeat must be expanded before rendering")
    }
}

/**
 * RC `Modifier.background` takes a single color only (no gradient), and `Modifier.drawWithContent`
 * is dropped on layout managers in alpha25, so a gradient modifier wraps the component in a `Box`
 * with a `Canvas(fillMaxSize)` underneath inside the component's clip shape (T-018).
 */
private fun RcScope.renderWithGradient(env: RenderEnv, node: Component, slot: Slot) {
    val m = node.modifier
    val gradient = m.gradient!!
    val outer = m.copy(padding = null, background = null, gradient = null, scroll = null)
    val innerMod = CcModifier(
        padding = m.padding,
        background = m.background,
        scroll = m.scroll,
        width = if (m.width == Dimension.Wrap) Dimension.Wrap else Dimension.Fill,
    )
    Box(
        modifier = boxModel(
            env,
            outer,
            slot,
            defaultCornerRadius = if (node is Component.Card) CARD_RADIUS else null,
        ),
    ) {
        renderGradientCanvas(env, gradient)
        if (node is Component.Card) {
            Column(
                modifier = boxModel(
                    env,
                    innerMod,
                    Slot(Axis.Stack),
                    defaultPadding = Padding(CARD_PADDING),
                ),
            ) {
                renderChildren(env, node.children, Slot(Axis.Vertical) { mod, w -> mod.weight(w) }, node.spacing)
            }
        } else {
            renderNode(env, node.withModifier(innerMod), Slot(Axis.Stack))
        }
    }
}

private fun Component.withModifier(m: CcModifier): Component = when (this) {
    is Component.Text -> copy(modifier = m)
    is Component.Image -> copy(modifier = m)
    is Component.Icon -> copy(modifier = m)
    is Component.Divider -> copy(modifier = m)
    is Component.Card -> copy(modifier = m)
    is Component.Button -> copy(modifier = m)
    is Component.Spacer -> copy(modifier = m)
    is Component.Column -> copy(modifier = m)
    is Component.Row -> copy(modifier = m)
    is Component.ButtonGroup -> copy(modifier = m)
    is Component.Box -> copy(modifier = m)
    is Component.FitBox -> copy(modifier = m)
    is Component.Flow -> copy(modifier = m)
    is Component.Grid -> copy(modifier = m)
    is Component.Expandable -> copy(modifier = m)
    is Component.Tabs -> copy(modifier = m)
    is Component.Switch -> copy(modifier = m)
    is Component.Checkbox -> copy(modifier = m)
    is Component.RadioGroup -> copy(modifier = m)
    is Component.Segmented -> copy(modifier = m)
    is Component.Gauge -> copy(modifier = m)
    is Component.Sparkline -> copy(modifier = m)
    is Component.Progress -> copy(modifier = m)
    is Component.Chart -> copy(modifier = m)
    is Component.Rating -> copy(modifier = m)
    is Component.Kpi -> copy(modifier = m)
    is Component.Slider -> copy(modifier = m)
    is Component.Stepper -> copy(modifier = m)
    is Component.TextField -> copy(modifier = m)
    is Component.Custom -> copy(modifier = m)
    is Component.Repeat -> this
}

private fun RcScope.renderText(env: RenderEnv, node: Component.Text, slot: Slot) {
    val (styleSize, styleWeight) = when (node.style) {
        TextStyle.H1 -> 32 to RcFontWeight.W700
        TextStyle.H2 -> 24 to RcFontWeight.W700
        TextStyle.H3 -> 20 to RcFontWeight.W500
        TextStyle.Body -> 16 to RcFontWeight.W400
        TextStyle.Caption -> 12 to RcFontWeight.W400
    }
    val modifier = boxModel(env, node.modifier, slot) { m ->
        if (node.marquee) {
            m.marquee(
                iterations = Int.MAX_VALUE,
                animationMode = RcMarqueeAnimationMode.Immediately,
                repeatDelayMillis = MARQUEE_DELAY_MS,
                initialDelayMillis = MARQUEE_DELAY_MS,
                spacing = MARQUEE_SPACING_DP,
                velocity = MARQUEE_VELOCITY_DP_S,
            )
        } else {
            m
        }
    }
    val themedColor = node.color?.let(env::brandColor) ?: env.theme.text
    val explicitColor = node.color?.takeIf { env.brandColor(it) == null }?.let(::parseColor)
    val fontSize = sp(node.fontSize ?: styleSize)
    val fontWeight = node.fontWeight?.toRc() ?: styleWeight
    val textAlign = node.textAlign?.toRc() ?: RcTextAlign.Start
    val overflow = node.overflow?.toRc() ?: RcTextOverflow.Clip
    val maxLines = node.maxLines ?: Int.MAX_VALUE
    val dynamic = resolveDynamicText(env, node.text)
    if (dynamic != null) {
        if (explicitColor != null) {
            Text(
                dynamic,
                modifier = modifier,
                color = explicitColor,
                fontSize = fontSize,
                fontWeight = fontWeight,
                textAlign = textAlign,
                overflow = overflow,
                maxLines = maxLines,
            )
        } else {
            Text(
                dynamic,
                modifier = modifier,
                color = themedColor,
                fontSize = fontSize,
                fontWeight = fontWeight,
                textAlign = textAlign,
                overflow = overflow,
                maxLines = maxLines,
            )
        }
    } else if (explicitColor != null) {
        Text(
            node.text,
            modifier = modifier,
            color = explicitColor,
            fontSize = fontSize,
            fontWeight = fontWeight,
            textAlign = textAlign,
            overflow = overflow,
            maxLines = maxLines,
        )
    } else {
        Text(
            node.text,
            modifier = modifier,
            color = themedColor,
            fontSize = fontSize,
            fontWeight = fontWeight,
            textAlign = textAlign,
            overflow = overflow,
            maxLines = maxLines,
        )
    }
}
