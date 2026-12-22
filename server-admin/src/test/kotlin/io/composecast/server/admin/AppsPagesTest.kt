package io.composecast.server.admin

import io.composecast.server.store.AppSlug
import io.composecast.server.store.ServerSettingsStore
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.parameters
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** T-091: `/admin/apps`, `/admin/apps/{slug}/…` context, per-app roles, and legacy redirects. */
class AppsPagesTest {
    private val host = AdminTestHost()

    private suspend fun HttpClient.form(cookie: String, path: String, vararg fields: Pair<String, String>) =
        submitForm(path, parameters { fields.forEach { (k, v) -> append(k, v) } }) {
            header(HttpHeaders.Cookie, cookie)
        }

    @Test
    fun `admin root opens apps list, admin creates from template, switches default and deletes last app`() =
        host.run { client ->
            val admin = with(host) { client.loginAs(Role.ADMIN) }

            val root = client.get("/admin") { header(HttpHeaders.Cookie, admin) }
            assertEquals(HttpStatusCode.SeeOther, root.status)
            assertEquals("/admin/apps", root.headers[HttpHeaders.Location])

            val listPage = client.get("/admin/apps") { header(HttpHeaders.Cookie, admin) }.bodyAsText()
            assertContains(listPage, "/admin/apps/default/screens")

            // Invalid/reserved slug rejected.
            assertEquals(
                HttpStatusCode.UnprocessableEntity,
                client.form(admin, "/admin/apps", "slug" to "admin", "name" to "Bad").status,
            )

            // Create from bundled template -> redirects to its screens list with template drafts.
            val created = client.form(
                admin,
                "/admin/apps",
                "slug" to "allegro",
                "name" to "Allegro",
                "template" to "news",
            )
            assertEquals(HttpStatusCode.SeeOther, created.status)
            assertEquals("/admin/apps/allegro/screens", created.headers[HttpHeaders.Location])
            assertEquals("Allegro", host.apps.get("allegro")?.name)
            assertTrue(host.screens.forApp("allegro").list().isNotEmpty(), "template screens added as drafts")
            // With several apps, the list warns that the default app is also served at the root URL.
            val twoApps = client.get("/admin/apps") { header(HttpHeaders.Cookie, admin) }.bodyAsText()
            assertContains(twoApps, "id=\"default-app-note\"")

            // Delete requires matching slug confirmation and refuses default while other apps exist.
            assertEquals(
                HttpStatusCode.UnprocessableEntity,
                client.form(admin, "/admin/apps/allegro/delete", "confirm" to "wrong").status,
            )
            assertEquals(
                HttpStatusCode.UnprocessableEntity,
                client.form(admin, "/admin/apps/default/delete", "confirm" to "default").status,
            )

            // Make allegro default, delete default, then delete allegro (last remaining app -> 0 apps).
            assertEquals(HttpStatusCode.SeeOther, client.form(admin, "/admin/apps/allegro/default").status)
            assertEquals("allegro", host.apps.default()?.slug)

            assertEquals(
                HttpStatusCode.SeeOther,
                client.form(admin, "/admin/apps/default/delete", "confirm" to "default").status,
            )
            assertNull(host.apps.get("default"))
            assertTrue("default" in host.deletedApps)

            assertEquals(
                HttpStatusCode.SeeOther,
                client.form(admin, "/admin/apps/allegro/delete", "confirm" to "allegro").status,
            )
            assertTrue(host.apps.list().isEmpty())
            assertEquals(
                "/admin/apps",
                client.get("/admin/screens") { header(HttpHeaders.Cookie, admin) }.headers[HttpHeaders.Location],
                "legacy redirect falls back to /admin/apps when 0 apps exist",
            )
        }

    @Test
    fun `a legacy global editor without app memberships edits nothing, server lessons included`() = host.run { client ->
        host.auth.createUser("legacy@example.com", host.password, Role.EDITOR)
        val cookie = client.login("legacy@example.com", host.password).sessionCookie()

        val lesson = client.form(cookie, "/admin/agents/lessons/1/approve")
        val screen = client.form(cookie, "/admin/apps/default/screens", "id" to "x")

        assertEquals(HttpStatusCode.Forbidden, lesson.status)
        assertEquals(HttpStatusCode.Forbidden, screen.status)
    }

    @Test
    fun `editor of app A views app B read-only, gets 403 on edits to B, and edits app A`() = host.run { client ->
        host.apps.create("allegro", "Allegro")
        host.apps.create("inpost", "InPost")
        val alice = host.auth.createUser("alice@example.com", host.password, Role.VIEWER)
        host.apps.setMember("allegro", alice.id, Role.EDITOR.id)
        val cookie = client.login("alice@example.com", host.password).sessionCookie()

        // Alice sees both apps on /admin/apps (editor on allegro, viewer on inpost).
        val appsHtml = client.get("/admin/apps") { header(HttpHeaders.Cookie, cookie) }.bodyAsText()
        assertContains(appsHtml, "Allegro")
        assertContains(appsHtml, "InPost")

        // Can create a screen in allegro.
        val createdInA = client.form(cookie, "/admin/apps/allegro/screens", "id" to "home", "title" to "Home")
        assertEquals(HttpStatusCode.SeeOther, createdInA.status)
        assertNotNull(host.screens.forApp("allegro").get("home"))

        // Can view inpost read-only, but mutating inpost returns 403.
        val inpostPage = client.get("/admin/apps/inpost/screens") { header(HttpHeaders.Cookie, cookie) }
        assertEquals(HttpStatusCode.OK, inpostPage.status)
        assertFalse("""action="/admin/apps/inpost/screens"""" in inpostPage.bodyAsText())
        assertEquals(
            HttpStatusCode.Forbidden,
            client.form(cookie, "/admin/apps/inpost/screens", "id" to "home", "title" to "Nope").status,
        )
        assertNull(host.screens.forApp("inpost").get("home"))
        assertEquals(
            HttpStatusCode.NotFound,
            client.get("/admin/apps/missing/screens") {
                header(HttpHeaders.Cookie, cookie)
            }.status,
        )
    }

    @Test
    fun `app admin can manage team access on their app but cannot create apps or manage server users`() =
        host.run { client ->
            host.apps.create("allegro", "Allegro")
            val appAdmin = host.auth.createUser("lead@example.com", host.password, Role.VIEWER)
            val bob = host.auth.createUser("bob@example.com", host.password, Role.VIEWER)
            host.apps.setMember("allegro", appAdmin.id, Role.ADMIN.id)
            val cookie = client.login("lead@example.com", host.password).sessionCookie()

            // Cannot access /admin/users or create an app.
            assertEquals(
                HttpStatusCode.Forbidden,
                client.get("/admin/users") {
                    header(HttpHeaders.Cookie, cookie)
                }.status,
            )
            assertEquals(
                HttpStatusCode.Forbidden,
                client.form(cookie, "/admin/apps", "slug" to "other", "name" to "Other").status,
            )

            // Can grant and revoke editor access on allegro.
            val granted = client.form(
                cookie,
                "/admin/apps/allegro/members",
                "userId" to bob.id.toString(),
                "role" to "editor",
            )
            assertEquals(HttpStatusCode.SeeOther, granted.status)
            assertEquals("editor", host.apps.roleFor(bob.id, "allegro"))

            val revoked = client.form(cookie, "/admin/apps/allegro/members/${bob.id}/remove")
            assertEquals(HttpStatusCode.SeeOther, revoked.status)
            assertNull(host.apps.roleFor(bob.id, "allegro"))
        }

    @Test
    fun `legacy URLs redirect to the default app and undo history is isolated per app`() = host.run { client ->
        val admin = with(host) { client.loginAs(Role.ADMIN) }
        for ((old, expected) in listOf(
            "/admin/screens" to "/admin/apps/${AppSlug.DEFAULT}/screens",
            "/admin/screens/main?saved" to "/admin/apps/${AppSlug.DEFAULT}/screens/main?saved=",
            "/admin/settings" to "/admin/apps/${AppSlug.DEFAULT}/settings",
            "/admin/apps/${AppSlug.DEFAULT}/agents" to "/admin/agents",
            "/admin/navigation" to "/admin/apps/${AppSlug.DEFAULT}/navigation",
            "/admin/templates" to "/admin/apps/${AppSlug.DEFAULT}/templates",
        )) {
            val res = client.get(old) { header(HttpHeaders.Cookie, admin) }
            assertEquals(HttpStatusCode.SeeOther, res.status, old)
            assertTrue(
                res.headers[HttpHeaders.Location]!!.startsWith(expected.substringBefore('?')),
                "$old -> ${res.headers[HttpHeaders.Location]}",
            )
        }

        // DraftUndoHistory is isolated per (appId, screenId).
        val history = DraftUndoHistory()
        history.record("main", DraftUndoHistory.Snapshot("a0"), "a1", appId = "allegro")
        history.record("main", DraftUndoHistory.Snapshot("b0"), "b1", appId = "inpost")
        assertEquals("a0", history.undo("main", DraftUndoHistory.Snapshot("a1"), appId = "allegro")?.json)
        assertEquals("b0", history.undo("main", DraftUndoHistory.Snapshot("b1"), appId = "inpost")?.json)
        assertFalse(history.canUndo("main", appId = "allegro"))
    }

    @Test
    fun `a server admin creates, switches and removes a live link, others cannot`() = host.run { client ->
        val admin = with(host) { client.loginAs(Role.ADMIN) }
        val editor = with(host) { client.loginAs(Role.EDITOR) }
        host.apps.create("xtb", "XTB")
        host.screens.forApp("xtb").publish("offers", """{"id":"offers","title":"Offers"}""", "a")

        assertEquals(
            HttpStatusCode.SeeOther,
            client.form(admin, "/admin/live-links", "alias" to "live", "app" to "default", "screen" to "").status,
        )
        assertEquals(1, host.aliasChanges)
        client.form(admin, "/admin/live-links", "alias" to "live", "app" to "xtb", "screen" to "offers")
        assertEquals("xtb" to "offers", host.apps.alias("live")?.let { it.app to it.screen })
        assertContains(client.get("/admin/apps") { header(HttpHeaders.Cookie, admin) }.bodyAsText(), "/live/connect")

        // A draft or unknown screen, an app's slug, and other roles are refused.
        listOf(Triple("live", "xtb", "missing"), Triple("xtb", "default", ""), Triple("live", "nope", "")).forEach {
            val refused = client.form(
                admin,
                "/admin/live-links",
                "alias" to it.first,
                "app" to it.second,
                "screen" to it.third,
            )
            assertEquals(HttpStatusCode.UnprocessableEntity, refused.status, "$it")
        }
        assertEquals(
            HttpStatusCode.Forbidden,
            client.form(editor, "/admin/live-links", "alias" to "live", "app" to "default").status,
        )
        assertEquals(HttpStatusCode.Forbidden, client.form(editor, "/admin/live-links/live/delete").status)

        // The linked app cannot be deleted, and the link's name is taken.
        assertEquals(
            HttpStatusCode.UnprocessableEntity,
            client.form(admin, "/admin/apps/xtb/delete", "confirm" to "xtb").status,
        )
        assertEquals(
            HttpStatusCode.UnprocessableEntity,
            client.form(admin, "/admin/apps", "slug" to "live", "name" to "Live").status,
        )

        assertEquals(HttpStatusCode.SeeOther, client.form(admin, "/admin/live-links/live/delete").status)
        assertNull(host.apps.alias("live"))
        assertEquals(3, host.aliasChanges)
    }

    @Test
    fun `a server admin sets, changes and removes the play password, others cannot`() = host.run { client ->
        val admin = with(host) { client.loginAs(Role.ADMIN) }
        val editor = with(host) { client.loginAs(Role.EDITOR) }
        val path = "/admin/live-links/password"
        fun hash() = host.serverSettings[ServerSettingsStore.SERVER_PASSWORD_HASH]

        assertEquals(HttpStatusCode.Forbidden, client.form(editor, path, "password" to "correct horse").status)
        assertEquals(HttpStatusCode.UnprocessableEntity, client.form(admin, path, "password" to "short").status)
        assertNull(hash())

        assertEquals(HttpStatusCode.SeeOther, client.form(admin, path, "password" to "correct horse").status)
        assertFalse("correct horse" in hash().orEmpty())
        val page = client.get("/admin/apps") { header(HttpHeaders.Cookie, admin) }.bodyAsText()
        assertContains(page, "play-password-remove")
        assertFalse("correct horse" in page || hash().orEmpty() in page)

        assertEquals(HttpStatusCode.SeeOther, client.form(admin, path).status)
        assertNull(hash())
    }
}
