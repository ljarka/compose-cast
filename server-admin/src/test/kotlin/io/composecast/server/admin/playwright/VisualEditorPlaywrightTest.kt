package io.composecast.server.admin.playwright

import com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat
import io.composecast.server.admin.Role
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Browser E2E tests for screen editing: visual editor properties & structure, JSON validation,
 * revision history/rollback, and viewer read-only permissions.
 */
class VisualEditorPlaywrightTest {
    @Test
    fun `visual editor edits component text and saves draft`() {
        AdminPlaywrightHarness().use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)

                page.navigate("/admin/screens")
                page.fill("#id", "profile")
                page.fill("#title", "Profile")
                page.click("form[action='/admin/screens'] button[type=submit]")
                page.waitForURL("**/admin/screens/profile**")

                page.navigate("/admin/screens/profile/visual")
                page.selectOption("select[name='type']", "text")
                page.click("button[name='op'][value='add-end']")
                page.waitForLoadState()

                // The newly added text node is selected; edit its text field and save.
                val textInput = page.locator("#f-text").first()
                assertThat(textInput).isVisible()
                textInput.fill("Hello from Playwright")
                page.waitForResponse(
                    { it.url().contains("/admin/screens/profile/visual") && it.request().method() == "POST" },
                ) {
                    page.click("button[type=submit]:has-text('Save draft')")
                }

                val draft = assertNotNull(env.host.screens.get("profile")?.draftJson)
                assertTrue(draft.contains("Hello from Playwright"), "Saved draft should contain updated text")
            }
        }
    }

    @Test
    fun `json editor rejects invalid json then publishes and rolls back`() {
        AdminPlaywrightHarness().use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)

                page.navigate("/admin/screens")
                page.fill("#id", "feed")
                page.fill("#title", "Feed v1")
                page.click("form[action='/admin/screens'] button[type=submit]")
                page.waitForURL("**/admin/screens/feed**")

                // Publish v1.
                page.navigate("/admin/screens/feed")
                page.click("button[formaction='/admin/screens/feed/publish']")
                page.waitForLoadState()
                val v1Json = assertNotNull(env.host.screens.live()["feed"])

                // Submitting broken JSON shows problems and does not overwrite live.
                page.fill("#json", "{ not valid json")
                page.click("form[action='/admin/screens/feed'] button[type=submit]:has-text('Save draft')")
                page.waitForLoadState()
                assertTrue(page.locator("#problems").innerText().isNotBlank(), "Invalid JSON should display problems")
                assertEquals(v1Json, env.host.screens.live()["feed"])

                // Publish v2 with updated title.
                val v2Json = v1Json.replace("Feed v1", "Feed v2")
                page.fill("#json", v2Json)
                page.click("button[formaction='/admin/screens/feed/publish']")
                page.waitForLoadState()
                assertTrue(env.host.screens.live()["feed"]!!.contains("Feed v2"))

                // Roll back to v1 via the history table button.
                page.locator("form[action='/admin/screens/feed/rollback'] button[type=submit]").last().click()
                page.waitForLoadState()
                assertTrue(env.host.screens.live()["feed"]!!.contains("Feed v1"))
            }
        }
    }

    @Test
    fun `viewer role sees screens read only without edit or users controls`() {
        AdminPlaywrightHarness().use { env ->
            val viewerEmail = "viewer@example.com"
            env.host.auth.createUser(viewerEmail, env.adminPassword, Role.VIEWER)
            env.host.screens.saveDraft("news", """{"id":"news","title":"News","components":[]}""")
            env.host.screens.publish("news", """{"id":"news","title":"News","components":[]}""", env.adminEmail)

            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAs(page, viewerEmail, env.adminPassword)

                page.navigate("/admin/screens")
                assertEquals(0, page.locator("form[action='/admin/screens']").count(), "Viewer cannot create screens")
                assertEquals(0, page.locator("a[href='/admin/users']").count(), "Viewer cannot see Users nav link")

                page.navigate("/admin/screens/news")
                assertEquals(0, page.locator("button[formaction='/admin/screens/news/publish']").count())
                assertTrue(page.locator("#json").getAttribute("readonly") != null, "Viewer textarea must be readonly")
            }
        }
    }
}
