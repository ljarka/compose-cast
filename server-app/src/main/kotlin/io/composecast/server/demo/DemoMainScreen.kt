package io.composecast.server.demo

import io.composecast.protocol.Action
import io.composecast.protocol.Padding
import io.composecast.protocol.Toolbar
import io.composecast.protocol.ToolbarAction
import io.composecast.server.sdk.RegistryBuilder

/** The demo `main` screen. */
internal fun RegistryBuilder.mainScreen() {
    screen("main") {
        padding = Padding(16)
        title = "Home"
        // Native top app bar (T-086, ADR 0061): drawn by the app, not part of the document.
        toolbar = Toolbar(
            actions = listOf(
                ToolbarAction("search", "Search", Action.Navigate("search")),
                ToolbarAction("refresh", "Reload", Action.Reload),
            ),
        )
        text("Welcome to ComposeCast", style = "h1")
        spacer(16)
        image("https://picsum.photos/400/200", alt = "Hero image")
        spacer(16)
        text("Server-driven UI for Compose", style = "body")
        button("Get started", action = "navigate:onboarding")
        spacer(8)
        button("Live data", Action.Navigate("data"))
        spacer(8)
        button("Layouts", Action.Navigate("layouts"))
        spacer(8)
        button("Dashboard", Action.Navigate("dashboard"))
        spacer(16)
        text("Remote Compose showcase", style = "h2")
        text("One screen per capability group; each starts with the primitives it uses.", style = "caption")
        spacer(8)
        button("Components", Action.Navigate("components"))
        spacer(8)
        button("Collections", Action.Navigate("collections"))
        spacer(8)
        button("Adaptive", Action.Navigate("adaptive"))
        spacer(8)
        button("Interactive", Action.Navigate("interactive"))
        spacer(8)
        button("Controls", Action.Navigate("controls"))
        spacer(8)
        button("Dynamic values", Action.Navigate("dynamic"))
        spacer(8)
        button("Gestures & effects", Action.Navigate("effects"))
        spacer(8)
        button("Text input", Action.Navigate("search"))
        spacer(8)
        button("Actions", Action.Navigate("actions"))
        spacer(8)
        button("Custom", Action.Navigate("custom"))
        spacer(8)
        button("Host bridge", Action.Navigate("host"))
        spacer(8)
        button("Charts", Action.Navigate("charts"))
        spacer(8)
        button("3D model", Action.Navigate("model3d"))
        spacer(8)
        button("Carousel", Action.Navigate("carousel"))
        spacer(8)
        button("Tilt", Action.Navigate("tilt"))
        spacer(8)
        button("Sound and confetti", Action.Navigate("reactions"))
        button("Screens in a screen", Action.Navigate("include"))
        spacer(8)
        button("Live", Action.Navigate("live"))
    }
}
