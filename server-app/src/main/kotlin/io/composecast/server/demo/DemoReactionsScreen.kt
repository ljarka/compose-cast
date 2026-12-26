package io.composecast.server.demo

import io.composecast.protocol.Action
import io.composecast.protocol.Alignment
import io.composecast.protocol.Dimension
import io.composecast.protocol.Gradient
import io.composecast.protocol.Haptic
import io.composecast.protocol.Modifier
import io.composecast.protocol.Padding
import io.composecast.protocol.Particles
import io.composecast.protocol.Sound
import io.composecast.protocol.Visibility
import io.composecast.server.sdk.ComponentsBuilder
import io.composecast.server.sdk.RegistryBuilder

/** Sounds and confetti that answer a tap (T-108). */
internal fun RegistryBuilder.reactionsScreen() {
    screen("reactions") {
        padding = Padding(16)
        title = "Sound and confetti"
        text("The answer to a tap is in the document: no request, no code in the app.", style = "caption")
        spacer(16)
        celebration()
        spacer(24)
        text("Sounds", style = "h3")
        spacer(8)
        row(spacing = 12) {
            sound("Click", "#3949AB", Sound.Click)
            sound("Pop", "#00897B", Sound.Pop)
        }
        spacer(12)
        row(spacing = 12) {
            sound("Success", "#43A047", Sound.Success)
            sound("Error", "#C62828", Sound.Error)
        }
        spacer(16)
        text("Silent when the phone is muted, and in a browser (/play).", style = "caption")
    }
}

private fun ComponentsBuilder.celebration() {
    column(
        spacing = 8,
        horizontalAlignment = Alignment.Center,
        modifier = Modifier(
            cornerRadius = 20,
            padding = Padding(24),
            gradient = Gradient(listOf("#5E35B1", "#D81B60")),
        ),
    ) {
        text("Order placed", color = "#FFFFFF", style = "h2", modifier = Modifier(width = Dimension.Wrap))
        text("Tap to celebrate", color = "#F8BBD0", modifier = Modifier(width = Dimension.Wrap))
        spacer(8)
        button(
            "Celebrate",
            Action.Show("thanks"),
            modifier = Modifier(sound = Sound.Success, particles = Particles.Confetti, haptic = Haptic.Confirm),
        )
        text(
            "Thank you!",
            color = "#FFFFFF",
            style = "h3",
            modifier = Modifier(width = Dimension.Wrap, visibility = Visibility("thanks", hidden = true)),
        )
    }
}

private fun ComponentsBuilder.sound(label: String, color: String, sound: Sound) {
    box(
        horizontalAlignment = Alignment.Center,
        modifier = Modifier(
            weight = 1f,
            background = color,
            cornerRadius = 16,
            padding = Padding(20),
            action = Action.Track("sound"),
            sound = sound,
        ),
    ) {
        text(label, color = "#FFFFFF", modifier = Modifier(width = Dimension.Wrap))
    }
}
