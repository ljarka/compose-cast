package io.composecast.server.demo

import io.composecast.protocol.Action
import io.composecast.protocol.ButtonVariant
import io.composecast.protocol.HostType
import io.composecast.protocol.Padding
import io.composecast.server.sdk.RegistryBuilder

/**
 * Mixed-app bridge demo (T-068, ADR 0042): host-owned variables (`host.*`) updated in place by the
 * native app without refetching, and a typed `Action.Event` carrying a document value back.
 */
internal fun RegistryBuilder.hostScreen() {
    screen("host") {
        padding = Padding(16)
        title = "Mixed app bridge"
        text(
            "RC primitives: named USER: variables the app sets in place; Action.Event carries a document value.",
            style = "caption",
        )
        text(
            "Needs an app with native code of its own, such as the SDK sample. Elsewhere the values stay as they " +
                "are, and the button only sends an event to the server.",
            style = "caption",
        )
        spacer(8)
        host("cartCount", HostType.Float, "0")
        host("userName", HostType.Text, "Guest")

        text("Hello, {{host.userName}}", style = "h2")
        spacer(8)
        card {
            text("Cart: {{host.cartCount | round}} items", style = "h3")
            spacer(4)
            text(
                "Updated in place from native code via ComposeCastHostState — no network refetch.",
                style = "caption",
            )
        }
        spacer(16)
        button(
            "Open native cart",
            Action.Event("openCart", mapOf("from" to "host"), "{{host.cartCount}}"),
        )
        spacer(8)
        button("Back to home", Action.Navigate("main"), variant = ButtonVariant.Outlined)
    }
}
