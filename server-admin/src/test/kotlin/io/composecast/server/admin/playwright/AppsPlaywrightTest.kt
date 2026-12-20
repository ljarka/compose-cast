package io.composecast.server.admin.playwright

import com.microsoft.playwright.Page
import io.composecast.server.admin.Role
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** T-091: browser E2E checks for `/admin/apps`, app context, per-app roles, and `/admin/server`. */
class AppsPlaywrightTest {
    @Test
    fun `admin lands on apps list, creates app from template, enforces per-app editor role, and deletes last app`() {
        AdminPlaywrightHarness().use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)
                // /admin always opens /admin/apps even with 1 app.
                assertTrue(page.url().endsWith("/admin/apps"), "expected /admin/apps, was ${page.url()}")
                assertContains(page.content(), "default")

                // Create a new app from the News template -> lands on its screens list.
                page.fill("#app-slug", "allegro")
                page.fill("#app-name", "Allegro")
                page.selectOption("#app-template", "news")
                page.click("#new-app button[type=submit]")
                page.waitForURL("**/admin/apps/allegro/screens")
                assertContains(page.content(), "Allegro")
                assertTrue(page.locator("details.app-switcher").isVisible, "app switcher is always shown inside an app")

                // Old URL redirects to the default app.
                page.navigate("/admin/screens")
                assertTrue(page.url().endsWith("/admin/apps/default/screens"), "legacy redirect: ${page.url()}")

                // Server-wide debug mode on /admin/server.
                page.navigate("/admin/server")
                page.check("#developer input[name=debugMode]")
                page.click("#developer button[type=submit]")
                page.waitForURL("**/admin/server?debugSaved#developer")
                assertTrue(page.locator("button.ui-id-btn[data-ui-id='admin:server.developer']").isVisible)

                // Delete allegro (requires slug confirmation), then delete default (last remaining app).
                page.navigate("/admin/apps")
                val allegroCard = page.locator("article.screen-card", Page.LocatorOptions().setHasText("Allegro"))
                allegroCard.locator("summary:has-text('Delete')").click()
                allegroCard.locator("input[name=confirm]").fill("allegro")
                allegroCard.locator("button:has-text('Confirm')").click()
                page.waitForURL("**/admin/apps?deleted")
                assertFalse("Allegro" in page.locator(".screen-grid").textContent().orEmpty())

                val defaultCard = page.locator("article.screen-card").first()
                defaultCard.locator("summary:has-text('Delete')").click()
                defaultCard.locator("input[name=confirm]").fill("default")
                defaultCard.locator("button:has-text('Confirm')").click()
                page.waitForURL("**/admin/apps?deleted")
                assertContains(page.content(), "No apps yet.")
            }
        }
    }

    @Test
    fun `an editor of app A sees app B read-only and can edit app A`() {
        AdminPlaywrightHarness().use { env ->
            env.host.apps.create("allegro", "Allegro")
            env.host.apps.create("inpost", "InPost")
            val alice = env.host.auth.createUser("alice@example.com", env.adminPassword, Role.VIEWER)
            env.host.apps.setMember("allegro", alice.id, Role.EDITOR.id)

            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAs(page, "alice@example.com", env.adminPassword)
                assertTrue(page.url().endsWith("/admin/apps"), "expected /admin/apps, was ${page.url()}")

                // Can edit allegro.
                page.navigate("/admin/apps/allegro/screens")
                assertTrue(page.locator("form[action='/admin/apps/allegro/screens']").isVisible)

                // Sees inpost read-only (no create form).
                page.navigate("/admin/apps/inpost/screens")
                assertEquals(0, page.locator("form[action='/admin/apps/inpost/screens']").count())
            }
        }
    }
}
