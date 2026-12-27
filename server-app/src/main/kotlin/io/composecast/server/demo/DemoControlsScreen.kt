package io.composecast.server.demo

import io.composecast.protocol.Action
import io.composecast.protocol.Padding
import io.composecast.server.sdk.RegistryBuilder

/**
 * On-device stateful components (T-017): tabs, switch, checkbox, radioGroup and segmented controls
 * switching locally via `StateLayout` with zero server round-trips.
 */
internal fun RegistryBuilder.controlsScreen() {
    screen("controls") {
        padding = Padding(16)
        title = "Controls"
        value("alerts", default = 1f, min = 0f, max = 1f)
        value("period", default = 1f, min = 0f, max = 2f)
        text(
            "RC primitives: StateLayout + remoteInteger + onClick setValue; tabs and controls " +
                "switch locally with zero network requests.",
            style = "caption",
        )
        spacer(12)
        card {
            tabs {
                tab("Overview") {
                    text("Overview tab", style = "h3")
                    spacer(4)
                    text("Switching tabs swaps the StateLayout branch on the device.")
                }
                tab("Specs") {
                    text("Specs tab", style = "h3")
                    spacer(4)
                    text("Branch 0 is the initial tab so frame 1 paints without a flash.")
                }
                tab("Reviews") {
                    text("Reviews tab", style = "h3")
                    spacer(4)
                    rating("4.5", size = 20, color = "#F59F00")
                }
            }
        }
        spacer(12)
        card {
            text("Period (index: {{values.period | round}})", style = "caption")
            spacer(8)
            segmented(listOf("Day", "Week", "Month"), selected = 1, controls = "period")
            spacer(12)
            switch("Push notifications", checked = true, controls = "alerts")
            checkbox("Send weekly summary", checked = true)
            checkbox("Beta features")
        }
        spacer(12)
        card {
            text("Delivery speed", style = "h3")
            spacer(4)
            radioGroup(listOf("Standard (free)", "Express (1–2 days)", "Same-day courier"), selected = 1)
            spacer(12)
            button(
                "Save preferences",
                Action.Event("savePrefs", value = "{{values.alerts}}"),
            )
            spacer(4)
            text("Sends an event to the server, which passes it on when a webhook is set.", style = "caption")
        }
    }
}
