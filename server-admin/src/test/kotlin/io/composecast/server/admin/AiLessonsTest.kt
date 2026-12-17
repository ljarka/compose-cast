package io.composecast.server.admin

import io.composecast.server.store.AiLessonStore
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** T-080: error signatures from the validator's messages (the real ones seen on 2026-12-16). */
class AiLessonsTest {
    private val screen = Json.parseToJsonElement(
        """
        {"title":"T","components":[{"type":"column","children":[
          {"type":"progress","value":68},
          {"type":"custom","component":"status-tag","args":{"bg":"{{brand.primaryColor}}"}},
          {"type":"row","children":[{"type":"switch","label":"x","action":{"type":"track"}}]},
          {"type":"text","text":"a","modifier":{"scroll":true}}
        ]}]}
        """.trimIndent(),
    ).jsonObject

    @Test
    fun `signatures name the component type and field of every kind of problem`() {
        val problems = listOf(
            "Unexpected JSON token at offset 1596: Expected quotation mark '\"', but had '6' instead " +
                "at path: \$.components[0].children[0].value\nJSON input: …",
            "components[0].children[1].args.bg: {{brand.primaryColor}}: unknown 'brand' (available here: params)",
            "Unexpected JSON token at offset 1286: Encountered an unknown key 'action' at path: " +
                "\$.components[0].children[2].children[0]\nUse 'ignoreUnknownKeys = true'…",
            "Expected string at path: \$.components[0].children[3].modifier.scroll",
            "AI response must contain a JSON object with a string title and a components array.",
            "Unexpected JSON token at offset 2: Expected quotation mark at path: \$.components[0].children[0].value",
        )
        assertEquals(
            listOf("progress.value", "custom.args", "switch.action", "text.modifier.scroll"),
            problemSignatures(problems, screen).map { it.toString() },
        )
        assertEquals(emptyList(), problemSignatures(problems, null))
    }

    @Test
    fun `the prompt section lists approved lessons and a component type is found anywhere`() {
        assertEquals("", lessonsPromptSection(emptyList()))
        val lesson = AiLessonStore.Lesson(
            1, "progress.value", "progress: write value as a string", null, "p", "approved", "s", 1, 1,
            1, 0, 0, Instant.EPOCH, null, null,
        )
        assertTrue("- progress: write value as a string" in lessonsPromptSection(listOf(lesson)))
        assertTrue(usesComponentType(screen["components"], "switch"))
        assertTrue(!usesComponentType(screen["components"], "gauge"))
    }
}
