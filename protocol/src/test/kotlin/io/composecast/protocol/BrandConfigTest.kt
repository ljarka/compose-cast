package io.composecast.protocol

import kotlin.test.Test
import kotlin.test.assertEquals

class BrandConfigTest {
    @Test
    fun `problems name the field`() {
        assertEquals(emptyList(), BrandConfig("Acme", "#112233", "#AA112233", surfaceColor = "#FFFFFF").problems())
        assertEquals(
            listOf(
                "name: must not be blank",
                "primaryColor: expected #RRGGBB or #AARRGGBB, was 'red'",
                "outlineColor: expected #RRGGBB or #AARRGGBB, was '#12345'",
            ),
            BrandConfig(" ", "red", "#112233", outlineColor = "#12345").problems(),
        )
        // BrandConfig itself stays hex-only (tokens cannot reference themselves).
        assertEquals(
            listOf("primaryColor: expected #RRGGBB or #AARRGGBB, was '{{brand.primaryColor}}'"),
            BrandConfig("Acme", "{{brand.primaryColor}}", "#112233").problems(),
        )
    }

    @Test
    fun `screen color fields accept brand tokens and reject unknown brand fields`() {
        val valid = ScreenDefinition(
            id = "themed",
            title = "Themed",
            components = listOf(
                Component.Text(
                    "Hi",
                    color = "{{brand.primaryColor}}",
                    modifier = Modifier(
                        background = "{{brand.surfaceColor}}",
                        border = Border(1, "{{brand.outlineColor}}"),
                    ),
                ),
                Component.Divider(color = "{{brand.secondaryColor}}"),
                Component.Gauge("50", color = "{{brand.primaryColor}}", trackColor = "{{brand.outlineColor}}"),
                Component.Sparkline("1, 2, 3", color = "{{brand.secondaryColor}}"),
                Component.Kpi("42", color = "{{brand.textColor}}"),
            ),
        )
        assertEquals(emptyList(), valid.problems())

        val invalid = ScreenDefinition(
            id = "bad",
            title = "Bad",
            components = listOf(Component.Text("Hi", color = "{{brand.nope}}")),
        )
        assertEquals(1, invalid.problems().size)
        assertEquals(true, "unknown brand color 'nope'" in invalid.problems().single())
    }
}
