package io.composecast.server.admin

import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.parameters
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** `/admin/agents`: the AI providers, the AI lessons (T-080) and agent tokens (T-084) in one place. */
class AgentsPagesTest {
    private val host = AdminTestHost()
    private val settings = host.serverSettings

    private suspend fun HttpClient.saveAi(cookie: String, vararg fields: Pair<String, String>) =
        submitForm("/admin/agents/ai", parameters { fields.forEach { (k, v) -> append(k, v) } }) {
            header(HttpHeaders.Cookie, cookie)
        }

    @Test
    fun `everyone sees Agents in the menu, only admins change the AI providers`() = host.run { client ->
        val viewer = with(host) { client.loginAs(Role.VIEWER) }
        val editor = with(host) { client.loginAs(Role.EDITOR) }
        val apps = client.get("/admin/apps") { header(HttpHeaders.Cookie, viewer) }.bodyAsText()
        assertContains(apps, """href="/admin/agents"""")
        assertContains(apps, """href="/admin/server"""")
        // Inside an app the menu holds only that app's pages.
        val screens = client.get("/admin/apps/default/screens") { header(HttpHeaders.Cookie, viewer) }.bodyAsText()
        assertFalse("""href="/admin/agents"""" in screens)
        assertFalse("""href="/admin/server"""" in screens)
        val agentsPage = client.get("/admin/agents") { header(HttpHeaders.Cookie, viewer) }.bodyAsText()
        assertContains(agentsPage, "Only server admins can change the AI providers.")
        assertFalse("Save AI settings" in agentsPage)
        // The AI providers and lessons moved to Agents (owner 2026-12-20): Server keeps debug mode only.
        val serverPage = client.get("/admin/server") { header(HttpHeaders.Cookie, viewer) }.bodyAsText()
        assertFalse("id=\"ai\"" in serverPage)
        assertFalse("id=\"lessons\"" in serverPage)
        assertContains(agentsPage, "Editors and admins can create agent tokens.")
        assertEquals(
            HttpStatusCode.Forbidden,
            client.saveAi(editor, "aiProvider" to "ollama", "aiBaseUrl" to "http://x:11434", "aiModel" to "m").status,
        )
        assertNull(settings[AppKeys.AI_PROVIDER])

        val old = client.get("/admin/tokens") { header(HttpHeaders.Cookie, editor) }
        assertEquals(HttpStatusCode.SeeOther, old.status, "the v0.18.0 address still leads there")
        assertEquals("/admin/agents#tokens", old.headers[HttpHeaders.Location])
    }

    @Test
    fun `an admin saves both providers, keeps or clears the keys, and gets every problem`() = host.run { client ->
        val admin = with(host) { client.loginAs(Role.ADMIN) }
        val saved = client.saveAi(
            admin,
            "aiProvider" to "openai",
            "aiBaseUrl" to "https://api.openai.com/v1/",
            "aiModel" to "gpt-4o",
            "aiApiKey" to "sk-chat",
            "aiImageProvider" to "openai",
            "aiImageBaseUrl" to "https://openrouter.ai/api/v1",
            "aiImageModel" to "gpt-image-1",
            "aiImageApiKey" to "sk-image",
        )
        assertEquals(HttpStatusCode.SeeOther, saved.status)
        assertEquals("/admin/agents?saved#ai", saved.headers[HttpHeaders.Location])
        assertEquals("openai", settings[AppKeys.AI_PROVIDER])
        assertEquals("https://api.openai.com/v1", settings[AppKeys.AI_BASE_URL], "trailing slash dropped")
        assertEquals("sk-chat", settings[AppKeys.AI_API_KEY])
        assertEquals("gpt-image-1", settings[AppKeys.AI_IMAGE_MODEL])
        assertEquals("sk-image", settings[AppKeys.AI_IMAGE_API_KEY])
        val page = client.get("/admin/agents?saved") { header(HttpHeaders.Cookie, admin) }.bodyAsText()
        assertContains(page, "AI settings saved.")
        assertFalse("sk-chat" in page || "sk-image" in page, "keys are never shown")

        // An empty key field keeps the saved key; the checkbox clears it.
        client.saveAi(
            admin,
            "aiProvider" to "openai",
            "aiBaseUrl" to "https://api.openai.com/v1",
            "aiModel" to "gpt-4o",
            "clearAiImageApiKey" to "on",
        )
        assertEquals("sk-chat", settings[AppKeys.AI_API_KEY])
        assertEquals("", settings[AppKeys.AI_IMAGE_API_KEY])
        assertEquals("", settings[AppKeys.AI_IMAGE_PROVIDER], "image generation turned off")

        val bad = client.saveAi(
            admin,
            "aiProvider" to "skynet",
            "aiBaseUrl" to "ftp://x",
            "aiImageProvider" to "openai",
        )
        assertEquals(HttpStatusCode.UnprocessableEntity, bad.status)
        val body = bad.bodyAsText()
        listOf(
            "aiProvider: expected",
            "aiBaseUrl: must start with https://",
            "aiImageBaseUrl: required",
            "aiImageModel: required",
        )
            .forEach { assertContains(body, it) }
        assertEquals("openai", settings[AppKeys.AI_PROVIDER], "nothing saved")
    }

    @Test
    fun `AI lessons are listed with their counters, editors approve and delete them, viewers cannot`() =
        host.run { client ->
            val pending = host.lessons.add(
                "gauge.value",
                "gauge: quote the value",
                "Accept numbers",
                "boom",
                "events",
                2,
                1,
                20,
            )
            val used = host.lessons.add("switch.action", "switch: no action field", null, "boom", "events", 4, 1, 20)
            host.lessons.approve(used.id, MAX_AI_LESSONS)
            host.lessons.recordUse(used.id, repeated = false)
            host.lessons.recordUse(used.id, repeated = true)

            val viewer = with(host) { client.loginAs(Role.VIEWER) }
            val viewed = client.get("/admin/agents") { header(HttpHeaders.Cookie, viewer) }.bodyAsText()
            assertContains(viewed, "gauge: quote the value")
            assertContains(viewed, "Protocol idea: Accept numbers")
            assertContains(viewed, "2× used · 1× repeated")
            assertFalse("/lessons/${pending.id}/approve" in viewed, "viewers get no buttons")
            assertEquals(
                HttpStatusCode.Forbidden,
                client.post("/admin/agents/lessons/${pending.id}/approve") {
                    header(HttpHeaders.Cookie, viewer)
                }.status,
            )

            val editor = with(host) { client.loginAs(Role.EDITOR) }
            val approve = client.post("/admin/agents/lessons/${pending.id}/approve") {
                header(HttpHeaders.Cookie, editor)
            }
            assertEquals(HttpStatusCode.SeeOther, approve.status)
            assertEquals("/admin/agents#lessons", approve.headers[HttpHeaders.Location])
            assertTrue(host.lessons.get(pending.id)!!.approved)
            client.post("/admin/agents/lessons/${used.id}/delete") { header(HttpHeaders.Cookie, editor) }
            assertNull(host.lessons.get(used.id))
            assertEquals(
                HttpStatusCode.NotFound,
                client.post("/admin/agents/lessons/999/delete") { header(HttpHeaders.Cookie, editor) }.status,
            )
        }
}
