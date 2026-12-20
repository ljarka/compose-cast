package io.composecast.server.admin.playwright

import com.microsoft.playwright.Locator
import com.microsoft.playwright.Page
import com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat
import io.composecast.server.admin.AdminTestHost
import io.composecast.server.admin.AppKeys
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Browser E2E tests for the SVG Component Designer (`designer.js`), bundled Templates import,
 * Users management, and Settings debug mode / theme toggle.
 */
class DesignerAndAdminFlowsPlaywrightTest {
    @Test
    fun `designer supports undo redo presets svg import and persists across reload`() {
        AdminPlaywrightHarness().use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)

                page.navigate("/admin/apps/default/components")
                page.fill("#id", "status-card")
                page.click("form[action='/admin/apps/default/components'] button[type=submit]")
                page.waitForURL("**/admin/apps/default/components/status-card/design")

                val svg = page.locator("#stage svg")
                assertThat(svg).isVisible()
                val box = assertNotNull(svg.boundingBox())

                fun elementCount(): Int =
                    (page.evaluate("() => window.composeCastDesigner.definition().design.elements.length") as Number)
                        .toInt()

                val initial = elementCount()

                // Draw rectangle, then undo and redo.
                page.click("button[data-tool='rect']")
                page.mouse().move(box.x + 20, box.y + 20)
                page.mouse().down()
                page.mouse().move(box.x + 90, box.y + 60)
                page.mouse().up()
                assertEquals(initial + 1, elementCount())

                page.click("button[data-cmd='undo']")
                assertEquals(initial, elementCount(), "Undo should remove the drawn rectangle")

                page.click("button[data-cmd='redo']")
                assertEquals(initial + 1, elementCount(), "Redo should restore the drawn rectangle")

                // Switch artboard size preset to Square (172×172 dp) and verify readout.
                page.click("button[data-preset-w='172'][data-preset-h='172']")
                assertThat(page.locator("#size-readout")).hasText("172×172 dp")
                assertFalse(
                    "fillWidth" in
                        (page.evaluate("() => JSON.stringify(window.composeCastDesigner.definition())") as String),
                    "presets set only the canvas",
                )

                // Toggle artboard Light/Dark preview button.
                val themeBefore = page.locator("#artboard-theme").innerText()
                page.click("#artboard-theme")
                assertTrue(page.locator("#artboard-theme").innerText() != themeBefore)

                // Import SVG path via JS API and verify Code panel JSON stays in sync.
                page.evaluate(
                    """() => window.composeCastDesigner.importSvg('<svg viewBox="0 0 24 24"><path d="M2 2 L22 2 L12 22 Z"/></svg>')""",
                )
                assertEquals(initial + 2, elementCount(), "Imported SVG path should add one element")
                assertTrue(page.locator("#code-json").inputValue().contains("status-card"))
                // Code: collapsed like the screen editor's, the same CodeMirror editor once opened, never takes focus.
                assertEquals(false, page.evaluate("() => document.getElementById('code-card').open"))
                assertEquals(false, page.evaluate("() => !!document.activeElement.closest('#code-card')"))
                page.click("#code-card > summary")
                assertThat(page.locator("#code-card .cm-json .CodeMirror")).isVisible()
                assertThat(page.locator("#code-card .CodeMirror-code")).containsText("status-card")
                assertEquals(false, page.evaluate("() => !!document.activeElement.closest('.cm-json')"))

                // Wait for debounced auto-save (600 ms) to persist the draft, then reload and verify.
                page.waitForFunction("() => document.querySelector('#status').textContent.includes('Draft saved')")
                page.reload()
                assertThat(page.locator("#stage svg")).isVisible()
                assertEquals(initial + 2, elementCount(), "Reloaded designer should restore saved elements")
            }
        }
    }

    @Test
    fun `Show params lists each layer's params and frames their elements, remembered on reload`() {
        val host = AdminTestHost()
        host.components.publish(
            "badge",
            """{"id":"badge","rcVersion":"1.0.0-alpha23","params":{"count":{"default":"5"},"bg":{"type":"color","default":"#FF5A00"}},
            "design":{"width":120,"height":40,"elements":[
            {"id":"r","name":"Background","type":"rect","w":120,"h":40,"fill":"{{params.bg}}"},
            {"id":"d","name":"Dot","type":"ellipse","w":8,"h":8,"fill":"#FF000000"},
            {"id":"t","type":"text","w":120,"h":40,"text":"Count {{params.count}}"}]}}""",
            by = "import",
        )
        AdminPlaywrightHarness(host).use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)
                page.navigate("/admin/apps/default/components/badge/design")
                val text = page.locator("#stage foreignObject div").first()
                val tags = page.locator("#layers .layer-params code")
                val frames = page.locator("#stage [data-param-frame]")
                assertThat(text).hasText("Count 5")
                assertThat(tags).hasCount(0)
                assertThat(frames).hasCount(0)

                page.check("#show-params")
                assertThat(text).hasText("Count 5") // the canvas keeps the defaults
                assertEquals(listOf("count", "bg"), tags.allInnerTexts()) // layers top-down: text, dot, background
                assertThat(frames).hasCount(2) // the dot uses no param

                page.reload()
                assertThat(page.locator("#show-params")).isChecked()
                assertThat(page.locator("#stage [data-param-frame]")).hasCount(2)
                page.uncheck("#show-params")
                assertThat(page.locator("#stage [data-param-frame]")).hasCount(0)
                assertEquals(null, host.components.get("badge")?.draftJson) // a view setting: nothing saved
            }
        }
    }

    @Test
    fun `selecting a layer on the Params tab frames the params it uses`() {
        val host = AdminTestHost()
        host.components.publish(
            "tag",
            """{"id":"tag","rcVersion":"1.0.0-alpha23","params":{"label":{"default":"New"},"bg":{"type":"color","default":"#FF5A00"},
            "unused":{"default":"x"}},"design":{"width":120,"height":40,"elements":[
            {"id":"r","name":"Background","type":"rect","w":120,"h":40,"fill":"{{params.bg}}"},
            {"id":"t","name":"Label","type":"text","w":120,"h":40,"text":"{{ params.label }}!"}]}}""",
            by = "import",
        )
        AdminPlaywrightHarness(host).use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)
                page.navigate("/admin/apps/default/components/tag/design")
                page.click("#tab-params")
                val used = page.locator("#pane-params .param.used")
                assertThat(used).hasCount(0)

                page.locator("#layers li", Page.LocatorOptions().setHasText("Label")).click()
                assertThat(used).hasCount(1)
                assertThat(used).hasAttribute("data-param", "label")

                page.locator("#layers li", Page.LocatorOptions().setHasText("Background")).click()
                assertThat(used).hasCount(1)
                assertThat(used).hasAttribute("data-param", "bg")
                assertEquals(null, host.components.get("tag")?.draftJson) // selecting saves nothing
            }
        }
    }

    @Test
    fun `the color picker offers the component's color params and the brand colors`() {
        val host = AdminTestHost()
        host.components.publish(
            "pill",
            """{"id":"pill","rcVersion":"1.0.0-alpha23","params":{"bg":{"type":"color","default":"#FF5A00"},
            "accent":{"type":"color"},"label":{"default":"New"}},"design":{"width":120,"height":40,"elements":[
            {"id":"r","name":"Background","type":"rect","w":120,"h":40,"fill":"#FF112233"}]}}""",
            by = "import",
        )
        AdminPlaywrightHarness(host).use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)
                page.navigate("/admin/apps/default/components/pill/design")
                page.locator("#layers li", Page.LocatorOptions().setHasText("Background")).click()
                val picker = page.locator("#props details.cc-picker").first()
                picker.locator("summary").click()
                val tokens = picker.locator(".cc-token-list[data-group=Params] button.cc-token")
                // Only color params; text params cannot be a color.
                assertEquals(
                    listOf("{{params.bg}}", "{{params.accent}}"),
                    tokens.all().map {
                        it.getAttribute("data-token")
                    },
                )
                tokens.first().click()
                assertEquals(
                    "{{params.bg}}",
                    page.evaluate("() => window.composeCastDesigner.definition().design.elements[0].fill"),
                )
                assertThat(page.locator("#props .color input[type=text]").first()).hasValue("{{params.bg}}")
                page.waitForCondition { host.components.get("pill")?.draftJson?.contains("{{params.bg}}") == true }

                // The app's brand colors come next, as {{brand.x}} (owner 2026-12-06).
                picker.locator("summary").click()
                val brand = picker.locator(".cc-token-list[data-group=Brand] button.cc-token")
                assertEquals(
                    listOf(
                        "primaryColor",
                        "secondaryColor",
                        "backgroundColor",
                        "surfaceColor",
                        "textColor",
                        "outlineColor",
                    )
                        .map { "{{brand.$it}}" },
                    brand.all().map { it.getAttribute("data-token") },
                )
                assertThat(brand.first()).containsText("Primary")
                brand.first().click()
                assertEquals(
                    "{{brand.primaryColor}}",
                    page.evaluate("() => window.composeCastDesigner.definition().design.elements[0].fill"),
                )
                page.waitForCondition {
                    host.components.get("pill")?.draftJson?.contains("{{brand.primaryColor}}") == true
                }
                if (System.getenv("PLAYWRIGHT_SCREENSHOTS") != null) {
                    picker.locator("summary").click()
                    page.screenshot(
                        com.microsoft.playwright.Page.ScreenshotOptions()
                            .setPath(
                                java.nio.file.Paths.get(System.getenv("PLAYWRIGHT_SCREENSHOTS"), "brand-picker.png"),
                            ),
                    )
                }
            }
        }
    }

    @Test
    fun `a params button next to Text and On tap lists the params of their type`() {
        val host = AdminTestHost()
        host.components.publish(
            "counter",
            """{"id":"counter","rcVersion":"1.0.0-alpha23","params":{"label":{"default":"Items"},
            "count":{"type":"number","default":"3"},"bg":{"type":"color","default":"#FF5A00"}},
            "design":{"width":120,"height":40,"elements":[
            {"id":"t","name":"Label","type":"text","w":120,"h":40,"text":"Total: "}]}}""",
            by = "import",
        )
        AdminPlaywrightHarness(host).use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)
                page.navigate("/admin/apps/default/components/counter/design")
                page.locator("#layers li", Page.LocatorOptions().setHasText("Label")).click()
                val pickers = page.locator("#props details.param-picker")
                assertThat(pickers).hasCount(2) // Text and On tap
                // No action params: the On tap button is greyed out.
                assertThat(pickers.nth(1)).hasAttribute("data-disabled", "true")
                assertThat(pickers.nth(0)).hasAttribute("data-disabled", "false")

                pickers.nth(0).locator("summary").click()
                val tokens = pickers.nth(0).locator("button.cc-token")
                assertThat(tokens).hasCount(2) // filled when the popover opens
                assertEquals(
                    listOf("{{params.label}}", "{{params.count}}"),
                    tokens.all().map {
                        it.getAttribute("data-token")
                    },
                )
                tokens.nth(1).click()
                assertEquals(
                    "Total: {{params.count}}",
                    page.evaluate("() => window.composeCastDesigner.definition().design.elements[0].text"),
                )
                page.waitForCondition {
                    host.components.get("counter")?.draftJson?.contains("Total: {{params.count}}") ==
                        true
                }
            }
        }
    }

    @Test
    fun `designer tabs switch between design and params, params show their name and a copyable usage`() {
        AdminPlaywrightHarness().use { env ->
            env.newContext().use { context ->
                context.grantPermissions(listOf("clipboard-read", "clipboard-write"))
                val page = context.newPage()
                env.loginAsAdmin(page)

                page.navigate("/admin/apps/default/components")
                page.fill("#id", "story-bubble")
                page.click("form[action='/admin/apps/default/components'] button[type=submit]")
                page.waitForURL("**/admin/apps/default/components/story-bubble/design")

                // Design (default): size presets + exact size, tools, canvas, AI; no Component panel.
                assertThat(page.locator("#size-presets")).isVisible()
                // The canvas size and its share of the screen; no component-wide corners (owner 2026-12-05).
                assertThat(page.locator("#size-props label")).hasText(
                    arrayOf("Design width", "Height", "Width"),
                )
                // Width: Fill (default, not written) / Wrap (exactly the design width; anchors off).
                assertThat(page.locator("button[data-width-mode=fill]")).hasAttribute("aria-pressed", "true")
                page.click("button[data-width-mode=wrap]")
                assertThat(page.locator("button[data-width-mode=wrap]")).hasAttribute("aria-pressed", "true")
                assertThat(page.locator("#size-props .size-hint")).containsText("exactly 360 dp wide")
                assertEquals(
                    "wrap",
                    page.evaluate("() => window.composeCastDesigner.definition().design.widthMode"),
                )
                page.click("button[data-width-mode=fill]")
                assertEquals(
                    null,
                    page.evaluate("() => window.composeCastDesigner.definition().design.widthMode ?? null"),
                )
                assertThat(page.locator("#tools")).isVisible()
                assertThat(page.locator("#stage svg")).isVisible()
                assertThat(page.locator("#ai")).isVisible()
                assertThat(page.locator("#component-props")).isHidden()

                // Params: the Component panel instead; layers, properties, publish, code, history stay.
                page.click("#tab-params")
                assertThat(page.locator("#tab-params")).hasAttribute("aria-selected", "true")
                assertThat(page.locator("#component-props")).isVisible()
                for (hidden in listOf("#size-presets", "#size-props", "#tools", "#stage", "#ai")) {
                    assertThat(page.locator(hidden)).isHidden()
                }
                for (shown in listOf("#layers", "#props", "#publish-form", "#code", "#history")) {
                    assertThat(page.locator(shown)).isVisible()
                }
                page.reload() // #params keeps the tab
                assertThat(page.locator("#component-props")).isVisible()
                assertThat(page.locator("#stage")).isHidden()

                page.fill("input[placeholder='new param name']", "title")
                page.click(".props .color:has(input[placeholder='new param name']) button")

                // One usage pattern next to the Params heading (with its debug ID), not a Usage field per param.
                assertThat(page.locator(".params-head h2")).containsText("Params")
                assertThat(page.locator(".params-usage code")).hasText("{{params.name}}")
                val param = page.locator("#component-params .param").first()
                assertThat(param.locator(".param-name code")).hasText("title")
                assertThat(param.locator(".param-name")).hasAttribute("title", "{{params.title}}")
                assertThat(param.locator("label", Locator.LocatorOptions().setHasText("Usage"))).hasCount(0)
                assertThat(param.locator("label", Locator.LocatorOptions().setHasText("Type"))).isVisible()
                assertThat(param.locator("label", Locator.LocatorOptions().setHasText("Default"))).isVisible()
                assertThat(
                    param.locator("label", Locator.LocatorOptions().setHasText("Description")),
                ).isVisible()

                if (System.getenv("PLAYWRIGHT_SCREENSHOTS") != null) { // look at the tabs and the params list
                    page.fill("input[placeholder='new param name']", "accent")
                    page.click(".props .color:has(input[placeholder='new param name']) button")
                    page.screenshot(
                        com.microsoft.playwright.Page.ScreenshotOptions()
                            .setPath(
                                java.nio.file.Paths.get(System.getenv("PLAYWRIGHT_SCREENSHOTS"), "designer-params.png"),
                            )
                            .setFullPage(true),
                    )
                }

                // Back to Design: the canvas returns.
                page.click("#tab-design")
                assertThat(page.locator("#stage svg")).isVisible()
                // The canvas is the checkerboard (no white sheet), and no component-wide corners are added.
                assertThat(page.locator("#stage svg rect[data-bg]")).hasAttribute("fill", "url(#canvas-checker)")
                val design = page.evaluate("() => JSON.stringify(window.composeCastDesigner.definition().design)")
                assertFalse("cornerRadius" in (design as String), design)
                assertThat(page.locator("#component-props")).isHidden()
            }
        }
    }

    @Test
    fun `AI chat applies generated changes automatically and can undo them`() {
        val host = AdminTestHost().apply {
            serverSettings[AppKeys.AI_PROVIDER] = "ollama"
            serverSettings[AppKeys.AI_BASE_URL] = "http://localhost:11434"
            serverSettings[AppKeys.AI_MODEL] = "test-model"
        }
        AdminPlaywrightHarness(host).use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)
                page.navigate("/admin/apps/default/components")
                page.fill("#id", "status-card")
                page.click("form[action='/admin/apps/default/components'] button[type=submit]")
                page.waitForURL("**/admin/apps/default/components/status-card/design")

                val messages = page.locator("#ai-messages")
                assertThat(messages).isVisible()
                assertEquals("", messages.textContent().orEmpty().trim(), "The chat display starts empty")
                assertThat(page.locator("#ai-prompt")).isVisible()

                page.evaluate(
                    """() => {
                      const originalFetch = window.fetch.bind(window);
                      let generation = 0;
                      window.fetch = async (input, init) => {
                        if (String(input).includes("/ai/chat")) {
                          const request = JSON.parse(init.body);
                          const current = JSON.parse(request.currentJson);
                          const generated = { ...current, title: "AI generated title " + (++generation) };
                          return new Response(JSON.stringify({
                            reply: "Updated the component title.",
                            json: JSON.stringify(generated),
                            problems: []
                          }), { status: 200, headers: { "Content-Type": "application/json" } });
                        }
                        return originalFetch(input, init);
                      };
                    }""",
                )
                page.fill("#ai-prompt", "Change the title")
                page.press("#ai-prompt", "Enter")
                val assistantMessage = page.locator("#ai-messages .ai-msg-assistant").first()
                assertThat(assistantMessage).isVisible()
                val undoButton = assistantMessage.locator("button")
                assertEquals("Wycofaj", undoButton.textContent().orEmpty().trim())
                assertEquals(
                    "AI generated title 1",
                    page.evaluate("() => window.composeCastDesigner.definition().title") as String,
                )

                page.fill("#ai-prompt", "Refine the title")
                page.press("#ai-prompt", "Enter")
                assertTrue(undoButton.isDisabled(), "Only the latest chat message may be undone")
                val latestAssistant = page.locator("#ai-messages .ai-msg-assistant").nth(1)
                assertThat(latestAssistant).isVisible()
                val latestUndo = latestAssistant.locator("button.ai-undo")
                assertFalse(latestUndo.isDisabled())
                assertEquals(
                    "AI generated title 2",
                    page.evaluate("() => window.composeCastDesigner.definition().title") as String,
                )

                latestUndo.click()
                assertEquals(
                    "AI generated title 1",
                    page.evaluate("() => window.composeCastDesigner.definition().title") as String,
                )
                assertEquals("Wycofano ✓", latestUndo.textContent().orEmpty().trim())
                assertTrue(undoButton.isDisabled())
                assertEquals(0, page.locator("#ai-messages button:has-text('Apply to component')").count())

                page.evaluate("document.querySelector('#ai-messages').textContent = 'Old message'")
                page.click("#ai-clear")
                assertEquals(
                    "",
                    messages.textContent().orEmpty().trim(),
                    "Clearing chat should leave the display empty",
                )
            }
        }
    }

    @Test
    fun `templates page imports and publishes bundled template screens`() {
        AdminPlaywrightHarness().use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)

                page.navigate("/admin/apps/default/templates")
                // Apply the first bundled template card.
                val firstForm = page.locator("form[action^='/admin/apps/default/templates/']").first()
                assertThat(firstForm).isVisible()
                firstForm.locator("button[type=submit]").click()
                page.waitForLoadState()

                assertThat(page.locator("#applied")).isVisible()
                assertTrue(env.host.screens.list().isNotEmpty(), "Template should create draft screens")

                page.locator("#applied form[action$='/publish'] button[type=submit]").click()
                page.waitForLoadState()
                assertTrue(env.host.screens.live().isNotEmpty(), "Publishing template should make screens live")
            }
        }
    }

    @Test
    fun `admin creates a user, grants editor on an app via users page, and the user can log in`() {
        AdminPlaywrightHarness().use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)

                page.navigate("/admin/users")
                page.fill("#new-email", "editor@example.com")
                // Server roles are viewer or admin (ADR 0062 §8): editing is granted per app.
                assertEquals(0, page.locator("#new-role option[value='editor']").count())
                page.selectOption("#new-role", "viewer")
                // Exercise the client-side password generator button too.
                page.click("button[data-gen-pw='new-password']")
                val generatedPassword = page.locator("#new-password").inputValue()
                assertTrue(generatedPassword.length >= 12, "Generated password must satisfy minimum length")

                page.click("form[action='/admin/users'] button[type=submit]")
                page.waitForLoadState()
                assertTrue(page.content().contains("editor@example.com"))
                val appAccess = page.locator("select[aria-label='Role on default for editor@example.com']")
                appAccess.selectOption("editor")
                appAccess.locator("xpath=ancestor::form").locator("button[type=submit]").click()
                page.waitForLoadState()
                assertEquals(
                    "editor",
                    page.locator("select[aria-label='Role on default for editor@example.com']").inputValue(),
                )

                // Log in as the new editor in a separate browser context.
                env.newContext().use { editorContext ->
                    val editorPage = editorContext.newPage()
                    env.loginAs(editorPage, "editor@example.com", generatedPassword)
                    assertTrue(editorPage.url().contains("/admin/"))
                }
            }
        }
    }

    @Test
    fun `settings debug mode enables copyable ai reference ids`() {
        AdminPlaywrightHarness().use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)

                page.navigate("/admin/server")
                assertEquals(0, page.locator("button.ui-id-btn[data-ui-id]").count())

                page.check("#developer input[name='debugMode']")
                page.click("#developer button[type=submit]")
                page.waitForLoadState()

                assertTrue(
                    page.locator("button.ui-id-btn[data-ui-id]").count() > 0,
                    "Enabling debug mode should render AI reference ID buttons",
                )

                // Page styles must not squash them: each one keeps its 22px box and a visible icon,
                // e.g. the designer's Size ID inside the `.tools` row (owner 2026-12-05: an empty square).
                page.navigate("/admin/apps/default/components")
                page.fill("#id", "debug-card")
                page.click("form[action='/admin/apps/default/components'] button[type=submit]")
                page.waitForURL("**/admin/apps/default/components/debug-card/design")
                val sizeId = page.locator("button.ui-id-btn[data-ui-id='admin:designer.size']")
                assertThat(sizeId).isVisible()
                val button = assertNotNull(sizeId.boundingBox())
                val icon = assertNotNull(sizeId.locator("svg.icon-link").boundingBox())
                assertEquals(22.0, button.width, 0.5)
                assertEquals(13.0, icon.width, 0.5)
            }
        }
    }
}
