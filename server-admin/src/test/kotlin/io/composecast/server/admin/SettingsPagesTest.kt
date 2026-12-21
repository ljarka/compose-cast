package io.composecast.server.admin

import io.composecast.protocol.BrandConfig
import io.composecast.server.store.SettingsStore
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.formData
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.forms.submitFormWithBinaryData
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.parameters
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** T-007 A5: app settings and brand colors (no logo, ADR 0045). */
class SettingsPagesTest {
    private val host = AdminTestHost()
    private val settings = host.settings

    private val valid = mapOf(
        "name" to "Acme",
        "applicationId" to "com.acme.app",
        "serverUrl" to "https://app.acme.com/",
        "primaryColor" to "#112233",
        "secondaryColor" to "#445566",
        "backgroundColor" to "#FFFFFF",
        "surfaceColor" to "",
        "textColor" to "#FF101010",
        "outlineColor" to "",
    )

    private suspend fun HttpClient.save(cookie: String, fields: Map<String, String>) = submitFormWithBinaryData(
        "/admin/apps/default/settings",
        formData { fields.forEach { (k, v) -> append(k, v) } },
    ) { header(HttpHeaders.Cookie, cookie) }

    private fun brand() = Json.decodeFromString(BrandConfig.serializer(), settings[SettingsStore.BRAND]!!)

    @Test
    fun `an admin saves the brand and the app settings`() = host.run { client ->
        val cookie = with(host) { client.loginAs(Role.ADMIN) }
        val saved = client.save(cookie, valid)
        assertEquals(HttpStatusCode.SeeOther, saved.status)
        assertEquals("/admin/apps/default/settings?saved", saved.headers[HttpHeaders.Location])

        assertEquals(BrandConfig("Acme", "#112233", "#445566", "#FFFFFF", textColor = "#FF101010"), brand())
        assertEquals("Acme", host.apps.default()?.name)
        assertEquals("com.acme.app", settings[AppKeys.APPLICATION_ID])
        assertEquals("https://app.acme.com", settings[AppKeys.SERVER_URL], "trailing slash dropped")

        val page = client.get("/admin/apps/default/settings?saved") { header(HttpHeaders.Cookie, cookie) }.bodyAsText()
        assertContains(page, "Saved.")
        assertContains(page, "value=\"#FF101010\"")
        assertFalse("name=\"logo\"" in page, "no logo upload: developers set the icon in their app")
        assertEquals(
            HttpStatusCode.NotFound,
            client.get("/admin/apps/default/settings/logo") { header(HttpHeaders.Cookie, cookie) }.status,
        )
    }

    @Test
    fun `invalid values are rejected with the field named and nothing is saved`() = host.run { client ->
        val cookie = with(host) { client.loginAs(Role.ADMIN) }
        val response = client.save(
            cookie,
            valid +
                mapOf(
                    "primaryColor" to "red",
                    "outlineColor" to "#12",
                    "applicationId" to "acme",
                    "serverUrl" to "ftp://x",
                ),
        )
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        val body = response.bodyAsText()
        listOf(
            "primaryColor: expected #RRGGBB",
            "outlineColor:",
            "applicationId:",
            "serverUrl:",
        ).forEach {
            assertContains(body, it)
        }
        assertContains(body, "value=\"red\"", message = "the entered values stay in the form")
        assertNull(settings[SettingsStore.BRAND])
        assertNull(settings[AppKeys.APPLICATION_ID])
    }

    @Test
    fun `an admin sets the event webhook, others never see it`() = host.run { client ->
        val admin = with(host) { client.loginAs(Role.ADMIN) }
        val header = "Authorization: Bearer {{secret.HOOK}}"
        val hook = mapOf("webhookUrl" to "https://api.acme.com/events?token=t0ken", "webhookHeader" to header)
        assertEquals(HttpStatusCode.SeeOther, client.save(admin, valid + hook).status)
        assertEquals("https://api.acme.com/events?token=t0ken", settings[SettingsStore.EVENT_WEBHOOK_URL])
        assertEquals(header, settings[SettingsStore.EVENT_WEBHOOK_HEADER])

        listOf("webhookUrl" to "ftp://x", "webhookHeader" to "no colon", "webhookHeader" to "Host: x").forEach {
            val refused = client.save(admin, valid + hook + it)
            assertEquals(HttpStatusCode.UnprocessableEntity, refused.status, "$it")
            assertContains(refused.bodyAsText(), "${it.first}:")
        }

        val editor = with(host) { client.loginAs(Role.EDITOR) }
        val page = client.get("/admin/apps/default/settings") { header(HttpHeaders.Cookie, editor) }.bodyAsText()
        assertFalse("t0ken" in page)
    }

    @Test
    fun `a failed rebuild changes nothing`() = host.run { client ->
        val cookie = with(host) { client.loginAs(Role.ADMIN) }
        host.failWith = "screen 'main': something"
        val response = client.save(cookie, valid)
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertContains(response.bodyAsText(), "Not saved, nothing changed")
        assertEquals("App", host.apps.default()?.name)
    }

    @Test
    fun `only admins change settings, everyone logged in can read them`() = host.run { client ->
        val editor = with(host) { client.loginAs(Role.EDITOR) }
        assertEquals(HttpStatusCode.Forbidden, client.save(editor, valid).status)
        val page = client.get("/admin/apps/default/settings") { header(HttpHeaders.Cookie, editor) }.bodyAsText()
        assertContains(page, "Only admins can change settings.")
        assertContains(page, "#6200EE", message = "defaults without an imported brand")
        assertFalse("Save settings" in page)
        assertNull(settings[SettingsStore.BRAND])
    }

    @Test
    fun `debug mode toggle shows and hides AI reference ID buttons across admin pages`() = host.run { client ->
        val cookie = with(host) { client.loginAs(Role.ADMIN) }

        val offSettings = client.get("/admin/apps/default/settings") { header(HttpHeaders.Cookie, cookie) }.bodyAsText()
        assertFalse("data-ui-id=" in offSettings, "debug buttons hidden by default")
        val offScreens = client.get("/admin/apps/default/screens") { header(HttpHeaders.Cookie, cookie) }.bodyAsText()
        assertFalse("data-ui-id=" in offScreens)

        val enabled = client.submitForm(
            "/admin/server/debug",
            parameters { append("debugMode", "on") },
        ) { header(HttpHeaders.Cookie, cookie) }
        assertEquals(HttpStatusCode.SeeOther, enabled.status)
        assertEquals("true", host.serverSettings[AppKeys.DEBUG_MODE])

        val onSettings = client.get("/admin/apps/default/settings") { header(HttpHeaders.Cookie, cookie) }.bodyAsText()
        assertContains(onSettings, """data-ui-id="admin:settings.header"""")
        val onServer = client.get("/admin/server") { header(HttpHeaders.Cookie, cookie) }.bodyAsText()
        assertContains(onServer, """data-ui-id="admin:server.developer"""")
        val onScreens = client.get("/admin/apps/default/screens") { header(HttpHeaders.Cookie, cookie) }.bodyAsText()
        assertContains(onScreens, """data-ui-id="admin:screens.header"""")
        assertContains(onScreens, """data-ui-id="admin:screens.new"""")

        val disabled = client.submitForm("/admin/server/debug", parameters {}) {
            header(HttpHeaders.Cookie, cookie)
        }
        assertEquals(HttpStatusCode.SeeOther, disabled.status)
        assertEquals("", host.serverSettings[AppKeys.DEBUG_MODE])
        val offAgain = client.get("/admin/apps/default/screens") { header(HttpHeaders.Cookie, cookie) }.bodyAsText()
        assertFalse("data-ui-id=" in offAgain)
    }

    @Test
    fun `saving settings keeps the AI providers, which live on the Agents page`() = host.run { client ->
        host.serverSettings[AppKeys.AI_PROVIDER] = "ollama"
        host.serverSettings[AppKeys.AI_MODEL] = "gemma3"
        host.serverSettings[AppKeys.AI_API_KEY] = "sk-keep"
        val cookie = with(host) { client.loginAs(Role.ADMIN) }
        assertEquals(HttpStatusCode.SeeOther, client.save(cookie, valid).status)
        assertEquals("ollama", host.serverSettings[AppKeys.AI_PROVIDER])
        assertEquals("gemma3", host.serverSettings[AppKeys.AI_MODEL])
        assertEquals("sk-keep", host.serverSettings[AppKeys.AI_API_KEY])
        val page = client.get("/admin/apps/default/settings") { header(HttpHeaders.Cookie, cookie) }.bodyAsText()
        assertFalse("aiProvider" in page, "no AI fields in Settings")
        assertContains(page, """href="/admin/server"""")
    }
}
