package io.composecast.server.admin.playwright

import com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Browser E2E smoke tests for the `/admin` web UI.
 *
 * Excluded from `./gradlew :server-admin:test` so unit tests stay fast; run with:
 * `./gradlew :server-admin:playwrightInstall` (once) and `./gradlew :server-admin:playwrightTest`.
 */
class AdminPanelPlaywrightTest {
    @Test
    fun `login rejects wrong password then signs in and logs out`() {
        AdminPlaywrightHarness().use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                page.navigate("/admin/apps/default/screens")
                assertTrue(page.url().endsWith("/admin/login"), "Unauthenticated user should be redirected to login")

                page.fill("#email", env.adminEmail)
                page.fill("#password", "wrong password value")
                page.click("button[type=submit]")
                assertTrue(page.url().endsWith("/admin/login"), "Wrong password should stay on login page")

                page.fill("#email", env.adminEmail)
                page.fill("#password", env.adminPassword)
                page.click("button[type=submit]")
                page.waitForURL("**/admin/**")
                assertTrue(page.url().contains("/admin/"), "Valid login should land inside /admin")

                page.click("form[action='/admin/logout'] button[type=submit]")
                page.waitForURL("**/admin/login")
            }
        }
    }

    @Test
    fun `panel works with the internet cut off (vendored HTMX and CodeMirror, ADR 0046)`() {
        AdminPlaywrightHarness().use { env ->
            env.newContext().use { context ->
                val external = mutableListOf<String>()
                context.route({ url -> !url.startsWith(env.baseUrl) }) { route ->
                    external += route.request().url()
                    route.abort()
                }
                val page = context.newPage()
                env.loginAsAdmin(page)
                page.navigate("/admin/apps/default/screens")
                page.fill("#id", "offline")
                page.fill("#title", "Offline")
                page.click("form[action='/admin/apps/default/screens'] button[type=submit]")
                page.waitForURL("**/admin/apps/default/screens/offline**")

                page.navigate("/admin/apps/default/screens/offline")
                assertEquals(true, page.evaluate("() => typeof window.htmx === 'object'"), "HTMX loaded")
                page.click("#code-card > summary")
                assertThat(page.locator(".cm-json .CodeMirror")).isVisible()
                assertThat(page.locator(".cm-json .CodeMirror-foldgutter").first()).isVisible()
                assertTrue(external.isEmpty(), "no request leaves the server: $external")
            }
        }
    }

    @Test
    fun `create screen save draft and publish`() {
        AdminPlaywrightHarness().use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)

                page.navigate("/admin/apps/default/screens")
                page.fill("#id", "welcome")
                page.fill("#title", "Welcome")
                page.click("form[action='/admin/apps/default/screens'] button[type=submit]")
                page.waitForURL("**/admin/apps/default/screens/welcome**")

                page.navigate("/admin/apps/default/screens/welcome")
                page.click("#code-card > summary")
                assertThat(page.locator(".cm-json .CodeMirror")).isVisible()
                page.click("button[formaction='/admin/apps/default/screens/welcome/publish']")
                page.waitForLoadState()

                assertNotNull(env.host.screens.live()["welcome"], "Published screen should be live in store")
            }
        }
    }

    @Test
    fun `screen cards are reordered by drag and drop and the order is kept`() {
        AdminPlaywrightHarness().use { env ->
            listOf("alpha", "beta", "gamma").forEach {
                env.host.screens.saveDraft(it, """{"id":"$it","title":"$it","components":[]}""")
            }
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)
                page.navigate("/admin/apps/default/screens")
                fun order() = page.locator(".screen-card").all().map { it.getAttribute("data-screen-id") }
                assertEquals(listOf("alpha", "beta", "gamma"), order())

                page.locator(".screen-card[data-screen-id=gamma]")
                    .dragTo(page.locator(".screen-card[data-screen-id=alpha] .screen-title"))
                assertThat(page.locator("#screen-order-status")).hasText("Order saved")
                assertEquals("gamma", order().first())
                assertEquals(
                    listOf("gamma", "alpha", "beta"),
                    env.host.settings[io.composecast.server.store.SettingsStore.SCREEN_ORDER]!!.lines(),
                )

                page.reload()
                assertEquals(listOf("gamma", "alpha", "beta"), order())
            }
        }
    }

    @Test
    fun `visual editor adds component from palette`() {
        AdminPlaywrightHarness().use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)

                page.navigate("/admin/apps/default/screens")
                page.fill("#id", "home")
                page.fill("#title", "Home")
                page.click("form[action='/admin/apps/default/screens'] button[type=submit]")
                page.waitForURL("**/admin/apps/default/screens/home**")

                page.navigate("/admin/apps/default/screens/home/visual")
                val beforeCount = page.locator("a[data-path^='components.']").count()
                page.selectOption("select[name='type']", "text")
                page.click("button[name='op'][value='add-end']")
                page.waitForLoadState()

                val afterCount = page.locator("a[data-path^='components.']").count()
                assertTrue(afterCount > beforeCount, "Adding a text component should grow the outline tree")
            }
        }
    }

    @Test
    fun `components list shows used and unused components in two sections`() {
        AdminPlaywrightHarness().use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)
                for (id in listOf("promo", "spare")) {
                    page.navigate("/admin/apps/default/components")
                    page.fill("#id", id)
                    page.click("form[action='/admin/apps/default/components'] button[type=submit]")
                    page.waitForURL("**/admin/apps/default/components/$id/design")
                }
                env.host.screens.saveDraft(
                    "main",
                    """{"id": "main", "components": [{"type": "custom", "component": "promo"}]}""",
                )

                page.navigate("/admin/apps/default/components")
                val used = page.locator("#components-used")
                val unused = page.locator("#components-unused")
                assertThat(used.locator("h2")).containsText("Used on screens")
                assertThat(used.locator("tr[data-component=promo] .used-on a")).hasText("main")
                assertThat(used.locator("tr[data-component=spare]")).hasCount(0)
                assertThat(unused.locator("h2")).containsText("Not used")
                assertThat(unused.locator("tr[data-component=spare]")).isVisible()
                assertThat(unused.locator("tr[data-component=promo]")).hasCount(0)
                if (System.getenv("PLAYWRIGHT_SCREENSHOTS") != null) {
                    page.screenshot(
                        com.microsoft.playwright.Page.ScreenshotOptions()
                            .setPath(
                                java.nio.file.Paths.get(System.getenv("PLAYWRIGHT_SCREENSHOTS"), "components-list.png"),
                            )
                            .setFullPage(true),
                    )
                }

                used.locator("tr[data-component=promo] .used-on a").click()
                page.waitForURL("**/admin/apps/default/screens/main")

                // The visual editor: a card under the tree lists the custom components and the error list.
                env.host.screens.saveDraft(
                    "main",
                    """{"id": "main", "data": {"s": {"url": "https://example.com"}},
                       "components": [{"type": "text", "text": "Hi"}, {"type": "custom", "component": "promo"}],
                       "error": [{"type": "text", "text": "Offline"}]}""",
                )
                page.navigate("/admin/apps/default/screens/main/visual")
                val extras = page.locator("nav.tree .screen-extras")
                assertThat(extras.locator(".custom-uses code")).hasText("promo")
                assertThat(extras.locator(".tree-row[data-node='error.0']")).isVisible()
                assertThat(
                    page.locator("nav.tree > .card").first().locator(".tree-row[data-node^='error']"),
                ).hasCount(0)
                if (System.getenv("PLAYWRIGHT_SCREENSHOTS") != null) {
                    page.screenshot(
                        com.microsoft.playwright.Page.ScreenshotOptions()
                            .setPath(
                                java.nio.file.Paths.get(System.getenv("PLAYWRIGHT_SCREENSHOTS"), "visual-extras.png"),
                            ),
                    )
                }
                extras.locator(".custom-uses li > a").first().click()
                page.waitForURL("**node=components.1")

                // The header shows the compose-cast logo; the Screens create bar links to templates/components.
                page.navigate("/admin/apps/default/screens")
                assertThat(page.locator("header .brand svg.cc-logo")).isVisible()
                assertThat(page.locator(".create-bar a.bar-link")).hasCount(2)
                if (System.getenv("PLAYWRIGHT_SCREENSHOTS") != null) {
                    page.screenshot(
                        com.microsoft.playwright.Page.ScreenshotOptions()
                            .setPath(
                                java.nio.file.Paths.get(System.getenv("PLAYWRIGHT_SCREENSHOTS"), "screens-header.png"),
                            ),
                    )
                    screenshotThemes(page)
                }
            }
        }
    }

    @Test
    fun `component designer loads svg artboard and draws rectangle`() {
        AdminPlaywrightHarness().use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)

                page.navigate("/admin/apps/default/components")
                page.fill("#id", "promo-badge")
                page.click("form[action='/admin/apps/default/components'] button[type=submit]")
                page.waitForURL("**/admin/apps/default/components/promo-badge/design")

                val svg = page.locator("#stage svg")
                assertThat(svg).isVisible()

                val initialElements = (
                    page.evaluate(
                        "() => window.composeCastDesigner.definition().design.elements.length",
                    ) as Number
                    ).toInt()
                page.click("button[data-tool='rect']")
                val box = assertNotNull(svg.boundingBox(), "SVG artboard should have a bounding box")
                page.mouse().move(box.x + 20, box.y + 20)
                page.mouse().down()
                page.mouse().move(box.x + 100, box.y + 70)
                page.mouse().up()

                val afterElements = (
                    page.evaluate(
                        "() => window.composeCastDesigner.definition().design.elements.length",
                    ) as Number
                    ).toInt()
                assertEquals(
                    initialElements + 1,
                    afterElements,
                    "Drawing a rectangle should add one element to the design",
                )
            }
        }
    }

    @Test
    fun `settings page updates app name`() {
        AdminPlaywrightHarness().use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)

                page.navigate("/admin/apps/default/settings")
                page.fill("#name", "Playwright Demo App")
                page.click("form[action='/admin/apps/default/settings'] button[type=submit]")
                page.waitForLoadState()

                assertEquals("Playwright Demo App", env.host.apps.default()?.name)
            }
        }
    }

    @Test
    fun `settings lists AI lessons and approving one moves it to approved`() {
        AdminPlaywrightHarness().use { env ->
            val lesson = env.host.lessons.add(
                "gauge.value",
                "gauge: write value as a string",
                "Accept JSON numbers in gauge.value",
                "Unexpected JSON token at path: \$.components[0].value",
                "events",
                2,
                1,
                20,
            )
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)

                page.navigate("/admin/agents")
                val row = page.locator("#lessons tr[data-lesson='gauge.value']")
                assertTrue(row.textContent()!!.contains("pending"))
                assertTrue(row.textContent()!!.contains("Accept JSON numbers in gauge.value"))
                row.locator("form[action$='/approve'] button").click()
                page.waitForURL("**/admin/agents#lessons")

                assertTrue(env.host.lessons.get(lesson.id)!!.approved)
                assertTrue(page.locator("#lessons tr[data-lesson='gauge.value']").textContent()!!.contains("0× used"))
                page.locator("#lessons tr[data-lesson='gauge.value'] form[action$='/delete'] button").click()
                page.waitForURL("**/admin/agents#lessons")
                assertEquals(null, env.host.lessons.get(lesson.id))
                assertTrue(page.locator("#lessons").textContent()!!.contains("No lessons yet"))
            }
        }
    }

    /** PLAYWRIGHT_SCREENSHOTS only: the accent (the logo's teal) in both themes on Screens, the editor, the designer. */
    private fun screenshotThemes(page: com.microsoft.playwright.Page) {
        val pages = listOf(
            "screens" to "/admin/apps/default/screens",
            "visual" to "/admin/apps/default/screens/main/visual?node=components.1",
            "designer" to "/admin/apps/default/components/promo/design",
        )
        for (theme in listOf("light", "dark")) {
            page.evaluate("t => localStorage.setItem('composecast.adminTheme', t)", theme)
            for ((name, path) in pages) {
                page.navigate(path)
                if (name == "designer") page.click("button[data-tool='rect']")
                page.screenshot(
                    com.microsoft.playwright.Page.ScreenshotOptions()
                        .setPath(
                            java.nio.file.Paths.get(System.getenv("PLAYWRIGHT_SCREENSHOTS"), "theme-$theme-$name.png"),
                        ),
                )
            }
        }
    }
}
