package io.composecast.server.demo

import io.composecast.protocol.Action
import io.composecast.protocol.Padding
import io.composecast.protocol.Toolbar
import io.composecast.protocol.ToolbarNavigation
import io.composecast.server.sdk.RegistryBuilder

/** The demo `onboarding` screen. */
internal fun RegistryBuilder.onboardingScreen() {
    screen("onboarding") {
        padding = Padding(16)
        title = "Get Started"
        // A flow: a close icon instead of the back arrow, no bottom navigation bar.
        toolbar = Toolbar(navigation = ToolbarNavigation.Close)
        bottomBar = false
        text(
            "RC primitives: StateLayout expand/collapse with animated visibility, entirely on the device.",
            style = "caption",
        )
        spacer(8)
        text("How it works", style = "h2")
        text("The server defines your UI. The app renders it.", style = "body")
        spacer(16)
        expandable("Local state on device", expanded = true) {
            text("Both states are in the document. Tap the header to collapse or expand without a server request.")
        }
        spacer(8)
        expandable("Wire format") {
            text("The server compiles screens to binary Remote Compose documents played natively on Android.")
        }
        spacer(16)
        button("Continue", action = "navigate:main")
        spacer(8)
        button("Actions demo", Action.Navigate("actions"))
    }
}
