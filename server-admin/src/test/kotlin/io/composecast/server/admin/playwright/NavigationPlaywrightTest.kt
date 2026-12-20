package io.composecast.server.admin.playwright

import com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat
import io.composecast.protocol.NavigationConfig
import kotlin.test.Test
import kotlin.test.assertEquals

/** T-086: an admin sets the app's bottom navigation in the panel, sees a problem, clears it. */
class NavigationPlaywrightTest {
    @Test
    fun `set the bottom navigation tabs, fix a half-filled row, clear the bar`() {
        AdminPlaywrightHarness().use { env ->
            listOf("contacts", "about").forEach {
                env.host.screens.publish(it, """{"id":"$it","title":"${it.uppercase()}"}""", by = "test")
            }
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)
                page.navigate("/admin/apps/default/screens")
                page.click("nav.rail a[href='/admin/apps/default/navigation']")
                page.waitForURL("**/admin/apps/default/navigation")
                assertThat(page.locator("h1")).containsText("Navigation")
                assertThat(
                    page.locator("nav.rail a[href='/admin/apps/default/navigation']"),
                ).hasAttribute("aria-current", "page")

                page.fill("#label0", "Kontakty")
                page.selectOption("#icon0", "person")
                page.selectOption("#screen0", "contacts")
                page.fill("#label1", "O aplikacji")
                page.selectOption("#screen1", "about")
                page.click("form[action='/admin/apps/default/navigation'] button[type=submit]")
                assertThat(page.locator("[role=alert]")).containsText("Not saved")
                assertThat(page.locator(".problems")).containsText("Tab 2: fill in the label, the icon and the screen")
                assertThat(page.locator("#label1")).hasValue("O aplikacji")

                page.selectOption("#icon1", "info")
                page.click("form[action='/admin/apps/default/navigation'] button[type=submit]")
                page.waitForURL("**/admin/apps/default/navigation?saved")
                assertThat(page.locator("[role=status]")).containsText("Saved.")
                assertThat(page.locator("#icon0")).hasValue("person")
                assertEquals(listOf("contacts", "about"), env.host.publishing.navigation().items.map { it.screen })

                listOf(0, 1).forEach {
                    page.fill("#label$it", "")
                    page.selectOption("#icon$it", "")
                    page.selectOption("#screen$it", "")
                }
                page.click("form[action='/admin/apps/default/navigation'] button[type=submit]")
                page.waitForURL("**/admin/apps/default/navigation?saved")
                assertEquals(NavigationConfig.EMPTY, env.host.publishing.navigation())
            }
        }
    }
}
