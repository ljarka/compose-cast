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

                // The create form's fields sit on one line (the slug hint is under the row, not under the slug).
                val slugTop = page.locator("#app-slug").boundingBox()!!.y
                assertEquals(slugTop, page.locator("#app-name").boundingBox()!!.y, 1.0)
                assertEquals(slugTop, page.locator("#app-template").boundingBox()!!.y, 2.0)
                // The header says where you are: "Apps", no back arrow on the list itself.
                assertEquals("Apps", page.locator("#crumb-current").textContent())
                assertEquals(0, page.locator("header .crumb-back").count())
                // Server-wide pages are in the menu on the apps list ...
                assertTrue(page.locator("nav.rail a[href='/admin/server']").isVisible)

                // Create a new app from the News template -> lands on its screens list.
                page.fill("#app-slug", "allegro")
                page.fill("#app-name", "Allegro")
                page.selectOption("#app-template", "news")
                page.click("#new-app button[type=submit]")
                page.waitForURL("**/admin/apps/allegro/screens")
                assertContains(page.content(), "Allegro")
                // Inside an app the header shows its name and a back arrow to all apps.
                assertEquals("Allegro", page.locator("#crumb-current").textContent())
                assertEquals("/admin/apps", page.locator("header .crumb-back").getAttribute("href"))
                // ... but not inside an app: its menu holds only the app's pages.
                for (href in listOf("/admin/apps", "/admin/agents", "/admin/server", "/admin/users")) {
                    assertEquals(0, page.locator("nav.rail a[href='$href']").count(), href)
                }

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
                // QR fits its white box (was overflowing it).
                allegroCard.locator("summary:has-text('Preview QR')").click()
                val qrBox = allegroCard.locator(".app-qr").boundingBox()!!
                val qrSvg = allegroCard.locator(".app-qr svg").boundingBox()!!
                assertTrue(qrSvg.x + qrSvg.width <= qrBox.x + qrBox.width + 0.5, "QR inside its box")
                // The trash icon opens a confirmation dialog; Cancel closes it without deleting.
                allegroCard.locator("button.app-delete").click()
                val dialog = page.locator("dialog#delete-allegro")
                assertTrue(dialog.isVisible)
                dialog.locator("button[data-close]").click()
                assertFalse(dialog.isVisible)
                allegroCard.locator("button.app-delete").click()
                dialog.locator("input[name=confirm]").fill("allegro")
                dialog.locator("button[type=submit]").click()
                page.waitForURL("**/admin/apps?deleted")
                assertFalse("Allegro" in page.locator(".screen-grid").textContent().orEmpty())

                val defaultCard = page.locator("article.screen-card").first()
                defaultCard.locator("button.app-delete").click()
                page.locator("dialog#delete-default input[name=confirm]").fill("default")
                page.locator("dialog#delete-default button[type=submit]").click()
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

    @Test
    fun `an admin sets and removes the browser password in Live links`() {
        AdminPlaywrightHarness().use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)
                assertEquals(0, page.locator("#play-password-remove").count())
                page.fill("#play-password-form input[name=password]", "correct horse")
                page.click("#play-password-form button[type=submit]")
                page.waitForURL("**/admin/apps?playLocked#live-links")
                page.click("#play-password-remove button")
                page.waitForURL("**/admin/apps?playOpen#live-links")
                assertEquals(0, page.locator("#play-password-remove").count())
            }
        }
    }
}
