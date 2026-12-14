package io.composecast.server.demo

import io.composecast.protocol.Alignment
import io.composecast.protocol.ChartKind
import io.composecast.protocol.Padding
import io.composecast.server.sdk.RegistryBuilder

private const val HOURLY_VALUES =
    "3, 2, 2, 1, 2, 4, 7, 11, 14, 15, 16, 18, 19, 18, 17, 15, 13, 14, 16, 13, 10, 8, 6, 4"
private val HOURLY_LABELS = (0 until 24).map { "${it}h" }
private const val AREA_VALUES =
    "12, 14, 13, 16, 19, 17, 21, 24, 22, 26, 25, 29, 27, 24, 26, 28, 30, 27, 25, 22, 20, 18, 16, 15"

/**
 * Charts and indicators drawn on an RC canvas (T-018): progress bars, bar/area charts (the ring is
 * `gauge` and the line is `sparkline`, on the `dashboard` screen). Static values, so the screen is
 * a golden screenshot at two widths.
 */
internal fun RegistryBuilder.chartsScreen() {
    screen("charts") {
        padding = Padding(16)
        title = "Charts"
        text(
            "RC primitives: Canvas drawRoundRect, drawPath, drawLine + clipRect, sized by " +
                "componentWidth(); values animate or replace by id on live screens.",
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
        spacer(16)
        text("Bar chart (24 hours)", style = "h2")
        spacer(12)
        card {
            chart(HOURLY_VALUES, kind = ChartKind.Bar, labels = HOURLY_LABELS, height = 140)
        }
        spacer(16)
        text("Area chart (24 hours)", style = "h2")
        spacer(12)
        card {
            chart(
                AREA_VALUES,
                kind = ChartKind.Area,
                labels = HOURLY_LABELS,
                color = "{{brand.secondaryColor}}",
                height = 140,
            )
        }
        spacer(16)
        text("Rating", style = "h2")
        spacer(12)
        card {
            row(spacing = 12, verticalAlignment = Alignment.Center) {
                rating("4.5", size = 24, color = "#F59F00")
                text("4.5 / 5", style = "body")
            }
            spacer(12)
            row(spacing = 12, verticalAlignment = Alignment.Center) {
                rating("3", max = 5, size = 18)
                text("3.0 / 5", style = "caption")
            }
        }
    }
}
