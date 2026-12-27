package io.composecast.server.demo

import io.composecast.protocol.Alignment
import io.composecast.protocol.Dimension
import io.composecast.protocol.Gradient
import io.composecast.protocol.Modifier
import io.composecast.protocol.Offset
import io.composecast.protocol.Padding
import io.composecast.protocol.Tilt
import io.composecast.server.sdk.ComponentsBuilder
import io.composecast.server.sdk.RegistryBuilder

/** Components that follow the tilt of the phone (T-107): layers at different depths and a card that turns. */
internal fun RegistryBuilder.tiltScreen() {
    screen("tilt") {
        padding = Padding(16)
        title = "Tilt"
        text("Tilt the phone: the accelerometer moves the layers, on the device alone.", style = "caption")
        text("In a browser (/play) nothing moves: there is no accelerometer to read.", style = "caption")
        spacer(16)
        text("Layers at different depths", style = "h3")
        spacer(8)
        landscape()
        spacer(24)
        text("A card that turns", style = "h3")
        spacer(16)
        memberCard()
        spacer(16)
    }
}

/** The nearer a layer, the farther it moves. The box clips what the layers push out. */
private fun ComponentsBuilder.landscape() {
    box(
        horizontalAlignment = Alignment.Center,
        verticalAlignment = Alignment.Center,
        modifier = Modifier(
            width = Dimension.Fill,
            height = Dimension.Dp(240),
            cornerRadius = 20,
            gradient = Gradient(listOf("#1A237E", "#F06292")),
        ),
    ) {
        disc(56, 56, "#FFF3E0", Offset(110f, -72f), shift = 4f)
        disc(230, 230, "#7B4B9A", Offset(-105f, 145f), shift = 10f)
        disc(240, 240, "#512E7A", Offset(95f, 160f), shift = 20f)
        disc(340, 170, "#2A1650", Offset(-20f, 165f), shift = 34f)
        text(
            "Good evening",
            style = "h1",
            color = "#FFFFFF",
            modifier = Modifier(
                width = Dimension.Wrap,
                offset = Offset(0f, -8f),
                tilt = Tilt(shift = -10f),
            ),
        )
    }
}

private fun ComponentsBuilder.disc(width: Int, height: Int, color: String, offset: Offset, shift: Float) {
    box(
        modifier = Modifier(
            width = Dimension.Dp(width),
            height = Dimension.Dp(height),
            background = color,
            cornerRadius = height / 2,
            offset = offset,
            tilt = Tilt(shift = shift),
        ),
    ) { }
}

private fun ComponentsBuilder.memberCard() {
    column(
        spacing = 6,
        modifier = Modifier(
            cornerRadius = 20,
            padding = Padding(24),
            gradient = Gradient(listOf("#00897B", "#004D40")),
            tilt = Tilt(turn = 18f),
        ),
    ) {
        text("COMPOSE CAST", color = "#B2DFDB", style = "caption")
        text("Member card", color = "#FFFFFF", style = "h2")
        spacer(28)
        text("4000 1234 5678 9010", color = "#FFFFFF", style = "h3", modifier = Modifier(tilt = Tilt(shift = 6f)))
        text("Valid until 12/29", color = "#B2DFDB", style = "caption")
    }
}
