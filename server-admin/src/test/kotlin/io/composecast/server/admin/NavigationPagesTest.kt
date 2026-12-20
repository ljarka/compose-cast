package io.composecast.server.admin

import io.composecast.protocol.ChromeJson
import io.composecast.protocol.NavigationConfig
import io.composecast.protocol.NavigationItem
import io.composecast.server.store.SettingsStore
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
import kotlin.test.assertNull

/** `/admin/apps/default/navigation` (T-086): the app's bottom navigation bar. */
class NavigationPagesTest {
    private val host = AdminTestHost()

    private fun publish(vararg ids: String) = ids.forEach {
        host.screens.publish(it, """{"id":"$it","title":"${it.uppercase()}"}""", by = "test")
    }

    private suspend fun HttpClient.save(cookie: String, vararg fields: Pair<String, String>) =
        submitForm("/admin/apps/default/navigation", parameters { fields.forEach { (k, v) -> append(k, v) } }) {
            header(HttpHeaders.Cookie, cookie)
        }

    @Test
    fun `everyone reads the navigation, viewers cannot change it`() = host.run { client ->
        publish("contacts", "about")
        val viewer = with(host) { client.loginAs(Role.VIEWER) }
        val screens = client.get("/admin/apps/default/screens") { header(HttpHeaders.Cookie, viewer) }.bodyAsText()
        assertContains(screens, """href="/admin/apps/default/navigation"""")
        val page = client.get("/admin/apps/default/navigation") { header(HttpHeaders.Cookie, viewer) }.bodyAsText()
        assertContains(page, "Editors and admins can change the navigation.")
        assertFalse("Save navigation" in page)
        assertContains(page, """<option value="contacts">contacts</option>""")
        assertContains(page, """<option value="person">person</option>""")
        val refused = client.save(viewer, "label0" to "A", "icon0" to "home", "screen0" to "contacts")
        assertEquals(HttpStatusCode.Forbidden, refused.status)
        assertNull(host.settings[SettingsStore.NAVIGATION])
    }

    @Test
    fun `an editor saves tabs, gets every problem and clears the bar`() = host.run { client ->
        publish("contacts", "about")
        val editor = with(host) { client.loginAs(Role.EDITOR) }
        val saved = client.save(
            editor,
            "label0" to "Kontakty", "icon0" to "person", "screen0" to "contacts",
            "label1" to "", "icon1" to "", "screen1" to "",
            "label2" to "O aplikacji", "icon2" to "info", "screen2" to "about",
        )
        assertEquals(HttpStatusCode.SeeOther, saved.status)
        assertEquals("/admin/apps/default/navigation?saved", saved.headers[HttpHeaders.Location])
        val stored = host.publishing.navigation()
        assertEquals(
            listOf(
                NavigationItem("contacts", "Kontakty", "person", "contacts"),
                NavigationItem("about", "O aplikacji", "info", "about"),
            ),
            stored.items,
        )
        val page = client.get("/admin/apps/default/navigation?saved") {
            header(HttpHeaders.Cookie, editor)
        }.bodyAsText()
        assertContains(page, "Saved.")
        assertContains(page, """value="Kontakty"""")

        val half = client.save(editor, "label0" to "Kontakty", "icon0" to "", "screen0" to "contacts")
        assertEquals(HttpStatusCode.UnprocessableEntity, half.status)
        val halfPage = half.bodyAsText()
        assertContains(halfPage, "Tab 1: fill in the label, the icon and the screen")
        val one = client.save(editor, "label0" to "Kontakty", "icon0" to "person", "screen0" to "contacts")
        assertContains(one.bodyAsText(), "items: expected none or 2..5, was 1")
        val unpublished = client.save(
            editor,
            "label0" to "A",
            "icon0" to "home",
            "screen0" to "contacts",
            "label1" to "B",
            "icon1" to "star",
            "screen1" to "draft-only",
        )
        assertEquals(HttpStatusCode.UnprocessableEntity, unpublished.status)
        assertContains(unpublished.bodyAsText(), "unknown screen &#39;draft-only&#39;")
        assertEquals(stored, host.publishing.navigation(), "nothing changed")

        assertEquals(HttpStatusCode.SeeOther, client.save(editor).status)
        assertEquals(NavigationConfig.EMPTY, host.publishing.navigation())
    }

    @Test
    fun `saving keeps an item's id and params when its screen stays`() {
        val current = NavigationConfig(
            listOf(
                NavigationItem("people", "P", "person", "contacts", mapOf("sort" to "name")),
                NavigationItem("b", "B", "info", "about"),
            ),
        )
        val (navigation, problems) = toNavigation(
            listOf(Row("Ludzie", "person", "contacts"), Row("Inne", "star", "contacts"), Row("", "", "")),
            current,
        )
        assertEquals(emptyList(), problems)
        assertEquals(listOf("people", "contacts"), navigation.items.map { it.id })
        assertEquals(mapOf("sort" to "name"), navigation.items[0].params)
        assertEquals(emptyMap(), navigation.items[1].params)
        assertEquals(navigation, ChromeJson.decodeNavigation(ChromeJson.encode(navigation), "round trip"))
    }
}
