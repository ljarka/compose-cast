package io.composecast.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DeviceValuesTest {

    @Test
    fun `parses valid date patterns and rejects unknown tokens`() {
        val pieces = DeviceValues.parseDatePattern("yyyy-MM-dd HH:mm:ss")
        assertEquals(
            listOf(
                DeviceValues.Piece.Date(DeviceValues.DateField.Year4),
                DeviceValues.Piece.Literal("-"),
                DeviceValues.Piece.Date(DeviceValues.DateField.Month2),
                DeviceValues.Piece.Literal("-"),
                DeviceValues.Piece.Date(DeviceValues.DateField.Day2),
                DeviceValues.Piece.Literal(" "),
                DeviceValues.Piece.Date(DeviceValues.DateField.Hour24Padded),
                DeviceValues.Piece.Literal(":"),
                DeviceValues.Piece.Date(DeviceValues.DateField.Minute),
                DeviceValues.Piece.Literal(":"),
                DeviceValues.Piece.Date(DeviceValues.DateField.Second),
            ),
            pieces,
        )
        val screen = ScreenDefinition(
            id = "clock",
            components = listOf(Component.Text("{{device.now | date:'EEEE'}}")),
        )
        assertTrue(screen.problems().any { "unsupported 'E'" in it }, "${screen.problems()}")
    }

    @Test
    fun `parses countdown target and format and rejects invalid targets`() {
        assertEquals(1_798_761_600_000L, DeviceValues.countdownTarget("2027-01-01T00:00:00Z"))
        assertEquals(
            listOf(
                DeviceValues.Piece.Countdown(DeviceValues.CountdownField.Days),
                DeviceValues.Piece.Literal("d "),
                DeviceValues.Piece.Countdown(DeviceValues.CountdownField.Hours),
                DeviceValues.Piece.Literal(":"),
                DeviceValues.Piece.Countdown(DeviceValues.CountdownField.Minutes),
                DeviceValues.Piece.Literal(":"),
                DeviceValues.Piece.Countdown(DeviceValues.CountdownField.Seconds),
                DeviceValues.Piece.Literal(" %"),
            ),
            DeviceValues.parseCountdownFormat("%dd %H:%M:%S %%"),
        )
        val bad = ScreenDefinition(
            id = "bad",
            components = listOf(
                Component.Text("{{device.now | countdown:'not-a-date'}}"),
                Component.Text("{{device.now | countdown:'2027-01-01T00:00:00Z':'%q'}}"),
                Component.Text("{{params.x | countdown:'2027-01-01T00:00:00Z'}}"),
            ),
            params = mapOf("x" to ParamSpec()),
        )
        val problems = bad.problems()
        assertTrue(problems.any { "ISO-8601" in it }, "$problems")
        assertTrue(problems.any { "unsupported '%q'" in it }, "$problems")
        assertTrue(problems.any { "'countdown' only works on {{device.now}}" in it }, "$problems")
    }

    @Test
    fun `validates device bindings, number filter, and disallowed locations`() {
        val ok = ScreenDefinition(
            id = "ok",
            values = mapOf("amount" to ScreenValue(default = "1234.5", min = 0f, max = 5000f)),
            host = mapOf("balance" to HostVariable(type = HostType.Float, default = "999.5")),
            components = listOf(
                Component.Text("{{device.now}}"),
                Component.Text("{{device.now | date:'HH:mm:ss'}}"),
                Component.Text("{{device.now | countdown:'2027-06-01T00:00:00Z'}}"),
                Component.Text("{{device.windowWidth | round}} x {{device.windowHeight | number:0}}"),
                Component.Text("{{device.apiLevel | round}}"),
                Component.Text("{{values.amount | number:2}} / {{values.amount | number:2:'eu'}}"),
                Component.Text("{{host.balance | number:2:'space'}}"),
            ),
        )
        assertEquals(emptyList(), ok.problems())

        val bad = ScreenDefinition(
            id = "bad",
            title = "{{device.now}}",
            values = mapOf("v" to ScreenValue(default = "1")),
            components = listOf(
                Component.Text("{{device.unknown}}"),
                Component.Text("{{device.now | upper}}"),
                Component.Text("{{device.windowWidth | date:'HH'}}"),
                Component.Text("{{values.v | number:9}}"),
                Component.Text("{{values.v | number:2:'jp'}}"),
            ),
        )
        val problems = bad.problems()
        assertTrue(problems.any { "title" in it && "only work in component text" in it }, "$problems")
        assertTrue(problems.any { "unknown device value" in it }, "$problems")
        assertTrue(problems.any { "device.now only supports" in it }, "$problems")
        assertTrue(problems.any { "device.windowWidth only supports" in it }, "$problems")
        assertTrue(problems.any { "number decimals must be 0..4" in it }, "$problems")
        assertTrue(problems.any { "number style must be one of" in it }, "$problems")
    }

    @Test
    fun `themed color serializes as light-dark object and round-trips`() {
        val json = """
            {
              "id": "themed",
              "components": [
                {
                  "type": "text",
                  "text": "Hello",
                  "color": { "light": "#112233", "dark": "#AABBCC" },
                  "modifier": {
                    "background": { "light": "#FFFFFF", "dark": "#1E1E24" },
                    "border": { "width": 1, "color": { "light": "#DDDDDD", "dark": "#333340" } },
                    "gradient": {
                      "colors": [
                        { "light": "#E3F2FD", "dark": "#102A43" },
                        { "light": "#BBDEFB", "dark": "#1C3D5A" }
                      ]
                    }
                  }
                }
              ]
            }
        """.trimIndent()
        val decoded = ScreenJson.decode(json, "themed.json")
        assertEquals(emptyList(), decoded.problems())
        val text = decoded.components.single() as Component.Text
        assertEquals(ThemedColor.of("#112233", "#AABBCC"), text.color)
        assertEquals("#112233" to "#AABBCC", ThemedColor.parse(text.color!!))
        assertNull(ThemedColor.parse("#112233"))
        assertNotNull(ThemedColor.parse(text.modifier.background!!))

        val encoded = ScreenJson.encode(decoded)
        assertTrue("\"light\": \"#112233\"" in encoded, encoded)
        assertTrue("\"dark\": \"#AABBCC\"" in encoded, encoded)
        assertEquals(decoded, ScreenJson.decode(encoded, "themed.json"))
    }

    @Test
    fun `invalid themed color and showIf bounds report clear paths`() {
        val bad = ScreenDefinition(
            id = "bad",
            components = listOf(
                Component.Text(
                    text = "x",
                    color = ThemedColor.of("red", "#000000"),
                    modifier = Modifier(showIf = ShowIf()),
                ),
                Component.Text(
                    text = "y",
                    modifier = Modifier(showIf = ShowIf(windowWidthAtLeast = 800, windowWidthBelow = 600)),
                ),
                Component.Text(
                    text = "z",
                    modifier = Modifier(showIf = ShowIf(apiLevelAtLeast = 0, windowHeightAtLeast = -5)),
                ),
            ),
        )
        val problems = bad.problems()
        assertTrue(problems.any { "components[0].color" in it }, "$problems")
        assertTrue(problems.any { "components[0].modifier.showIf: set at least one condition" in it }, "$problems")
        assertTrue(problems.any { "windowWidthAtLeast (800) must be below windowWidthBelow (600)" in it }, "$problems")
        assertTrue(problems.any { "apiLevelAtLeast: must be 1..100" in it }, "$problems")
        assertTrue(problems.any { "windowHeightAtLeast: must be 1..10000" in it }, "$problems")
    }
}
