package io.composecast.server.admin.playwright

import com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat
import io.composecast.server.admin.AdminTestHost
import io.composecast.server.admin.PhoneRenderer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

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

                // The screens list: every thumbnail is a small phone with the screen's bars.
                page.navigate("/admin/apps/default/screens")
                val contactsThumb = page.locator(".screen-card[data-screen-id='contacts'] .thumb-phone")
                assertThat(contactsThumb.locator(".thumb-bar svg")).hasCount(1) // + only, no back arrow
                assertThat(contactsThumb.locator(".thumb-tab")).hasCount(2)
                assertThat(contactsThumb.locator(".thumb-tab.selected")).hasCount(1)
                val aboutThumb = page.locator(".screen-card[data-screen-id='about'] .thumb-phone")
                assertThat(aboutThumb.locator(".thumb-bar")).hasCount(0)
                assertThat(aboutThumb.locator(".thumb-tab.selected")).hasCount(1)
                val detailThumb = page.locator(".screen-card[data-screen-id='detail'] .thumb-phone")
                assertThat(detailThumb.locator(".thumb-bar svg")).hasCount(1) // the back arrow
                assertThat(detailThumb.locator(".thumb-tabs")).hasCount(0)

                // The apps list draws the home screen's bars on the app card too (was a 500: the
                // template read keys `thumbChrome()` does not have).
                page.navigate("/admin/apps")
                val appThumb = page.locator(".screen-card .thumb-phone").first()
                assertThat(appThumb.locator(".thumb-tab")).hasCount(2)
                assertThat(appThumb.locator(".thumb-tab.selected")).hasCount(1)

                // A tab's first screen: no back arrow, its action, both tabs, its tab selected.
                page.navigate("/admin/apps/default/screens/contacts/visual?node=")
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
                page.navigate("/admin/apps/default/screens/about/visual?node=")
                assertThat(page.locator("#phone-tabs .phone-tab.selected")).hasText("About")
                assertThat(page.locator("#phone-topbar")).isHidden()

                // An opened screen: back arrow, no bottom bar (bottomBar: false).
                page.navigate("/admin/apps/default/screens/detail/visual?node=")
                assertThat(page.locator("#phone-topbar [title='Back'] svg")).hasCount(1)
                assertThat(page.locator("#phone-tabs")).isHidden()
            }
        }
    }

    @Test
    fun `the interactive preview has the bars too and the player keeps the room between them`() {
        val host = AdminTestHost()
        host.screens.publish("contacts", """{"id":"contacts","title":"Contacts","components":[]}""", by = "import")
        host.screens.publish("about", """{"id":"about","title":"About"}""", by = "import")
        host.publishing.publishNavigation(
            """{"items":[{"id":"contacts","label":"Contacts","icon":"person","screen":"contacts"},
               {"id":"about","label":"About","icon":"info","screen":"about"}]}""",
        )
        AdminPlaywrightHarness(host, phoneRenderer = PhoneRenderer { PNG_1X1 }).use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                // The Wasm player comes from unpkg: a stub records the size it is created with.
                page.route("**/rc-cmp-player.js") { route ->
                    route.fulfill(
                        com.microsoft.playwright.Route.FulfillOptions()
                            .setStatus(200)
                            .setContentType("application/javascript")
                            .setBody(
                                """
                                window.__rcSizes = [];
                                window.RcCmp = { createPlayer: function (container, opts) {
                                  window.__rcSizes.push([opts.width, opts.height]);
                                  const box = document.createElement('div');
                                  box.id = 'stub-rc-player';
                                  box.style.height = opts.height + 'px';
                                  container.appendChild(box);
                                  return { loadFromUrl: function () { return Promise.resolve(); },
                                           setTheme: function () { return Promise.resolve(); } };
                                } };
                                """.trimIndent(),
                            ),
                    )
                }
                env.loginAsAdmin(page)
                page.navigate("/admin/apps/default/screens/contacts/visual?node=")
                assertThat(page.locator("#phone-topbar .phone-topbar-title")).hasText("Contacts")

                page.click("#preview-interactive-btn")
                assertThat(page.locator("#stub-rc-player")).isVisible()
                assertThat(page.locator("#phone-interactive-topbar .phone-topbar-title")).hasText("Contacts")
                assertThat(page.locator("#phone-interactive-tabs .phone-tab.selected")).hasText("Contacts")
                val size = (page.evaluate("() => window.__rcSizes[0]") as List<*>).map { (it as Number).toInt() }
                val bars = (
                    page.evaluate(
                        "() => ['phone-interactive-topbar', 'phone-interactive-tabs']" +
                            ".reduce((s, id) => s + document.getElementById(id).offsetHeight, 0)",
                    ) as Number
                    ).toInt()
                assertTrue(bars > 0, "bars drawn")
                assertEquals(Math.round(size[0] * 914.0 / 411).toInt() - bars, size[1])

                // Dark mode reaches the bars of the interactive frame.
                page.click(".preview-theme button[data-preview-toggle]")
                assertThat(page.locator("#phone-interactive-stage")).hasAttribute("data-chrome-theme", "dark")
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
