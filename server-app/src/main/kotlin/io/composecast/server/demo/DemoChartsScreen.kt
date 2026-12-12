package io.composecast.server.demo

import io.composecast.protocol.Padding
import io.composecast.server.sdk.RegistryBuilder

/**
 * Charts and indicators drawn on an RC canvas (T-018): progress bars (the ring is `gauge`, on the
 * `dashboard` screen). Static values, so the screen is a golden screenshot at two widths.
 */
internal fun RegistryBuilder.chartsScreen() {
    screen("charts") {
        padding = Padding(16)
        title = "Charts"
        text(
            "RC primitives: Canvas drawRoundRect + clipRect, sized by componentWidth(); " +
                "values animate on live screens.",
            style = "caption",
        )
        spacer(8)
        text("Progress", style = "h2")
        spacer(12)
        card {
            text("Upload 62%", style = "body")
            spacer(8)
            progress("62")
            spacer(16)
            text("Storage 7.4 of 8 GB", style = "body")
            spacer(8)
            progress("7.4", max = 8f, color = "#E8590C", height = 12)
            spacer(16)
            text("Onboarding 1 of 5", style = "body")
            spacer(8)
            progress("1", min = 0f, max = 5f, color = "{{brand.secondaryColor}}", height = 4)
        }
    }
}
