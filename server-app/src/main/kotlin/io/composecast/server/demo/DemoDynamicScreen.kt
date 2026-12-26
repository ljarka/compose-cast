package io.composecast.server.demo

import io.composecast.protocol.Border
import io.composecast.protocol.FontWeight
import io.composecast.protocol.Gradient
import io.composecast.protocol.Modifier
import io.composecast.protocol.Padding
import io.composecast.protocol.PluralForms
import io.composecast.protocol.ShowIf
import io.composecast.protocol.ThemedColor
import io.composecast.server.sdk.ComponentsBuilder
import io.composecast.server.sdk.RegistryBuilder

/**
 * On-device dynamic values (T-020): live clock/date, countdown (`IntegerExpression` over epoch
 * seconds), formatted numbers (`TextFromFloat`), custom light/dark themed colors (`ColorTheme`),
 * and `modifier.showIf` conditions — all evaluated by the player with zero server round-trips.
 */
internal fun RegistryBuilder.dynamicScreen() {
    screen("dynamic") {
        padding = Padding(16)
        title = "Dynamic values"
        value("amount", default = 2450.5f, min = 0f, max = 10_000f)
        plural("contacts", PluralForms("en", one = "contact", other = "contacts"))
        plural("kontakty", PluralForms("pl", one = "kontakt", few = "kontakty", many = "kontaktów"))
        value("contacts", default = 3f, min = 0f, max = 200f)
        text(
            "RC primitives: time sources (hour/minutes/seconds/date), epoch-second countdown, " +
                "TextFromFloat grouping, ColorTheme pairs and FloatExpression showIf — no requests.",
            style = "caption",
        )
        text(
            "In a browser (/play) the window always reads 256 × 256 dp and the RC API 0.",
            style = "caption",
        )
        spacer(12)
        clockCard()
        spacer(12)
        countdownCard()
        spacer(12)
        formattedNumbersCard()
        spacer(12)
        pluralFormsCard()
        spacer(12)
        responsiveShowIfCards()
    }
}

private fun ComponentsBuilder.clockCard() {
    // Live clock + date in a custom light/dark themed gradient card.
    card(
        spacing = 4,
        modifier = Modifier(
            gradient = Gradient(
                colors = listOf(
                    ThemedColor.of("#EDE7F6", "#231B38"),
                    ThemedColor.of("#E3F2FD", "#152538"),
                ),
                angle = 135f,
            ),
            border = Border(1, ThemedColor.of("#C5CAE9", "#3B3766")),
        ),
    ) {
        text(
            "DEVICE CLOCK",
            style = "caption",
            color = ThemedColor.of("#4A148C", "#CE93D8"),
            fontWeight = FontWeight.Bold,
        )
        text(
            "{{device.now | date:'HH:mm:ss'}}",
            style = "h1",
            color = ThemedColor.of("#1A1333", "#F5F2FF"),
        )
        text(
            "{{device.now | date:'yyyy-MM-dd'}}  ·  " +
                "{{device.windowWidth | round}} × {{device.windowHeight | round}} dp  ·  " +
                "RC API {{device.apiLevel | round}}",
            style = "caption",
            color = ThemedColor.of("#454063", "#C2BCD9"),
        )
    }
}

private fun ComponentsBuilder.countdownCard() {
    // Live countdown via epoch-second IntegerExpression (zero round-trips).
    card(spacing = 4) {
        text("COUNTDOWN TO 2027-06-01 UTC", style = "caption")
        text(
            "{{device.now | countdown:'2027-06-01T00:00:00Z'}}",
            style = "h2",
            color = ThemedColor.of("#0D47A1", "#90CAF9"),
        )
    }
}

private fun ComponentsBuilder.formattedNumbersCard() {
    // Formatted numbers driven by an on-device slider (zero round-trips).
    card(spacing = 8) {
        text("Formatted numbers", style = "h3")
        row(spacing = 8) {
            kpi("\${{values.amount | number:2}}", label = "US", modifier = Modifier(weight = 1f))
            kpi("{{values.amount | number:2:'eu'}} €", label = "EU", modifier = Modifier(weight = 1f))
        }
        text(
            "Space grouping: {{values.amount | number:2:'space'}} PLN",
            style = "caption",
        )
        slider("amount", step = 125.25f, color = ThemedColor.of("#00695C", "#4DB6AC"))
    }
}

private fun ComponentsBuilder.pluralFormsCard() {
    // The word form that fits the number, picked by the player (T-103): TextLookup over the forms.
    card(spacing = 8) {
        text("Plural forms", style = "h3")
        text("{{values.contacts | round}} {{values.contacts | plural:contacts}}")
        text("{{values.contacts | round}} {{values.contacts | plural:kontakty}}")
        stepper("contacts")
    }
}

private fun ComponentsBuilder.responsiveShowIfCards() {
    // Conditional visibility (`modifier.showIf`): phone vs tablet sections in one document.
    card(
        spacing = 4,
        modifier = Modifier(
            background = ThemedColor.of("#FFF3E0", "#332414"),
            border = Border(1, ThemedColor.of("#FFB74D", "#8D5A20")),
            showIf = ShowIf(windowWidthBelow = 600),
        ),
    ) {
        text(
            "Phone layout (< 600 dp)",
            style = "h3",
            color = ThemedColor.of("#BF360C", "#FFAB91"),
        )
        text(
            "Shown via modifier.showIf.windowWidthBelow on narrow screens; hidden on tablets.",
            style = "caption",
        )
    }
    card(
        spacing = 4,
        modifier = Modifier(
            background = ThemedColor.of("#E8F5E9", "#142B18"),
            border = Border(1, ThemedColor.of("#66BB6A", "#2E7D32")),
            showIf = ShowIf(windowWidthAtLeast = 600),
        ),
    ) {
        text(
            "Tablet panel (≥ 600 dp)",
            style = "h3",
            color = ThemedColor.of("#1B5E20", "#A5D6A7"),
        )
        text(
            "Shown via modifier.showIf.windowWidthAtLeast on wide screens; hidden on phones.",
            style = "caption",
        )
    }
}
