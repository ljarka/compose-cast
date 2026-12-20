package io.composecast.server.admin

import io.composecast.protocol.Component
import io.composecast.protocol.ScreenDefinition
import io.composecast.protocol.ScreenJson
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** T-070: per-screen draft undo/redo stack and visual editor undo/redo routes. */
class DraftUndoHistoryTest {
    private val host = AdminTestHost()

    @Test
    fun `stack records snapshots, undoes, redoes, caps size, and clears redo on new edit`() {
        val history = DraftUndoHistory(maxEntriesPerScreen = 2)
        assertFalse(history.canUndo("s"))
        assertFalse(history.canRedo("s"))

        // No-op edits are ignored.
        history.record("s", DraftUndoHistory.Snapshot("v0", "components.0"), "v0")
        assertFalse(history.canUndo("s"))

        history.record("s", DraftUndoHistory.Snapshot("v0", "components.0"), "v1")
        history.record("s", DraftUndoHistory.Snapshot("v1", "components.1"), "v2")
        history.record("s", DraftUndoHistory.Snapshot("v2", "components.2"), "v3") // evicts v0 (cap = 2)

        assertTrue(history.canUndo("s"))
        assertFalse(history.canRedo("s"))

        val u1 = history.undo("s", DraftUndoHistory.Snapshot("v3", "components.2"))
        assertEquals(DraftUndoHistory.Snapshot("v2", "components.2"), u1)
        assertTrue(history.canRedo("s"))

        val u2 = history.undo("s", DraftUndoHistory.Snapshot("v2", "components.2"))
        assertEquals(DraftUndoHistory.Snapshot("v1", "components.1"), u2)
        assertNull(history.undo("s", DraftUndoHistory.Snapshot("v1", "components.1"))) // v0 was evicted

        val r1 = history.redo("s", DraftUndoHistory.Snapshot("v1", "components.1"))
        assertEquals(DraftUndoHistory.Snapshot("v2", "components.2"), r1)

        // A new edit clears the redo stack.
        history.record("s", DraftUndoHistory.Snapshot("v2", "components.2"), "v4")
        assertFalse(history.canRedo("s"))

        history.clear("s")
        assertFalse(history.canUndo("s"))
        assertFalse(history.canRedo("s"))
    }

    @Test
    fun `visual undo and redo restore deleted component, clear draft on live match, and clear on publish`() =
        host.run { client ->
            val live = ScreenJson.encode(
                ScreenDefinition(
                    id = "main",
                    title = "Home",
                    components = listOf(Component.Text("First"), Component.Text("Second")),
                ),
            )
            host.screens.publish("main", live, by = "import")
            val cookie = with(host) { client.loginAs(Role.EDITOR) }

            // Delete the second component.
            val deleted = client.submitForm(
                url = "/admin/apps/default/screens/main/visual/edit?node=components.1",
                formParameters = Parameters.build { append("op", "delete") },
            ) { header(HttpHeaders.Cookie, cookie) }
            assertEquals(HttpStatusCode.SeeOther, deleted.status)
            assertFalse("Second" in host.screens.get("main")!!.draftJson!!)

            // Undo restores "Second", re-selects components.1, and discards the draft since it matches live.
            val undone = client.post("/admin/apps/default/screens/main/visual/undo?node=components.0") {
                header(HttpHeaders.Cookie, cookie)
            }
            assertEquals(HttpStatusCode.SeeOther, undone.status)
            assertContains(undone.headers[HttpHeaders.Location].orEmpty(), "node=components.1&undone")
            assertNull(host.screens.get("main")!!.draftJson)

            // Redo deletes "Second" again as a draft.
            val redone = client.post("/admin/apps/default/screens/main/visual/redo?node=components.1") {
                header(HttpHeaders.Cookie, cookie)
            }
            assertEquals(HttpStatusCode.SeeOther, redone.status)
            assertContains(redone.headers[HttpHeaders.Location].orEmpty(), "redone")
            assertFalse("Second" in host.screens.get("main")!!.draftJson!!)

            // Publishing clears undo/redo history.
            val published = client.submitForm(
                url = "/admin/apps/default/screens/main/publish",
                formParameters = Parameters.build { append("json", host.screens.get("main")!!.draftJson!!) },
            ) { header(HttpHeaders.Cookie, cookie) }
            assertEquals(HttpStatusCode.SeeOther, published.status)

            val page = client.get("/admin/apps/default/screens/main/visual") {
                header(HttpHeaders.Cookie, cookie)
            }.bodyAsText()
            assertContains(
                page,
                """id="visual-undo" class="chip undo-btn" title="Undo (Ctrl+Z / Cmd+Z)" style="margin:0" disabled""",
            )
            assertContains(
                page,
                """id="visual-redo" class="chip undo-btn" title="Redo (Ctrl+Shift+Z / Cmd+Shift+Z)" style="margin:0" disabled""",
            )
        }

    @Test
    fun `autosave returns undo and redo availability headers`() = host.run { client ->
        val live = ScreenJson.encode(
            ScreenDefinition(id = "main", title = "Home", components = listOf(Component.Text("Before"))),
        )
        host.screens.publish("main", live, by = "import")
        val cookie = with(host) { client.loginAs(Role.EDITOR) }

        val response = client.submitForm(
            url = "/admin/apps/default/screens/main/visual?node=components.0",
            formParameters = Parameters.build {
                append("text", "After")
                append("style", "body")
            },
        ) {
            header(HttpHeaders.Cookie, cookie)
            header(HttpHeaders.Accept, ContentType.Application.Json.toString())
        }
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("true", response.headers["X-Composecast-Can-Undo"])
        assertEquals("false", response.headers["X-Composecast-Can-Redo"])
    }
}
