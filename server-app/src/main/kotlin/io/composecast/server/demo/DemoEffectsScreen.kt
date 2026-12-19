package io.composecast.server.demo

import io.composecast.protocol.Action
import io.composecast.protocol.Alignment
import io.composecast.protocol.Arrangement
import io.composecast.protocol.Border
import io.composecast.protocol.ButtonVariant
import io.composecast.protocol.Dimension
import io.composecast.protocol.FontWeight
import io.composecast.protocol.Haptic
import io.composecast.protocol.Modifier
import io.composecast.protocol.Offset
import io.composecast.protocol.Padding
import io.composecast.protocol.Semantics
import io.composecast.protocol.ThemedColor
import io.composecast.server.sdk.ComponentsBuilder
import io.composecast.server.sdk.RegistryBuilder

/**
 * Gestures, haptics, ripple opt-out, and visual effects (T-019): `longPressAction`,
 * `doubleTapAction`, `haptic`, `ripple = false`, `alpha`, `rotation`, `scale`, `translate`,
 * `offset`, and `zIndex`.
 */
internal fun RegistryBuilder.effectsScreen() {
    screen("effects") {
        padding = Padding(16)
        title = "Gestures & effects"
        text(
            "RC primitives: onLongClick, onDoubleClick, ripple opt-out, haptic host actions, " +
                "graphicsLayer (alpha, rotation, scale, translate), offset and zIndex.",
            style = "caption",
        )
        spacer(12)
        gesturesSection()
        spacer(16)
        alphaSection()
        spacer(16)
        transformSection()
        spacer(16)
        layeringSection()
        spacer(16)
    }
}

private fun ComponentsBuilder.gesturesSection() {
    text("Gestures & haptics", style = "h2")
    spacer(8)
    card(
        spacing = 4,
        modifier = Modifier(
            background = ThemedColor.of("#EDE7F6", "#261E3B"),
            border = Border(1, ThemedColor.of("#B39DDB", "#5E4B8B")),
            action = Action.Custom("tap"),
            longPressAction = Action.Custom("long-press"),
            doubleTapAction = Action.Custom("double-tap"),
            haptic = Haptic.Confirm,
            semantics = Semantics(description = "Gesture pad"),
        ),
    ) {
        text(
            "Tap · Long-press · Double-tap",
            style = "h3",
            color = ThemedColor.of("#311B92", "#E1D5FF"),
        )
        text(
            "One component with three distinct actions and confirm haptic feedback.",
            style = "caption",
            color = ThemedColor.of("#4A3D6E", "#C2B6E0"),
        )
    }
    spacer(8)
    row(spacing = 8) {
        button(
            "Hold for more",
            Action.Custom("quick-save"),
            modifier = Modifier(
                weight = 1f,
                longPressAction = Action.Custom("save-options"),
                haptic = Haptic.LongPress,
            ),
        )
        button(
            "No ripple",
            Action.Custom("quiet"),
            variant = ButtonVariant.Outlined,
            modifier = Modifier(
                weight = 1f,
                ripple = false,
                haptic = Haptic.Click,
            ),
        )
    }
}

private fun ComponentsBuilder.alphaSection() {
    text("Opacity (alpha)", style = "h2")
    spacer(8)
    row(spacing = 8) {
        alphaChip("100%", null)
        alphaChip("60%", 0.6f)
        alphaChip("25%", 0.25f)
    }
}

private fun ComponentsBuilder.alphaChip(label: String, alpha: Float?) {
    box(
        horizontalAlignment = Alignment.Center,
        verticalAlignment = Alignment.Center,
        modifier = Modifier(
            weight = 1f,
            height = Dimension.Dp(48),
            background = ThemedColor.of("#6200EE", "#BB86FC"),
            cornerRadius = 12,
            alpha = alpha,
        ),
    ) {
        text(
            label,
            color = ThemedColor.of("#FFFFFF", "#120A24"),
            fontWeight = FontWeight.Bold,
            modifier = Modifier(width = Dimension.Wrap),
        )
    }
}

private fun ComponentsBuilder.transformSection() {
    text("Rotation & scale", style = "h2")
    spacer(12)
    row(
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.Center,
        modifier = Modifier(padding = Padding(top = 12, bottom = 12)),
    ) {
        transformBadge("-8°", ThemedColor.of("#00695C", "#26A69A"), Modifier(rotation = -8f))
        transformBadge("1.15×", ThemedColor.of("#E65100", "#FF9800"), Modifier(scale = 1.15f))
        transformBadge("+10°", ThemedColor.of("#283593", "#5C6BC0"), Modifier(rotation = 10f))
    }
}

private fun ComponentsBuilder.transformBadge(label: String, bg: String, effect: Modifier) {
    box(
        horizontalAlignment = Alignment.Center,
        verticalAlignment = Alignment.Center,
        modifier = effect.copy(
            width = Dimension.Dp(84),
            height = Dimension.Dp(44),
            background = bg,
            cornerRadius = 10,
        ),
    ) {
        text(
            label,
            color = "#FFFFFF",
            fontWeight = FontWeight.Bold,
            modifier = Modifier(width = Dimension.Wrap),
        )
    }
}

private fun ComponentsBuilder.layeringSection() {
    text("Offset, translate & z-order", style = "h2")
    spacer(8)
    box(modifier = Modifier(height = Dimension.Dp(116))) {
        box(
            modifier = Modifier(
                width = Dimension.Dp(190),
                height = Dimension.Dp(72),
                padding = Padding(12),
                background = ThemedColor.of("#1565C0", "#1E88E5"),
                cornerRadius = 12,
                zIndex = 2f,
            ),
        ) {
            text("Declared first · zIndex = 2", color = "#FFFFFF", fontWeight = FontWeight.Bold)
        }
        box(
            modifier = Modifier(
                width = Dimension.Dp(190),
                height = Dimension.Dp(72),
                padding = Padding(12),
                background = ThemedColor.of("#2E7D32", "#43A047"),
                cornerRadius = 12,
                offset = Offset(48f, 36f),
            ),
        ) {
            text("Declared second · offset", color = "#FFFFFF", fontWeight = FontWeight.Bold)
        }
    }
    spacer(8)
    box(
        modifier = Modifier(
            width = Dimension.Dp(240),
            padding = Padding(start = 14, top = 10, end = 14, bottom = 10),
            background = ThemedColor.of("#4527A0", "#7E57C2"),
            cornerRadius = 10,
            translate = Offset(24f, 0f),
            alpha = 0.85f,
        ),
    ) {
        text("translate (24, 0) dp · alpha 0.85", color = "#FFFFFF", fontWeight = FontWeight.Medium)
    }
}
