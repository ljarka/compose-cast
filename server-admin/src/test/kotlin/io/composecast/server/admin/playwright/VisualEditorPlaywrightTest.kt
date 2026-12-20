package io.composecast.server.admin.playwright

import com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat
import com.microsoft.playwright.options.FilePayload
import io.composecast.protocol.Component
import io.composecast.protocol.ScreenDefinition
import io.composecast.protocol.ScreenJson
import io.composecast.server.admin.AdminTestHost
import io.composecast.server.admin.AiChatMessage
import io.composecast.server.admin.AppKeys
import io.composecast.server.admin.ComponentAiClient
import io.composecast.server.admin.PhoneRenderer
import io.composecast.server.admin.Role
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Browser E2E tests for screen editing: visual editor properties & structure, JSON validation,
 * revision history/rollback, and viewer read-only permissions.
 */
class VisualEditorPlaywrightTest {
    @Test
    fun `AI screen assistant saves a draft that can be undone without publishing`() {
        val host = AdminTestHost()
        val original = ScreenJson.encode(
            ScreenDefinition(id = "ai-screen", title = "Original", components = listOf(Component.Text("Old"))),
        )
        val generated = """
            {"title":"Generated screen","components":[{"type":"column","children":[{"type":"text","text":"New layout"}]}]}
        """.trimIndent()
        host.serverSettings[AppKeys.AI_PROVIDER] = "ollama"
        host.serverSettings[AppKeys.AI_BASE_URL] = "http://ai.example.com"
        host.serverSettings[AppKeys.AI_MODEL] = "test-model"
        host.screens.publish("ai-screen", original, by = "import")
        val aiClient = ComponentAiClient { _, _, _ ->
            200 to buildJsonObject {
                put("message", buildJsonObject { put("content", "Created it:\n```json\n$generated\n```") })
            }.toString()
        }
        AdminPlaywrightHarness(host, aiClient).use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)
                page.navigate("/admin/apps/default/screens/ai-screen/visual")
                assertThat(page.locator("#screen-ai-prompt")).isVisible()
                page.fill("#screen-ai-prompt", "Create a screen with a column")
                page.waitForResponse(
                    { it.url().contains("/visual/ai/chat") && it.request().method() == "POST" },
                ) {
                    page.click("#screen-ai-send")
                }
                page.waitForLoadState()

                val draft = assertNotNull(host.screens.get("ai-screen")?.draftJson)
                assertTrue(draft.contains("Generated screen"))
                assertTrue(draft.contains("New layout"))
                assertEquals(original, host.screens.live()["ai-screen"])
                assertThat(page.locator("button.ai-undo")).isVisible()
                assertThat(page.locator(".tree")).containsText("column")

                page.waitForResponse(
                    { it.url().contains("/visual/ai/undo") && it.request().method() == "POST" },
                ) {
                    page.click("button.ai-undo")
                }
                page.waitForLoadState()
                assertNull(host.screens.get("ai-screen")?.draftJson)
                assertEquals(original, host.screens.live()["ai-screen"])
            }
        }
    }

    @Test
    fun `AI screen assistant sends an attached inspiration image`() {
        val host = AdminTestHost()
        val original = ScreenJson.encode(
            ScreenDefinition(id = "img-screen", title = "Original", components = listOf(Component.Text("Old"))),
        )
        val generated = """
            {"title":"From image","components":[{"type":"column","children":[{"type":"text","text":"Inspired"}]}]}
        """.trimIndent()
        host.serverSettings[AppKeys.AI_PROVIDER] = "openai"
        host.serverSettings[AppKeys.AI_BASE_URL] = "http://ai.example.com/v1"
        host.serverSettings[AppKeys.AI_MODEL] = "vision-model"
        host.screens.publish("img-screen", original, by = "import")
        var sentBody = ""
        val aiClient = ComponentAiClient { _, _, body ->
            sentBody = body
            200 to buildJsonObject {
                put(
                    "choices",
                    kotlinx.serialization.json.buildJsonArray {
                        add(
                            buildJsonObject {
                                put("message", buildJsonObject { put("content", "```json\n$generated\n```") })
                            },
                        )
                    },
                )
            }.toString()
        }
        val tinyPng = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
            0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
            0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15, 0xC4.toByte(),
            0x89.toByte(), 0x00, 0x00, 0x00, 0x0A, 0x49, 0x44, 0x41,
            0x54, 0x78, 0x9C.toByte(), 0x63, 0x00, 0x01, 0x00, 0x00,
            0x05, 0x00, 0x01, 0x0D, 0x0A, 0x2D, 0xB4.toByte(), 0x00,
            0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44, 0xAE.toByte(),
            0x42, 0x60, 0x82.toByte(),
        )
        AdminPlaywrightHarness(host, aiClient).use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)
                page.navigate("/admin/apps/default/screens/img-screen/visual")
                page.setInputFiles("#screen-ai-image", FilePayload("inspo.png", "image/png", tinyPng))
                assertThat(page.locator("#screen-ai-image-preview")).isVisible()
                page.waitForResponse(
                    { it.url().contains("/visual/ai/chat") && it.request().method() == "POST" },
                ) {
                    page.click("#screen-ai-send")
                }
                page.waitForLoadState()

                assertTrue(sentBody.contains("data:image/png;base64,"), "AI request should include base64 image")
                assertThat(page.locator("#screen-ai-messages img.ai-msg-img")).isVisible()
                val draft = assertNotNull(host.screens.get("img-screen")?.draftJson)
                assertTrue(draft.contains("From image"))
            }
        }
    }

    @Test
    fun `a selected custom component is named in the tree and panel and links to its designer`() {
        val host = AdminTestHost()
        host.components.publish(
            "story-bubble",
            """{"id":"story-bubble","rcVersion":"${io.composecast.server.sdk.CustomComponents.RC_VERSION}",
            "design":{"width":80,"height":80,"elements":[{"id":"bg","type":"ellipse","w":80,"h":80,"fill":"#FF112233"}]}}""",
            by = "import",
        )
        host.screens.publish(
            "stories",
            ScreenJson.encode(ScreenDefinition(id = "stories", components = listOf(Component.Custom("story-bubble")))),
            by = "import",
        )
        AdminPlaywrightHarness(host).use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)
                page.navigate("/admin/apps/default/screens/stories/visual?node=components.0")
                assertThat(page.locator(".tree a[aria-current=true] code")).hasText("custom (story-bubble)")
                assertThat(page.locator(".card-title h2")).containsText("custom (story-bubble)")
                page.click("a.component-link")
                page.waitForURL("**/admin/apps/default/components/story-bubble/design")
            }
        }
    }

    @Test
    fun `AI screen assistant creates new custom components and removes them on undo`() {
        val host = AdminTestHost()
        val original = ScreenJson.encode(
            ScreenDefinition(id = "custom-ai", title = "Original", components = listOf(Component.Text("Old"))),
        )
        val generated = """
            {
              "title": "Dashboard",
              "newComponents": [
                {
                  "id": "metric-tile",
                  "title": "Metric Tile",
                  "version": 1,
                  "rcVersion": "${io.composecast.server.sdk.CustomComponents.RC_VERSION}",
                  "minApiLevel": 8,
                  "params": { "value": { "type": "text", "default": "42" } },
                  "design": {
                    "width": 360,
                    "height": 100,
                    "cornerRadius": 12,
                    "elements": [
                      { "id": "bg", "type": "rect", "x": 0, "y": 0, "w": 360, "h": 100, "anchor": "stretch", "fill": "#1E293B", "radius": 12 },
                      { "id": "val", "type": "text", "x": 16, "y": 28, "w": 200, "h": 40, "text": "{{params.value}}", "fontSize": 28, "fill": "#FFFFFF" }
                    ]
                  }
                }
              ],
              "components": [
                { "type": "custom", "component": "metric-tile", "args": { "value": "99%" } }
              ]
            }
        """.trimIndent()
        host.serverSettings[AppKeys.AI_PROVIDER] = "ollama"
        host.serverSettings[AppKeys.AI_BASE_URL] = "http://ai.example.com"
        host.serverSettings[AppKeys.AI_MODEL] = "test-model"
        host.screens.publish("custom-ai", original, by = "import")
        val aiClient = ComponentAiClient { _, _, _ ->
            200 to buildJsonObject {
                put("message", buildJsonObject { put("content", "Built it:\n```json\n$generated\n```") })
            }.toString()
        }
        AdminPlaywrightHarness(host, aiClient).use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)
                page.navigate("/admin/apps/default/screens/custom-ai/visual")
                page.fill("#screen-ai-prompt", "Create a dashboard with a metric tile")
                page.waitForResponse(
                    { it.url().contains("/visual/ai/chat") && it.request().method() == "POST" },
                ) {
                    page.click("#screen-ai-send")
                }
                page.waitForLoadState()

                assertTrue(host.components.live().containsKey("metric-tile"))
                assertThat(
                    page.locator("#screen-ai-messages a[href='/admin/apps/default/components/metric-tile/design']"),
                ).isVisible()

                page.waitForResponse(
                    { it.url().contains("/visual/ai/undo") && it.request().method() == "POST" },
                ) {
                    page.click("button.ai-undo")
                }
                page.waitForLoadState()
                assertNull(host.components.get("metric-tile"))
                assertNull(host.screens.get("custom-ai")?.draftJson)
            }
        }
    }

    @Test
    fun `AI image generator on Image component fills URL and previews generated image`() {
        val host = AdminTestHost()
        val original = ScreenJson.encode(
            ScreenDefinition(
                id = "hero-img",
                title = "Hero",
                components = listOf(Component.Image(url = "https://example.com/old.png", alt = "")),
            ),
        )
        host.serverSettings[AppKeys.AI_IMAGE_PROVIDER] = "openai"
        host.serverSettings[AppKeys.AI_IMAGE_BASE_URL] = "http://img.example.com/v1"
        host.serverSettings[AppKeys.AI_IMAGE_MODEL] = "gpt-image-1"
        host.screens.publish("hero-img", original, by = "import")

        val tinyPng = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
            0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
            0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15, 0xC4.toByte(),
            0x89.toByte(), 0x00, 0x00, 0x00, 0x0A, 0x49, 0x44, 0x41,
            0x54, 0x78, 0x9C.toByte(), 0x63, 0x00, 0x01, 0x00, 0x00,
            0x05, 0x00, 0x01, 0x0D, 0x0A, 0x2D, 0xB4.toByte(), 0x00,
            0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44, 0xAE.toByte(),
            0x42, 0x60, 0x82.toByte(),
        )
        val b64 = java.util.Base64.getEncoder().encodeToString(tinyPng)
        val imageAi = io.composecast.server.admin.ImageAiClient(
            transport = io.composecast.server.admin.AiHttpTransport { _, _, _ ->
                200 to buildJsonObject {
                    put(
                        "data",
                        kotlinx.serialization.json.buildJsonArray {
                            add(buildJsonObject { put("b64_json", b64) })
                        },
                    )
                }.toString()
            },
        )
        AdminPlaywrightHarness(host, imageAiClient = imageAi).use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)
                page.navigate("/admin/apps/default/screens/hero-img/visual?node=components.0")
                assertThat(page.locator("#image-ai-prompt")).isVisible()
                page.fill("#image-ai-prompt", "Minimalist sunset icon")
                page.waitForResponse(
                    { it.url().contains("/admin/apps/default/media/generate") && it.request().method() == "POST" },
                ) {
                    page.click("#image-ai-generate")
                }
                assertThat(page.locator("#image-ai-preview")).isVisible()
                val newUrl = page.locator("#f-url").inputValue()
                assertTrue(newUrl.startsWith("/media/img-"), "Expected /media/img-... URL, was $newUrl")
                assertEquals("Minimalist sunset icon", page.locator("#f-alt").inputValue())
            }
        }
    }

    @Test
    fun `visual editor edits component text and saves draft`() {
        AdminPlaywrightHarness().use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)

                page.navigate("/admin/apps/default/screens")
                page.fill("#id", "profile")
                page.fill("#title", "Profile")
                page.click("form[action='/admin/apps/default/screens'] button[type=submit]")
                page.waitForURL("**/admin/apps/default/screens/profile**")

                page.navigate("/admin/apps/default/screens/profile/visual")
                page.selectOption("select[name='type']", "text")
                page.click("button[name='op'][value='add-end']")
                page.waitForLoadState()

                // The newly added text node is selected; edit its text field and save.
                val textInput = page.locator("#f-text").first()
                assertThat(textInput).isVisible()
                textInput.fill("Hello from Playwright")
                page.waitForResponse(
                    {
                        it.url().contains(
                            "/admin/apps/default/screens/profile/visual",
                        ) && it.request().method() == "POST"
                    },
                ) {
                    page.click("#code-card > summary")
                    page.click("button[type=submit]:has-text('Save draft')")
                }

                val draft = assertNotNull(env.host.screens.get("profile")?.draftJson)
                assertTrue(draft.contains("Hello from Playwright"), "Saved draft should contain updated text")
            }
        }
    }

    @Test
    fun `component tree levels collapse, stay collapsed after reload and expand for the selection`() {
        val host = AdminTestHost()
        val json = """
            {"title":"Tree","components":[
              {"type":"column","children":[{"type":"row","children":[{"type":"text","text":"Deep"}]}]},
              {"type":"text","text":"Sibling"}
            ]}
        """.trimIndent()
        host.screens.publish("tree", json, by = "import")
        AdminPlaywrightHarness(host).use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)
                page.navigate("/admin/apps/default/screens/tree/visual")
                val column = page.locator(".tree-row[data-node='components.0']")
                val row = page.locator(".tree-row[data-node='components.0.children.0']")
                val deep = page.locator(".tree-row[data-node='components.0.children.0.children.0']")
                val sibling = page.locator(".tree-row[data-node='components.1']")
                assertThat(deep).isVisible()
                assertThat(sibling.locator(".tree-toggle")).hasCount(0)

                column.locator(".tree-toggle").click()
                assertThat(column.locator(".tree-toggle")).hasAttribute("aria-expanded", "false")
                assertThat(row).isHidden()
                assertThat(deep).isHidden()
                assertThat(sibling).isVisible()

                // Remembered per screen across reloads.
                page.reload()
                assertThat(row).isHidden()

                column.locator(".tree-toggle").click()
                assertThat(row).isVisible()
                assertThat(deep).isVisible()

                page.click(".tree-all[data-collapse='true']")
                assertThat(row).isHidden()
                assertThat(sibling).isVisible()
                page.click(".tree-all[data-collapse='false']")
                assertThat(deep).isVisible()

                // A selected node's ancestors are expanded even if they were collapsed.
                page.click(".tree-all[data-collapse='true']")
                page.navigate("/admin/apps/default/screens/tree/visual?node=components.0.children.0.children.0")
                assertThat(deep).isVisible()
                assertThat(row).isVisible()
            }
        }
    }

    @Test
    fun `phone preview frames the selected component and keeps the frame when the theme changes`() {
        val host = AdminTestHost()
        host.screens.publish("framed", """{"title":"F","components":[{"type":"text","text":"Hi"}]}""", by = "import")
        val requested = java.util.concurrent.CopyOnWriteArrayList<String>()
        val renderer = PhoneRenderer { document -> PNG_1X1.also { requested += document.decodeToString() } }
        AdminPlaywrightHarness(host, phoneRenderer = renderer).use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)
                page.navigate("/admin/apps/default/screens/framed/visual?node=components.0")
                val img = page.locator("#screen-phone-img")
                val overlay = page.locator("#phone-overlay")
                assertThat(img).not().hasAttribute("src", java.util.regex.Pattern.compile("node="))
                assertThat(overlay).hasAttribute("data-selected", "components.0")

                page.click(".preview-theme button[data-preview-mode='dark']")
                assertThat(img).hasAttribute("src", java.util.regex.Pattern.compile("theme=dark"))
                assertThat(img).not().hasAttribute("src", java.util.regex.Pattern.compile("node="))
                assertThat(overlay).hasAttribute("data-selected", "components.0")

                // The screen node: no selected component in the overlay.
                page.navigate("/admin/apps/default/screens/framed/visual?node=")
                assertThat(overlay).hasAttribute("data-selected", "")
            }
        }
    }

    @Test
    fun `json editor rejects invalid json then publishes and rolls back`() {
        AdminPlaywrightHarness().use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)

                page.navigate("/admin/apps/default/screens")
                page.fill("#id", "feed")
                page.fill("#title", "Feed v1")
                page.click("form[action='/admin/apps/default/screens'] button[type=submit]")
                page.waitForURL("**/admin/apps/default/screens/feed**")

                // Publish v1.
                page.navigate("/admin/apps/default/screens/feed")
                page.click("button[formaction='/admin/apps/default/screens/feed/publish']")
                page.waitForLoadState()
                val v1Json = assertNotNull(env.host.screens.live()["feed"])

                // Submitting broken JSON shows problems and does not overwrite live.
                page.click("#code-card > summary")
                setCode(page, "{ not valid json")
                page.click("form[action='/admin/apps/default/screens/feed'] button[type=submit]:has-text('Save draft')")
                page.waitForLoadState()
                assertTrue(page.locator("#problems").innerText().isNotBlank(), "Invalid JSON should display problems")
                assertEquals(v1Json, env.host.screens.live()["feed"])

                // Publish v2 with updated title.
                val v2Json = v1Json.replace("Feed v1", "Feed v2")
                setCode(page, v2Json)
                page.click("button[formaction='/admin/apps/default/screens/feed/publish']")
                page.waitForLoadState()
                assertTrue(env.host.screens.live()["feed"]!!.contains("Feed v2"))

                // Roll back to v1 via the history table button.
                page.locator(
                    "form[action='/admin/apps/default/screens/feed/rollback'] button[type=submit]",
                ).last().click()
                page.waitForLoadState()
                assertTrue(env.host.screens.live()["feed"]!!.contains("Feed v1"))
            }
        }
    }

    @Test
    fun `code editor formats, shows where the cursor is, selects blocks and keeps the form in step`() {
        AdminPlaywrightHarness().use { env ->
            val compact = """{"id":"feed","title":"Feed","components":[{"type":"column","children":""" +
                """[{"type":"text","text":"Hello"},{"type":"row","spacing":8,"children":[{"type":"text","text":"A"}]}]}]}"""
            // Stored pretty-printed but with the row on one line, so Format has something to do.
            env.host.screens.saveDraft(
                "feed",
                compact.replace("{\"id\"", "{\n\"id\"").replace(",\"components\"", ",\n\"components\""),
            )
            env.newContext().use { context ->
                context.grantPermissions(listOf("clipboard-read", "clipboard-write"))
                val page = context.newPage()
                env.loginAsAdmin(page)
                page.navigate("/admin/apps/default/screens/feed/visual?node=components.0.children.1")
                val code = page.locator(".cm-json .CodeMirror")
                // The code card starts collapsed; opening it is remembered for the next page.
                assertThat(code).isHidden()
                page.click("#code-card > summary")
                assertThat(code).isVisible()
                page.navigate("/admin/apps/default/screens/feed/visual?node=components.0.children.1")
                assertThat(code).isVisible()
                // Selecting a node in the tree must not scroll the page down to the code.
                page.waitForTimeout(300.0)
                assertEquals(0, (page.evaluate("window.scrollY") as Number).toInt(), "the page stays at the top")
                assertTrue(page.locator("#json").isHidden, "the textarea is replaced by the editor")
                // CodeMirror's stylesheet is allowed by the CSP (without it the gutter is not positioned).
                assertEquals(
                    "absolute",
                    page.evaluate("getComputedStyle(document.querySelector('.CodeMirror-gutters')).position"),
                )

                assertTrue(
                    page.locator(".CodeMirror-foldgutter-open").count() > 0,
                    "the gutter shows fold markers from the start",
                )

                // The tree's selection opens the code at that node: the breadcrumb says where, and links back.
                val crumbs = page.locator(".code-path")
                assertThat(crumbs).containsText("components")
                assertThat(crumbs).containsText("1 (row)")
                assertThat(
                    crumbs.locator("a"),
                ).hasAttribute("href", "/admin/apps/default/screens/feed/visual?node=components.0.children.1")

                // Format indents with 2 spaces; the form field follows.
                page.click(".code-tools button:has-text('Format')")
                val formatted = page.evaluate("document.getElementById('json').value") as String
                assertTrue(formatted.contains("\n  \"components\": ["), formatted)

                // Select block = the row object, as valid JSON; copy puts it on the clipboard.
                page.evaluate(
                    "(() => { const cm = document.getElementById('json').composeCastEditor;" +
                        " cm.setCursor(cm.posFromIndex(cm.getValue().indexOf('\"spacing\"'))); })()",
                )
                page.click(".code-tools button:has-text('Select block')")
                val selected = page.evaluate(
                    "document.getElementById('json').composeCastEditor.getSelection()",
                ) as String
                val row = kotlinx.serialization.json.Json.parseToJsonElement(
                    selected,
                ) as kotlinx.serialization.json.JsonObject
                assertEquals("\"row\"", row["type"].toString())
                page.click(".code-tools button:has-text('Copy block')")
                assertThat(page.locator(".code-msg")).containsText("Copied")
                assertEquals(selected, page.evaluate("navigator.clipboard.readText()"))

                // Collapse all folds every block below the root.
                page.click(".code-tools button:has-text('Collapse all')")
                assertTrue(page.locator(".CodeMirror-foldmarker").count() > 0, "blocks are folded")
                assertThat(page.locator(".CodeMirror-foldmarker").first()).hasText(" 1 item ")
                page.click(".code-tools button:has-text('Expand all')")
                assertEquals(0, page.locator(".CodeMirror-foldmarker").count())

                // Typing in the editor reaches the saved draft.
                page.evaluate(
                    "(() => { const cm = document.getElementById('json').composeCastEditor;" +
                        " cm.setCursor(cm.posFromIndex(cm.getValue().indexOf('Feed') + 4)); cm.focus(); })()",
                )
                page.keyboard().type(" v2")
                page.click("form[action='/admin/apps/default/screens/feed'] button[type=submit]:has-text('Save draft')")
                page.waitForLoadState()
                assertTrue(env.host.screens.get("feed")!!.draftJson!!.contains("Feed v2"), "typed text is saved")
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

                page.navigate("/admin/apps/default/screens")
                assertEquals(
                    0,
                    page.locator("form[action='/admin/apps/default/screens']").count(),
                    "Viewer cannot create screens",
                )
                assertEquals(0, page.locator("a[href='/admin/users']").count(), "Viewer cannot see Users nav link")

                page.navigate("/admin/apps/default/screens/news")
                assertEquals(0, page.locator("button[formaction='/admin/apps/default/screens/news/publish']").count())
                assertTrue(page.locator("#json").getAttribute("readonly") != null, "Viewer textarea must be readonly")
            }
        }
    }

    @Test
    fun `modifier width and height placeholders show effective defaults in column vs row`() {
        val host = AdminTestHost()
        val screenJson = ScreenJson.encode(
            ScreenDefinition(
                id = "defaults",
                title = "Defaults",
                components = listOf(
                    Component.Text("In root"),
                    Component.Row(children = listOf(Component.Text("In row"))),
                ),
            ),
        )
        host.screens.publish("defaults", screenJson, by = "import")
        AdminPlaywrightHarness(host).use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)

                page.navigate("/admin/apps/default/screens/defaults/visual?node=components.0")
                assertEquals("default: fill", page.locator("input[name='modifier.width']").getAttribute("placeholder"))
                assertEquals("default: wrap", page.locator("input[name='modifier.height']").getAttribute("placeholder"))

                page.navigate("/admin/apps/default/screens/defaults/visual?node=components.1.children.0")
                assertEquals("default: wrap", page.locator("input[name='modifier.width']").getAttribute("placeholder"))
                assertEquals("default: wrap", page.locator("input[name='modifier.height']").getAttribute("placeholder"))
            }
        }
    }

    @Test
    fun `repeat Items typed as a bare path saves, and a refused value says why`() {
        val host = AdminTestHost()
        val screenJson = """
            {"id":"rep","title":"Rep","data":{"items":{"url":"https://example.com/a"},"products":{"url":"https://example.com/a"}},
             "components":[{"type":"repeat","items":"items","template":[{"type":"text","text":"{{item.title}}"}]}]}
        """.trimIndent()
        host.screens.publish("rep", screenJson, by = "import")
        AdminPlaywrightHarness(host).use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)
                page.navigate("/admin/apps/default/screens/rep/visual?node=components.0")
                val status = page.locator("#autosave-status")

                page.locator("[name='items']").fill("nope.items")
                assertThat(status).containsText("Not saved:")
                assertThat(status).containsText("nope")

                page.locator("[name='items']").fill("products.items")
                assertThat(status).hasText("Saved")
                val draft = assertNotNull(host.screens.get("rep")?.draftJson)
                assertTrue(draft.contains("\"items\": \"products.items\""), draft)
            }
        }
    }

    @Test
    fun `repeat Items offers the data's lists and a list chip sets the path`() {
        val host = AdminTestHost()
        host.apiResponses["https://example.com/shop"] =
            """{"items":[{"title":"A","tags":["x"]}],"meta":{"pages":[1,2]}}"""
        val screenJson = """
            {"id":"lists","title":"Lists","data":{"shop":{"url":"https://example.com/shop"}},
             "components":[{"type":"repeat","items":"shop.items","template":[{"type":"text","text":"{{item.title}}"}]}]}
        """.trimIndent()
        host.screens.publish("lists", screenJson, by = "import")
        AdminPlaywrightHarness(host).use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)
                page.navigate("/admin/apps/default/screens/lists/visual?node=components.0")
                val options = page.locator("#f-items-lists option")
                assertThat(options).hasCount(2)
                assertEquals(listOf("shop.items", "shop.meta.pages"), options.all().map { it.getAttribute("value") })
                assertEquals("f-items-lists", page.locator("#f-items").getAttribute("list"))

                page.locator("#f-items").fill("")
                page.click("text=Show fields from the data")
                page.waitForResponse({ it.url().contains("/autosave") || it.request().method() == "POST" }) {
                    page.locator("#f-items").focus()
                    page.locator("[data-binding='{{shop.meta.pages}}']").click()
                }
                assertEquals("shop.meta.pages", page.locator("#f-items").inputValue())
                assertThat(page.locator("#autosave-status")).hasText("Saved")
                assertTrue(
                    assertNotNull(host.screens.get("lists")?.draftJson).contains("\"items\": \"shop.meta.pages\""),
                )
            }
        }
    }

    @Test
    fun `a long data source address does not widen the form over the tree`() {
        val host = AdminTestHost()
        val longUrl = "https://gist.githubusercontent.com/someone/" + "0123456789abcdef".repeat(8) + "/raw/" +
            "fedcba9876543210".repeat(5) + "/gistfile1.txt"
        val screenJson = """
            {"id":"long","title":"Long","data":{"items":{"url":"$longUrl"}},
             "components":[{"type":"repeat","items":"items.items","template":[{"type":"text","text":"{{item.title}}"}]}]}
        """.trimIndent()
        host.screens.publish("long", screenJson, by = "import")
        AdminPlaywrightHarness(host).use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                page.setViewportSize(1280, 800)
                env.loginAsAdmin(page)
                for (node in listOf("", "data.items", "components.0")) {
                    page.navigate("/admin/apps/default/screens/long/visual?node=$node")
                    if (System.getenv("PLAYWRIGHT_SCREENSHOTS") != null) {
                        page.screenshot(
                            com.microsoft.playwright.Page.ScreenshotOptions()
                                .setPath(
                                    java.nio.file.Paths.get(
                                        System.getenv("PLAYWRIGHT_SCREENSHOTS"),
                                        "${node.ifEmpty {
                                            "screen"
                                        }}.png",
                                    ),
                                )
                                .setFullPage(true),
                        )
                    }
                    val tree = assertNotNull(page.locator("nav.tree").boundingBox())
                    val panel = assertNotNull(page.locator(".panel").boundingBox())
                    val split = assertNotNull(page.locator(".split").boundingBox())
                    assertTrue(tree.width >= 200, "$node: tree squeezed to ${tree.width}px")
                    assertTrue(panel.x + panel.width <= split.x + split.width + 1, "$node: form wider than the page")
                    val screenLink = page.locator(".tree-tools > a").first()
                    val cut = screenLink.evaluate("a => a.scrollWidth > a.clientWidth") as Boolean
                    assertTrue(!cut, "$node: the tree's Screen link is cut off")
                    val pageOverflows = page.evaluate(
                        "() => document.querySelector('.shell-main').scrollWidth > document.querySelector('.shell-main').clientWidth",
                    ) as Boolean
                    assertTrue(!pageOverflows, "$node: the page scrolls sideways")
                    if (node == "") {
                        val name = assertNotNull(page.locator(".item-row .item-name").first().boundingBox())
                        assertTrue(name.height < 30, "the source name is broken over lines (${name.height}px high)")
                    }
                }
            }
        }
    }

    @Test
    fun `row modifier properties are grouped into functional sections with progressive sizing disclosure`() {
        val host = AdminTestHost()
        val screenJson = ScreenJson.encode(
            ScreenDefinition(
                id = "row-form",
                title = "Row Form",
                components = listOf(Component.Row(children = listOf(Component.Text("A")))),
            ),
        )
        host.screens.publish("row-form", screenJson, by = "import")
        AdminPlaywrightHarness(host).use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)
                page.navigate("/admin/apps/default/screens/row-form/visual?node=components.0")

                // No outer Modifier accordion; 6 functional top-level sections instead.
                assertEquals(0, page.locator("details[data-group='modifier']").count())
                for (group in listOf(
                    "modifier.size",
                    "modifier.padding",
                    "modifier.appearance",
                    "modifier.interaction",
                    "modifier.visibility",
                    "modifier.semantics",
                )) {
                    assertThat(page.locator("details[data-group='$group'] > summary")).isVisible()
                }
                // Collapse priority is visible at top level next to Collapsible.
                assertThat(page.locator("input[name='modifier.collapsePriority']")).isVisible()

                // Open Size & Constraints -> Advanced sizing is collapsed by default, opens on click.
                page.locator("details[data-group='modifier.size'] > summary").click()
                assertThat(page.locator("input[name='modifier.width']")).isVisible()
                assertThat(page.locator("input[name='modifier.minWidth']")).not().isVisible()
                page.locator("details[data-group='modifier.size.advanced'] > summary").click()
                assertThat(page.locator("input[name='modifier.minWidth']")).isVisible()

                // Edit width, minWidth, padding and inline Action variant -> autosaves cleanly.
                val status = page.locator("#autosave-status")
                page.locator("input[name='modifier.width']").fill("fill")
                assertThat(status).hasText("Saved")
                page.locator("input[name='modifier.minWidth']").fill("120")
                assertThat(status).hasText("Saved")

                page.locator("details[data-group='modifier.padding'] > summary").click()
                page.locator("input[name='modifier.padding.top']").fill("12")
                assertThat(status).hasText("Saved")

                page.locator("details[data-group='modifier.interaction'] > summary").click()
                page.locator("select[name='modifier.action.type']").selectOption("reload")
                assertThat(status).hasText("Saved")

                val draft = assertNotNull(host.screens.get("row-form")?.draftJson)
                assertTrue(draft.contains("\"width\": \"fill\""), draft)
                assertTrue(draft.contains("\"minWidth\": 120"), draft)
                assertTrue(draft.contains("\"top\": 12"), draft)
                assertTrue(draft.contains("\"type\": \"reload\""), draft)
            }
        }
    }

    /** Replaces the code editor's text the way an edit does (the textarea is hidden behind CodeMirror). */
    private fun setCode(page: com.microsoft.playwright.Page, text: String) {
        page.evaluate("t => document.getElementById('json').composeCastEditor.setValue(t)", text)
    }

    private companion object {
        /** A valid 1×1 PNG, so the browser shows an image. */
        val PNG_1X1: ByteArray = java.util.Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNkYAAAAAYAAjCB0C8AAAAASUVORK5CYII=",
        )
    }
}
