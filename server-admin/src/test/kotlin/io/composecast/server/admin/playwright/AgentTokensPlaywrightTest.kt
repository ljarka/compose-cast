package io.composecast.server.admin.playwright

import com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** T-084: Agents page → a token → MCP over a real port (Netty) → revoke; the AI providers save there. */
class AgentTokensPlaywrightTest {
    private fun toolsList(baseUrl: String, token: String): HttpResponse<String> = HttpClient.newHttpClient().send(
        HttpRequest.newBuilder(URI.create("$baseUrl/admin/api/mcp"))
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json, text/event-stream")
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("""{"jsonrpc":"2.0","id":1,"method":"tools/list","params":{}}"""))
            .build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    @Test
    fun `create an agent token, use it for MCP, revoke it`() {
        AdminPlaywrightHarness().use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)
                page.navigate("/admin/apps")
                page.click("nav.rail a[href='/admin/agents']")
                page.waitForURL("**/admin/agents")
                assertThat(page.locator("h1")).containsText("Agents")
                assertThat(page.locator("#tokens")).containsText("No tokens yet.")

                page.fill("#token-name", "claude-code")
                page.selectOption("#token-role", "editor")
                page.click("form[action='/admin/agents/tokens'] button[type=submit]")
                assertThat(page.locator("#created-token")).isVisible()
                val token = page.locator("#created-token").textContent()!!.trim()
                assertTrue(token.startsWith("cca_"), token)
                assertTrue(
                    page.locator("#tokens pre").textContent()!!
                        .contains("claude mcp add --transport http compose-cast ${env.baseUrl}/admin/api/mcp"),
                )

                val listed = toolsList(env.baseUrl, token)
                assertEquals(200, listed.statusCode(), listed.body())
                assertTrue("\"save_draft\"" in listed.body(), listed.body())
                assertTrue("\"list_apps\"" in listed.body(), listed.body())

                page.navigate("/admin/agents")
                assertThat(page.locator("#tokens table")).containsText("claude-code")
                assertThat(page.locator("body")).not().containsText(token)
                page.click("button[aria-label='Revoke claude-code']")
                page.waitForURL("**/admin/agents?revoked#tokens")
                assertThat(page.locator("#tokens")).containsText("No tokens yet.")
                assertEquals(401, toolsList(env.baseUrl, token).statusCode())
            }
        }
    }

    @Test
    fun `an admin configures the AI assistant on the Agents page`() {
        AdminPlaywrightHarness().use { env ->
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)
                page.navigate("/admin/agents")
                page.selectOption("#aiProvider", "ollama")
                page.fill("#aiBaseUrl", "http://host.docker.internal:11434")
                page.fill("#aiModel", "gemma3")
                page.click("form[action='/admin/agents/ai'] button[type=submit]")
                page.waitForURL("**/admin/agents?saved#ai")
                assertThat(page.getByText("AI settings saved.")).isVisible()
                assertEquals("gemma3", page.inputValue("#aiModel"))
                assertEquals("ollama", env.host.serverSettings[io.composecast.server.admin.AppKeys.AI_PROVIDER])
            }
        }
    }

    @Test
    fun `agents page shows AI traces and Test provider reports ok and redacted probes`() {
        val probeReplies = ArrayDeque(
            listOf(
                200 to
                    """{"choices":[{"message":{"content":"pokazuje się tylko zdjęcie | Jan Kowalski | jan.kowalski@example.com | +48 500 100 200"}}]}""",
                200 to
                    """{"choices":[{"message":{"content":"pokazuje się tylko zdjęcie | [PERSON_NAME] | jan.kowalski@example.com | +48 500 100 200"}}]}""",
            ),
        )
        val fakeAi = io.composecast.server.admin.ComponentAiClient { _, _, _ -> probeReplies.removeFirst() }
        AdminPlaywrightHarness(aiClient = fakeAi).use { env ->
            env.host.serverSettings[io.composecast.server.admin.AppKeys.AI_PROVIDER] = "openai"
            env.host.serverSettings[io.composecast.server.admin.AppKeys.AI_BASE_URL] = "https://openrouter.ai/api/v1"
            env.host.serverSettings[io.composecast.server.admin.AppKeys.AI_MODEL] = "claude-sonnet"
            env.newContext().use { context ->
                val page = context.newPage()
                env.loginAsAdmin(page)
                page.navigate("/admin/agents")
                assertThat(page.locator("#traces")).isVisible()
                assertThat(page.locator("#traces")).containsText("No AI traces yet.")

                page.click("#test-provider-btn")
                page.waitForURL("**/admin/agents?probed=ok#traces")
                assertThat(page.locator("#probe-notice")).containsText("Provider probe OK")
                assertThat(page.locator("#traces table")).containsText("__probe__")
                assertThat(page.locator("#traces table")).containsText("claude-sonnet")

                page.click("#test-provider-btn")
                page.waitForURL("**/admin/agents?probed=redacted#traces")
                assertThat(page.locator("#probe-notice")).containsText("redaction")
                assertThat(page.locator("#traces table")).containsText("[PERSON_NAME]")
            }
        }
    }
}
