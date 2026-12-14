package io.composecast.server.demo

import io.composecast.protocol.Alignment
import io.composecast.protocol.ChartKind
import io.composecast.protocol.Gradient
import io.composecast.protocol.GradientKind
import io.composecast.protocol.Modifier
import io.composecast.protocol.Padding
import io.composecast.server.sdk.RegistryBuilder

private const val HOURLY_VALUES =
    "3, 2, 2, 1, 2, 4, 7, 11, 14, 15, 16, 18, 19, 18, 17, 15, 13, 14, 16, 13, 10, 8, 6, 4"
private val HOURLY_LABELS = (0 until 24).map { "${it}h" }
private const val AREA_VALUES =
    "12, 14, 13, 16, 19, 17, 21, 24, 22, 26, 25, 29, 27, 24, 26, 28, 30, 27, 25, 22, 20, 18, 16, 15"

/**
 * Charts and indicators drawn on an RC canvas (T-018): progress bars, bar/area charts, star
 * ratings, and gradient cards (the ring is `gauge` and the line is `sparkline`, on `dashboard`).
 * Static values, so the screen is a golden screenshot at two widths + dark mode.
 */
internal fun RegistryBuilder.chartsScreen() {
    screen("charts") {
        padding = Padding(16)
        title = "Charts"
        text(
            "RC primitives: Canvas drawRoundRect, drawPath, drawLine + clipRect, and themed " +
                "linear/radial gradient modifiers, sized by componentWidth().",
            style = "caption",
        )
        spacer(8)
        card(
            modifier = Modifier(
                gradient = Gradient(
                    colors = listOf("{{brand.primaryColor}}", "#3B5BDB"),
                    angle = 35f,
                ),
            ),
        ) {
            text("Linear gradient card", style = "h3", color = "#FFFFFF")
            spacer(4)
            text(
                "Themed brand primary stop + hex stop, clipped to card corners.",
                style = "caption",
                color = "#E8ECFF",
            )
        }
        spacer(12)
        card(
            modifier = Modifier(
                gradient = Gradient(
                    colors = listOf("{{brand.secondaryColor}}", "{{brand.primaryColor}}"),
                    kind = GradientKind.Radial,
                ),
            ),
        ) {
            text("Radial gradient card", style = "h3", color = "#FFFFFF")
            spacer(4)
            text("Center to farthest corner, switches with Light / Dark theme.", style = "caption", color = "#F0F4FF")
        }
        spacer(12)
        card {
            text("Upload 62%  ·  Storage 7.4 / 8 GB", style = "caption")
            spacer(8)
            progress("62")
            spacer(8)
            progress("7.4", max = 8f, color = "#E8590C", height = 10)
            spacer(12)
            row(spacing = 12, verticalAlignment = Alignment.Center) {
                rating("4.5", size = 22, color = "#F59F00")
                text("4.5 / 5", style = "body")
            }
        }
        spacer(12)
        card {
            text("Bar chart (24 hours)", style = "h3")
            spacer(8)
            chart(HOURLY_VALUES, kind = ChartKind.Bar, labels = HOURLY_LABELS, height = 100)
        }
        spacer(12)
        card {
            text("Area chart (24 hours)", style = "h3")
            spacer(8)
            chart(
                AREA_VALUES,
                kind = ChartKind.Area,
                labels = HOURLY_LABELS,
                color = "{{brand.secondaryColor}}",
                height = 100,
            )
        }
    }
}
