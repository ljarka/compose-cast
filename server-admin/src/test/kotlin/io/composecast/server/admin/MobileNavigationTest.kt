package io.composecast.server.admin

import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** T-082: the AI knows the app's screens, asks for a navigate target, and may create an empty one. */
internal class MobileNavigationTest : MobileChatTestBase() {
    private fun button(target: String, newScreens: String = "") =
        "Done.\n```json\n{\"title\":\"Events\",$newScreens\"components\":[{\"type\":\"button\",\"label\":\"More\"," +
            "\"action\":{\"type\":\"navigate\",\"screen\":\"$target\"}}]}\n```"

    private fun componentsOf(state: JsonObject, type: String) = state["turns"]!!.jsonArray.last().jsonObject["a2ui"]!!
        .jsonArray.mapNotNull { it.jsonObject["updateComponents"]?.jsonObject?.get("components")?.jsonArray }
        .flatten().map { it.jsonObject }.filter { it["component"]!!.jsonPrimitive.content == type }

    @Test
    fun `asked for a target, the user picks a new empty screen, which undo removes again`() {
        configureAi()
        seedScreen()
        seedScreen("home", "Home")
        replies +=
            "Which screen?\n```json\n{\"questions\":[{\"id\":\"target\",\"label\":\"Which screen should it open?\"," +
            "\"options\":[\"home\",\"$NEW_SCREEN_OPTION\"]},{\"id\":\"new_screen\",\"label\":\"Name of the new screen\",\"kind\":\"text\"}]}\n```"
        replies += button("offers", "\"newScreens\":[{\"id\":\"offers\",\"title\":\"Offers\"}],")
        host.run(aiClient = ai) { client ->
            val token = client.signIn()
            val asked = json(client.chat(token, "Tapping the card opens another screen").bodyAsText())
            assertContains(sentToModel[0], "- home (\\\"Home\\\")", message = "the model knows the other screens")
            val picker = componentsOf(asked, "ChoicePicker").single()
            assertEquals(
                listOf("home", NEW_SCREEN_OPTION),
                picker["options"]!!.jsonArray.map { it.jsonObject["value"]!!.jsonPrimitive.content },
            )

            val done = client.chat(
                token,
                "Which screen should it open?: $NEW_SCREEN_OPTION\nName of the new screen: Offers",
            )
            assertEquals(HttpStatusCode.OK, done.status, done.bodyAsText())
            val created = assertNotNull(host.screens.get("offers"))
            assertNull(created.liveJson)
            assertEquals("Offers", io.composecast.protocol.ScreenJson.check(created.draftJson!!).screen!!.title)
            assertEquals(
                setOf("offers"),
                navigateTargets(
                    kotlinx.serialization.json.Json.parseToJsonElement(host.screens.get("events")!!.draftJson!!),
                ),
            )
            val note = json(done.bodyAsText())["turns"]!!.jsonArray.last().jsonObject
            assertEquals("event", note["role"]!!.jsonPrimitive.content)
            assertContains(note["text"]!!.jsonPrimitive.content, "Created the empty screen “offers”")

            val undone = client.call(HttpMethod.Post, "/screens/events/undo", token)
            assertEquals(HttpStatusCode.OK, undone.status, undone.bodyAsText())
            assertNull(host.screens.get("offers"), "the untouched empty screen goes with the undo")
            val after = json(undone.bodyAsText())["turns"]!!.jsonArray.last().jsonObject
            assertContains(after["text"]!!.jsonPrimitive.content, "was removed")
        }
    }

    @Test
    fun `a link to a screen that does not exist and is not declared is refused`() {
        configureAi()
        seedScreen()
        replies += button("ghost")
        host.run(aiClient = ai) { client ->
            val token = client.signIn()
            val state = json(client.chat(token, "link it").bodyAsText())
            val problems = state["turns"]!!.jsonArray.last().jsonObject["problems"]!!.jsonArray
            assertTrue(problems.any { "'ghost'" in it.jsonPrimitive.content }, problems.toString())
            assertNull(host.screens.get("ghost"))
        }
    }
}
