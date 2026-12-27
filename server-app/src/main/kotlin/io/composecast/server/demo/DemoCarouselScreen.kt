package io.composecast.server.demo

import io.composecast.protocol.Action
import io.composecast.protocol.ContentScale
import io.composecast.protocol.Dimension
import io.composecast.protocol.Modifier
import io.composecast.protocol.Padding
import io.composecast.server.sdk.RegistryBuilder

/** Pages swiped with a finger that come to rest on a page (T-106). */
internal fun RegistryBuilder.carouselScreen() {
    screen("carousel") {
        padding = Padding(16)
        title = "Carousel"
        text("Swipe a page sideways: it always comes to rest on a page.", style = "caption")
        text("In a browser (/play) pages do not stop, and the dots stand still.", style = "caption")
        spacer(16)
        text("Full width", style = "h3")
        spacer(8)
        carousel {
            for ((name, background) in ONBOARDING_PAGES) {
                column(
                    modifier = Modifier(background = background, cornerRadius = 16, padding = Padding(24)),
                    spacing = 8,
                ) {
                    text(name, style = "h2", color = "#FFFFFF")
                    text("This page is as wide as the screen.", color = "#FFFFFF")
                }
            }
        }
        spacer(24)
        text("With a peek of the next page", style = "h3")
        spacer(8)
        carousel(pageFraction = 0.85f, spacing = 12, color = "{{brand.secondaryColor}}") {
            for (i in 1..4) {
                card(spacing = 8) {
                    image(
                        HERO_IMAGE,
                        alt = "Offer $i",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier(height = Dimension.Dp(140), cornerRadius = 8),
                    )
                    text("Offer $i", style = "h3")
                    button("Details", Action.Custom("Offer $i"))
                }
            }
        }
        spacer(24)
        text("Many pages: a bar instead of dots", style = "h3")
        spacer(8)
        carousel(pageFraction = 0.75f) {
            for (i in 1..20) card { text("Tip $i of 20") }
        }
    }
}

private val ONBOARDING_PAGES = listOf("Welcome" to "#6200EE", "Discover" to "#00796B", "Start" to "#C2185B")
