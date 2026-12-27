package io.composecast.server.demo

import io.composecast.protocol.Action
import io.composecast.protocol.Dimension
import io.composecast.protocol.Modifier
import io.composecast.protocol.Padding
import io.composecast.server.sdk.RegistryBuilder

/** Screens made of other screens (T-109): a product shown three times and a help box many screens could share. */
internal fun RegistryBuilder.includeScreens() {
    screen("include") {
        padding = Padding(16)
        title = "Screens in a screen"
        text("The products and the help box are screens of their own. Change one, and it changes here too.")
        spacer(16)
        include("product", mapOf("name" to "Coffee", "price" to "3.50", "note" to "Medium roast"))
        spacer(12)
        row(spacing = 12) {
            include("product", mapOf("name" to "Tea", "price" to "2.80"), Modifier(weight = 1f))
            include("product", mapOf("name" to "Cocoa", "price" to "4.10"), Modifier(weight = 1f))
        }
        spacer(24)
        include("help")
    }
    screen("product") {
        padding = Padding(16)
        title = "Product"
        param("name", default = "Product")
        param("price", default = "0")
        param("note", default = "In stock")
        card(spacing = 4) {
            text("{{params.name}}", style = "h3")
            text("{{params.note}}", style = "caption")
            text("$ {{params.price}}", color = "{{brand.primaryColor}}")
        }
    }
    screen("help") {
        padding = Padding(16)
        title = "Help"
        row(
            spacing = 12,
            modifier = Modifier(background = "#EDE7F6", cornerRadius = 16, padding = Padding(16)),
        ) {
            column(modifier = Modifier(weight = 1f)) {
                text("Need help?", style = "h3", color = "#1A1A1A")
                text("We answer every day from 8 to 20.", style = "caption", color = "#1A1A1A")
            }
            button("Ask", Action.Navigate("actions"), modifier = Modifier(width = Dimension.Wrap))
        }
    }
}
