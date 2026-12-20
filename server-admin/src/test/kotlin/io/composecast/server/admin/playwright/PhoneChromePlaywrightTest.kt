package io.composecast.server.admin.playwright

import com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat
import io.composecast.server.admin.AdminTestHost
import io.composecast.server.admin.PhoneRenderer
import kotlin.test.Test

/**
 * T-087: the visual editor's phone frame draws the app's toolbar and bottom navigation (ADR 0061)
 * around the rendered screen, and redraws them after a save.
 */
class PhoneChromePlaywrightTest {
    @Test
    fun `the phone frame shows the screen's toolbar and the app's tabs, and follows a saved title`() {
        val host = AdminTestHost()
        host.screens.publish(
            "contacts",
            """{"id":"contacts","title":"Contacts","toolbar":{"actions":[{"icon":"add","label":"Add contact",
               "action":{"type":"navigate","screen":"detail"}}]},"components":[]}""",
            by = "import",
        )
        host.screens.publish("about", """{"id":"about","title":"About","toolbar":{"hidden":true}}""", by = "import")
        host.screens.publish("detail", """{"id":"detail","title":"Detail","bottomBar":false}""", by = "import")
        host.publishing.publishNavigation(
            """{"items":[{"id":"contacts","label":"Contacts","icon":"person","screen":"contacts"},
               {"id":"about","label":"About","icon":"info","screen":"about"}]}""",
        )
        AdminPlaywrightHarness(host, phoneRenderer = PhoneRenderer { PNG_1X1 }).use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)

                // A tab's first screen: no back arrow, its action, both tabs, its tab selected.
                page.navigate("/admin/screens/contacts/visual?node=")
                val topbar = page.locator("#phone-topbar")
                assertThat(topbar).isVisible()
                assertThat(topbar.locator(".phone-topbar-title")).hasText("Contacts")
                assertThat(topbar.locator("[title='Add contact'] svg path")).hasCount(1)
                assertThat(topbar.locator("[title='Back']")).hasCount(0)
                assertThat(page.locator("#phone-tabs .phone-tab")).hasCount(2)
                assertThat(page.locator("#phone-tabs .phone-tab.selected")).hasText("Contacts")

                // Saving a new title redraws the toolbar.
                page.locator("#f-title").fill("People")
                assertThat(topbar.locator(".phone-topbar-title")).hasText("People")

                // A hidden toolbar is not drawn; the tabs stay.
                page.navigate("/admin/screens/about/visual?node=")
                assertThat(page.locator("#phone-tabs .phone-tab.selected")).hasText("About")
                assertThat(page.locator("#phone-topbar")).isHidden()

                // An opened screen: back arrow, no bottom bar (bottomBar: false).
                page.navigate("/admin/screens/detail/visual?node=")
                assertThat(page.locator("#phone-topbar [title='Back'] svg")).hasCount(1)
                assertThat(page.locator("#phone-tabs")).isHidden()
            }
        }
    }

    private companion object {
        /** A valid 1×1 PNG, so the browser shows an image. */
        val PNG_1X1: ByteArray = java.util.Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNkYAAAAAYAAjCB0C8AAAAASUVORK5CYII=",
        )
    }
}
