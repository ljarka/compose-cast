package io.composecast.server.admin

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FormRowsTest {
    @Test
    fun `row flattens modifier into functional sections and pairs collapsePriority with collapsible`() {
        val rows = formRows(FormSchema.componentFields("row")!!, { null })
        val groups = rows.filter { it["input"] == "group" }.map { it["path"] as String }
        assertEquals(
            listOf(
                "modifier.size",
                "modifier.size.advanced",
                "modifier.padding",
                "modifier.appearance",
                "modifier.interaction",
                "modifier.effects",
                "modifier.visibility",
                "modifier.showIf",
                "modifier.semantics",
            ),
            groups,
        )
        assertFalse(rows.any { it["path"] == "modifier" }, "no outer Modifier accordion")

        val rowStart = rows.indexOfFirst { it["input"] == "row-start" }
        val rowEnd = rows.indexOfFirst { it["input"] == "row-end" }
        assertTrue(rowStart == 0 && rowEnd > rowStart, "layout fields are grouped in a horizontal row")
        val rowPaths = rows.subList(rowStart + 1, rowEnd).map { it["path"] as String }
        assertEquals(
            listOf("horizontalArrangement", "verticalAlignment", "spacing", "modifier.collapsePriority"),
            rowPaths,
        )
        assertEquals("collapsible", rows[rowEnd + 1]["path"])

        val advanced = rows.first { it["path"] == "modifier.size.advanced" }
        assertEquals(true, advanced["sub"])
        assertEquals("grid-2", advanced["grid"])
        assertEquals(false, advanced["open"])
    }

    @Test
    fun `setting an advanced sizing field opens both Size & Constraints and Advanced sizing`() {
        val rows = formRows(
            FormSchema.componentFields("row")!!,
            { path -> if (path == "modifier.minWidth") "120" else null },
        )
        assertEquals(true, rows.first { it["path"] == "modifier.size" }["open"])
        assertEquals(true, rows.first { it["path"] == "modifier.size.advanced" }["open"])
        assertEquals(false, rows.first { it["path"] == "modifier.appearance" }["open"])
    }

    @Test
    fun `non-collapsible component keeps collapsePriority inside Advanced sizing`() {
        val rows = formRows(FormSchema.componentFields("text")!!, { null })
        val advStart = rows.indexOfFirst { it["path"] == "modifier.size.advanced" }
        val priorityIndex = rows.indexOfFirst { it["path"] == "modifier.collapsePriority" }
        assertTrue(priorityIndex > advStart, "collapsePriority belongs in Advanced sizing on non-collapsible nodes")
    }

    @Test
    fun `text keeps text full-width and groups typography fields in a compact row`() {
        val rows = formRows(FormSchema.componentFields("text")!!, { null })
        assertEquals("text", rows[0]["path"])
        assertEquals("row-start", rows[1]["input"])
        val rowEnd = rows.indexOfFirst { it["input"] == "row-end" }
        val compactPaths = rows.subList(2, rowEnd).map { it["path"] as String }
        assertEquals(
            listOf("style", "color", "fontWeight", "fontSize", "textAlign", "maxLines", "overflow"),
            compactPaths,
        )
        assertEquals("marquee", rows[rowEnd + 1]["path"])
    }

    @Test
    fun `a 3D model's rotation has help of its own and its dragging can be switched off (T-105)`() {
        val rows = formRows(FormSchema.componentFields("model3d")!!, { null })
        fun row(path: String) = rows.first { it["path"] == path }
        assertEquals(FIELD_HELP["model3d.rotation"], row("rotation")["help"])
        assertEquals(FIELD_HELP["rotation"], row("modifier.rotation")["help"], "the modifier's stays")
        assertEquals("choice", row("dragToRotate")["input"], "a checkbox could not save false")
        assertEquals(listOf("true", "false"), row("dragToRotate")["options"])
    }

    @Test
    fun `the tilt is among the effects, each field with help of its own (T-107)`() {
        val rows = formRows(FormSchema.componentFields("box")!!, { null })
        val start = rows.indexOfFirst { it["path"] == "modifier.effects" }
        val effects = rows.drop(start + 1).takeWhile { it["input"] != "end" }.associateBy { it["path"] }
        assertEquals("Tilt shift", effects["modifier.tilt.shift"]?.get("label"))
        assertEquals(FIELD_HELP["tilt.shift"], effects["modifier.tilt.shift"]?.get("help"))
        assertEquals(FIELD_HELP["tilt.turn"], effects["modifier.tilt.turn"]?.get("help"))
        assertEquals(FIELD_HELP["rotation"], effects["modifier.rotation"]?.get("help"))
    }

    @Test
    fun `sound and particles are choices next to the haptic, with help (T-108)`() {
        val rows = formRows(FormSchema.componentFields("button")!!, { null }).map { it["path"] }
        val haptic = rows.indexOf("modifier.haptic")
        assertEquals(
            listOf("modifier.haptic", "modifier.sound", "modifier.particles"),
            rows.subList(haptic, haptic + 3),
        )
        assertTrue("sound" in FIELD_HELP && "particles" in FIELD_HELP)
    }
}
