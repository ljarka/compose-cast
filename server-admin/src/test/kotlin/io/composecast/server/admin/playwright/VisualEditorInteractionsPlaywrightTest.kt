package io.composecast.server.admin.playwright

import com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat
import io.composecast.protocol.Component
import io.composecast.protocol.ScreenDefinition
import io.composecast.protocol.ScreenJson
import io.composecast.server.admin.AdminTestHost
import io.composecast.server.admin.PhoneLayout
import io.composecast.server.admin.PhoneRenderResult
import io.composecast.server.admin.PhoneRenderer
import io.composecast.server.admin.PreviewLayoutTags
import io.composecast.server.admin.RenderedLayoutNode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Browser E2E tests for interactive visual editor UX: click-to-select on the phone preview (T-069),
 * delete confirmation, and draft Undo/Redo via toolbar buttons and keyboard shortcuts (T-070).
 */
class VisualEditorInteractionsPlaywrightTest {
    @Test
    fun `clicking the phone preview selects the component and clicking again selects its container`() {
        val host = AdminTestHost()
        val screen = ScreenJson.encode(
            ScreenDefinition(
                id = "click-demo",
                title = "Click Demo",
                components = listOf(
                    Component.Column(
                        children = listOf(
                            Component.Text("Hello"),
                            Component.Text("World"),
                        ),
                    ),
                ),
            ),
        )
        host.screens.publish("click-demo", screen, by = "import")
        val renderer = object : PhoneRenderer {
            override fun png(document: ByteArray) = PNG_1X1
            override fun renderWithLayout(document: ByteArray, dark: Boolean) = PhoneRenderResult(
                png = PNG_1X1,
                layout = PhoneLayout(
                    width = 411,
                    height = 914,
                    nodes = listOf(
                        RenderedLayoutNode("${PreviewLayoutTags.PREFIX}components.0", 0, 0, 411, 500),
                        RenderedLayoutNode("${PreviewLayoutTags.PREFIX}components.0.children.0", 16, 20, 395, 140),
                        RenderedLayoutNode("${PreviewLayoutTags.PREFIX}components.0.children.1", 16, 160, 395, 280),
                    ),
                ),
            )
        }
        AdminPlaywrightHarness(host, phoneRenderer = renderer).use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)
                page.navigate("/admin/apps/default/screens/click-demo/visual")
                val overlay = page.locator("#phone-overlay")
                assertThat(overlay).isVisible()

                val box = assertNotNull(overlay.boundingBox())
                val targetX = box.x + box.width * 0.5
                val targetY = box.y + box.height * (80.0 / 914.0)

                // Hovering highlights the innermost text component and shows its tooltip.
                page.mouse().move(targetX, targetY)
                assertThat(page.locator("#phone-hover")).isVisible()
                assertThat(page.locator("#phone-tip")).hasText("text")

                // Track phone.png requests after initial load: clicking components must NOT reload the image.
                var phonePngReloads = 0
                page.onRequest { req ->
                    if (req.url().contains("/phone.png")) phonePngReloads++
                }

                // First click selects the innermost text component and draws the pink overlay without ?node= PNG reload.
                page.mouse().click(targetX, targetY)
                page.waitForURL("**/visual?node=components.0.children.0")
                assertThat(page.locator(".tree a.selected")).containsText("text")
                assertThat(page.locator(".panel h2").first()).containsText("text")
                assertThat(page.locator("#phone-selected")).isVisible()
                val imgSrc = page.locator("#screen-phone-img").getAttribute("src").orEmpty()
                assertTrue(
                    imgSrc.startsWith("/admin/apps/default/screens/click-demo/phone.png") && "node=" !in imgSrc,
                    imgSrc,
                )

                // Clicking the same spot again cycles up to its enclosing column container.
                assertThat(overlay).isVisible()
                val box2 = assertNotNull(overlay.boundingBox())
                val targetX2 = box2.x + box2.width * 0.5
                val targetY2 = box2.y + box2.height * (80.0 / 914.0)
                page.mouse().click(targetX2, targetY2)
                page.waitForURL("**/visual?node=components.0")
                assertThat(page.locator(".tree a.selected")).containsText("column")
                assertTrue(
                    phonePngReloads == 0,
                    "Expected 0 phone.png reloads when selecting components, got $phonePngReloads",
                )
            }
        }
    }

    @Test
    fun `delete asks for confirmation and undo redo restore via button and keyboard shortcuts`() {
        val host = AdminTestHost()
        val screen = ScreenJson.encode(
            ScreenDefinition(
                id = "undo-demo",
                title = "Undo Demo",
                components = listOf(Component.Text("Keep me"), Component.Text("Remove me")),
            ),
        )
        host.screens.publish("undo-demo", screen, by = "import")
        AdminPlaywrightHarness(host).use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)
                page.navigate("/admin/apps/default/screens/undo-demo/visual?node=components.1")
                assertThat(page.locator("#visual-undo")).isDisabled()
                assertThat(page.locator("#visual-redo")).isDisabled()

                // Dismissing the confirmation keeps the component intact.
                page.onceDialog { it.dismiss() }
                page.locator(".panel details.menu summary").click()
                page.locator(".panel details.menu button[value=delete]").click()
                assertThat(page.locator(".tree")).containsText("Remove me")

                // Accepting the confirmation deletes the component.
                page.onceDialog { it.accept() }
                page.locator(".panel details.menu button[value=delete]").click()
                page.waitForURL("**/visual?node=components.0&saved")
                assertThat(page.locator(".tree")).not().containsText("Remove me")
                assertThat(page.locator("#visual-undo")).isEnabled()

                // Clicking Undo restores the deleted component and re-selects it.
                page.click("#visual-undo")
                page.waitForURL("**/visual?node=components.1&undone")
                assertThat(page.locator(".tree")).containsText("Remove me")
                assertThat(page.locator("#visual-redo")).isEnabled()

                // Keyboard shortcut Ctrl+Shift+Z redoes the deletion.
                page.locator("h1").click() // blur any input
                page.keyboard().press("Control+Shift+Z")
                page.waitForURL("**/visual?node=components.0&redone")
                assertThat(page.locator(".tree")).not().containsText("Remove me")

                // Keyboard shortcut Ctrl+Z undoes it again.
                page.locator("h1").click()
                page.keyboard().press("Control+Z")
                page.waitForURL("**/visual?node=components.1&undone")
                assertThat(page.locator(".tree")).containsText("Remove me")
            }
        }
    }

    @Test
    fun `visual editor color picker offers Brand color tokens and saves them to the draft`() {
        val host = AdminTestHost()
        val screen = ScreenJson.encode(
            ScreenDefinition(
                id = "brand-demo",
                title = "Brand Demo",
                components = listOf(Component.Text("Hello")),
            ),
        )
        host.screens.publish("brand-demo", screen, by = "import")
        AdminPlaywrightHarness(host).use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)
                page.navigate("/admin/apps/default/screens/brand-demo/visual?node=components.0")

                val colorField = page.locator("#f-color")
                val pickerSummary = colorField.locator("xpath=..").locator("details.cc-picker > summary")
                pickerSummary.click()

                val brandToken = colorField.locator("xpath=..")
                    .locator(".cc-token-list[data-group='Brand'] button[data-token='{{brand.primaryColor}}']")
                assertThat(brandToken).isVisible()

                page.waitForResponse(
                    { it.url().contains("/visual?node=components.0") && it.request().method() == "POST" },
                ) {
                    brandToken.click()
                }
                assertThat(colorField).hasValue("{{brand.primaryColor}}")
                val draft = assertNotNull(host.screens.get("brand-demo")?.draftJson)
                assert(draft.contains("{{brand.primaryColor}}")) { "draft missing brand token: $draft" }
            }
        }
    }

    @Test
    fun `interactive preview button lazy-loads rc-players Wasm player, loads preview rc, and toggles back`() {
        val host = AdminTestHost()
        val screen = ScreenJson.encode(
            ScreenDefinition(
                id = "wasm-demo",
                title = "Wasm Demo",
                components = listOf(Component.Text("Hello")),
            ),
        )
        host.screens.publish("wasm-demo", screen, by = "import")
        val renderer = PhoneRenderer { PNG_1X1 }
        AdminPlaywrightHarness(host, phoneRenderer = renderer).use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                // Stub the external unpkg rc-cmp-player.js script so the test runs offline and deterministically.
                page.route("**/rc-cmp-player.js") { route ->
                    route.fulfill(
                        com.microsoft.playwright.Route.FulfillOptions()
                            .setStatus(200)
                            .setContentType("application/javascript")
                            .setBody(
                                """
                                window.__rcStub = { loads: [], themes: [] };
                                window.RcCmp = {
                                  createPlayer: function (container, opts) {
                                    window.__rcStub.themes.push(opts.theme);
                                    const box = document.createElement('div');
                                    box.id = 'stub-rc-player';
                                    box.textContent = 'Wasm player ready';
                                    container.appendChild(box);
                                    return {
                                      loadFromUrl: function (url) {
                                        window.__rcStub.loads.push(url);
                                        return fetch(url).then(function (r) {
                                          if (!r.ok) throw new Error('HTTP ' + r.status);
                                          return r.arrayBuffer();
                                        });
                                      },
                                      setTheme: function (t) {
                                        window.__rcStub.themes.push(t);
                                        return Promise.resolve();
                                      },
                                    };
                                  }
                                };
                                """.trimIndent(),
                            ),
                    )
                }
                env.loginAsAdmin(page)
                page.navigate("/admin/apps/default/screens/wasm-demo/visual")

                val btn = page.locator("#preview-interactive-btn")
                assertThat(btn).isVisible()
                assertThat(btn).hasAttribute("aria-pressed", "false")
                assertThat(page.locator("#phone-interactive-stage")).isHidden()

                btn.click()
                assertThat(btn).hasAttribute("aria-pressed", "true")
                assertThat(page.locator("#phone-interactive-stage")).isVisible()
                assertThat(page.locator("#phone-static-stage")).isHidden()
                assertThat(page.locator("#stub-rc-player")).isVisible()
                assertThat(page.locator("#phone-interactive-status")).containsText("Interactive")

                // Toggling Light/Dark propagates to the interactive player and flips back on a second click.
                val themeToggle = page.locator(".preview-theme button[data-preview-toggle]")
                themeToggle.click()
                assertThat(themeToggle).hasAttribute("aria-pressed", "true")
                val themesAfterDark = page.evaluate("() => window.__rcStub.themes") as List<*>
                assertTrue(themesAfterDark.contains("dark"), "Expected dark theme in $themesAfterDark")

                themeToggle.click()
                assertThat(themeToggle).hasAttribute("aria-pressed", "false")
                val themesAfterLight = page.evaluate("() => window.__rcStub.themes") as List<*>
                assertTrue(
                    themesAfterLight.lastOrNull() == "light",
                    "Expected light theme after second toggle: $themesAfterLight",
                )

                // Clicking Interactive again returns to the static PNG preview.
                btn.click()
                assertThat(btn).hasAttribute("aria-pressed", "false")
                assertThat(page.locator("#phone-interactive-stage")).isHidden()
                assertThat(page.locator("#phone-static-stage")).isVisible()
            }
        }
    }

    @Test
    fun `a 3D model from the palette is set up in its form and the interactive preview draws 3D (T-105)`() {
        val host = AdminTestHost()
        host.screens.publish("cubes", """{"id":"cubes","title":"Cubes","components":[]}""", by = "import")
        AdminPlaywrightHarness(host, phoneRenderer = PhoneRenderer { PNG_1X1 }).use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                // A stub instead of the Wasm player records the page it is told to open.
                page.route("**/rc-cmp-player.js") { route ->
                    route.fulfill(
                        com.microsoft.playwright.Route.FulfillOptions()
                            .setStatus(200)
                            .setContentType("application/javascript")
                            .setBody(
                                """
                                window.RcCmp = { createPlayer: function (container, opts) {
                                  const box = document.createElement('div');
                                  box.id = 'stub-rc-player';
                                  box.textContent = opts.playerUrl;
                                  container.appendChild(box);
                                  return { loadFromUrl: function () { return Promise.resolve(); },
                                           setTheme: function () { return Promise.resolve(); } };
                                } };
                                """.trimIndent(),
                            ),
                    )
                }
                env.loginAsAdmin(page)
                page.navigate("/admin/apps/default/screens/cubes/visual?node=")
                page.selectOption("select[name='type']", "model3d")
                page.click("button[name='op'][value='add-end']")
                assertThat(page.locator(".tree-row[data-node='components.0']")).containsText("model3d")

                fun saving(change: () -> Unit) = page.waitForResponse(
                    { it.url().contains("/visual?node=components.0") && it.request().method() == "POST" },
                    change,
                )
                saving { page.locator("[name='rotation']").fill("90") }
                saving { page.selectOption("[name='dragToRotate']", "false") }
                assertThat(page.locator("#autosave-status")).hasText("Saved")
                val draft = ScreenJson.decode(assertNotNull(host.screens.get("cubes")?.draftJson), "cubes")
                val model = draft.components.single() as Component.Model3d
                assertTrue(model.url.endsWith(".glb"), model.url)
                assertEquals("90" to false, model.rotation to model.dragToRotate)

                page.click("#preview-interactive-btn")
                assertThat(page.locator("#stub-rc-player")).containsText("/index.html?extensions=3d")
            }
        }
    }

    @Test
    fun `history shows latest 10 revisions and expands older versions on demand`() {
        val host = AdminTestHost()
        repeat(12) { i ->
            host.screens.publish(
                "many-revs",
                """{"id":"many-revs","title":"Rev ${i + 1}","components":[{"type":"text","text":"v${i + 1}"}]}""",
                by = "admin",
            )
        }
        AdminPlaywrightHarness(host).use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)
                page.navigate("/admin/apps/default/screens/many-revs/visual")

                val older = page.locator("tr.history-older")
                assertThat(older).hasCount(2)
                assertThat(older.first()).isHidden()

                val toggle = page.locator("#history-toggle")
                assertThat(toggle).isVisible()
                assertThat(toggle).hasText("Show 2 older versions")
                assertThat(toggle).hasAttribute("aria-expanded", "false")

                toggle.click()
                assertThat(older.first()).isVisible()
                assertThat(older.nth(1)).isVisible()
                assertThat(toggle).hasText("Show fewer")
                assertThat(toggle).hasAttribute("aria-expanded", "true")

                toggle.click()
                assertThat(older.first()).isHidden()
                assertThat(toggle).hasText("Show 2 older versions")
                assertThat(toggle).hasAttribute("aria-expanded", "false")
            }
        }
    }

    @Test
    fun `with the phone preview the tree column fits its Screen link and tools without cutting`() {
        val host = AdminTestHost()
        val screen = ScreenJson.encode(
            ScreenDefinition(id = "narrow", title = "Narrow", components = listOf(Component.Text("Hello"))),
        )
        host.screens.publish("narrow", screen, by = "import")
        AdminPlaywrightHarness(host, phoneRenderer = PhoneRenderer { PNG_1X1 }).use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)
                // Owner 2026-12-08: at a common laptop width the Screen link was cut to "Scr…".
                for (width in listOf(1280, 1440, 1000)) {
                    page.setViewportSize(width, 900)
                    page.navigate("/admin/apps/default/screens/narrow/visual")
                    val screenLink = page.locator(".tree-tools > a").first()
                    val cut = screenLink.evaluate("a => a.scrollWidth > a.clientWidth") as Boolean
                    assertTrue(!cut, "${width}px: the tree's Screen link is cut off")
                    val toolsOverflow = page.locator(".tree-tools")
                        .evaluate("t => t.scrollWidth > t.clientWidth") as Boolean
                    val widths = page.locator(".tree-tools").evaluate("t => t.scrollWidth + '/' + t.clientWidth")
                    assertTrue(!toolsOverflow, "${width}px: the tree tools row overflows its card ($widths px)")
                }
            }
        }
    }

    private companion object {
        val PNG_1X1: ByteArray = java.util.Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNkYAAAAAYAAjCB0C8AAAAASUVORK5CYII=",
        )
    }
}
