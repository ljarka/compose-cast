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
                page.navigate("/admin/apps/default/screens")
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
                page.navigate("/admin/server")
                page.selectOption("#aiProvider", "ollama")
                page.fill("#aiBaseUrl", "http://host.docker.internal:11434")
                page.fill("#aiModel", "gemma3")
                page.click("form[action='/admin/server/ai'] button[type=submit]")
                page.waitForURL("**/admin/server?saved#ai")
                assertThat(page.getByText("AI settings saved.")).isVisible()
                assertEquals("gemma3", page.inputValue("#aiModel"))
                assertEquals("ollama", env.host.serverSettings[io.composecast.server.admin.AppKeys.AI_PROVIDER])
            }
        }
    }
}
