package io.composecast.server.admin.playwright

import com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** T-084: Agents page → a token → MCP over a real port (Netty) → revoke. */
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
                page.navigate("/admin/screens")
                page.click("nav.rail a[href='/admin/tokens']")
                page.waitForURL("**/admin/tokens")
                assertThat(page.locator("h1")).containsText("Agent tokens")
                assertThat(page.getByText("No tokens yet.")).isVisible()

                page.fill("#token-name", "claude-code")
                page.selectOption("#token-role", "editor")
                page.click("form[action='/admin/tokens'] button[type=submit]")
                assertThat(page.locator("#created-token")).isVisible()
                val token = page.inputValue("#token-value")
                assertTrue(token.startsWith("cca_"), token)
                assertTrue(
                    page.inputValue(
                        "#token-command",
                    ).contains("claude mcp add --transport http composecast ${env.baseUrl}/admin/api/mcp"),
                )

                val listed = toolsList(env.baseUrl, token)
                assertEquals(200, listed.statusCode(), listed.body())
                assertTrue("\"save_draft\"" in listed.body(), listed.body())

                page.navigate("/admin/tokens")
                assertThat(page.locator("table")).containsText("claude-code")
                assertThat(page.locator("body")).not().containsText(token)
                page.click("button[aria-label='Revoke claude-code']")
                page.waitForURL("**/admin/tokens?revoked")
                assertThat(page.getByText("No tokens yet.")).isVisible()
                assertEquals(401, toolsList(env.baseUrl, token).statusCode())
            }
        }
    }
}
