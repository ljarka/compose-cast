package io.composecast.server.admin.playwright

import com.microsoft.playwright.Browser
import com.microsoft.playwright.BrowserContext
import com.microsoft.playwright.BrowserType
import com.microsoft.playwright.Page
import com.microsoft.playwright.Playwright
import io.composecast.server.admin.AdminAiSupport
import io.composecast.server.admin.AdminTestHost
import io.composecast.server.admin.ComponentAiClient
import io.composecast.server.admin.ImageAiClient
import io.composecast.server.admin.PhoneRenderer
import io.composecast.server.admin.Role
import io.composecast.server.admin.adminFreeMarker
import io.composecast.server.admin.adminRoutes
import io.ktor.server.application.install
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.freemarker.FreeMarker
import io.ktor.server.netty.Netty
import io.ktor.server.netty.NettyApplicationEngine
import io.ktor.server.routing.routing
import kotlinx.coroutines.runBlocking

/**
 * Boots the real `/admin` Ktor Netty server on an ephemeral loopback port and pairs it with a
 * Playwright Chromium browser so E2E tests exercise real HTML, cookies, HTMX, and `designer.js`.
 */
internal class AdminPlaywrightHarness(
    val host: AdminTestHost = AdminTestHost(),
    private val aiClient: ComponentAiClient = ComponentAiClient(),
    private val imageAiClient: ImageAiClient = ImageAiClient(),
    private val phoneRenderer: PhoneRenderer? = null,
) : AutoCloseable {
    val adminEmail = "admin@example.com"
    val adminPassword = host.password

    private val server: EmbeddedServer<NettyApplicationEngine, NettyApplicationEngine.Configuration>
    val baseUrl: String
    private val playwright: Playwright
    private val browser: Browser

    init {
        host.auth.createUser(adminEmail, adminPassword, Role.ADMIN)
        server = embeddedServer(Netty, host = "127.0.0.1", port = 0) {
            install(FreeMarker) { adminFreeMarker() }
            routing {
                adminRoutes(
                    auth = host.auth,
                    stores = io.composecast.server.admin.AdminStores(
                        apps = host.apps,
                        serverSettings = host.serverSettings,
                        screens = host.screens,
                        settings = host.settings,
                        components = host.components,
                        media = host.media,
                    ),
                    publishing = host.appPublishing,
                    allowHttp = true,
                    probe = host.probe,
                    ai = AdminAiSupport(
                        chat = aiClient,
                        image = imageAiClient,
                        media = host.media,
                        lessons = host.lessons,
                        agentTokens = host.agentTokens,
                        rawAgentTokens = host.rawAgentTokens,
                    ),
                    phoneRenderer = phoneRenderer,
                )
            }
        }.start(wait = false)
        val port = runBlocking { server.engine.resolvedConnectors().first().port }
        baseUrl = "http://127.0.0.1:$port"

        val headed = System.getProperty("playwright.headed") == "true"
        playwright = Playwright.create()
        browser = playwright.chromium().launch(
            BrowserType.LaunchOptions().setHeadless(!headed),
        )
    }

    fun newContext(): BrowserContext = browser.newContext(
        Browser.NewContextOptions().setBaseURL(baseUrl),
    )

    fun loginAsAdmin(page: Page) = loginAs(page, adminEmail, adminPassword)

    fun loginAs(page: Page, email: String, password: String) {
        page.navigate("/admin/login")
        page.fill("#email", email)
        page.fill("#password", password)
        page.click("button[type=submit]")
        page.waitForURL("**/admin/**")
    }

    override fun close() {
        runCatching { browser.close() }
        runCatching { playwright.close() }
        runCatching { server.stop(gracePeriodMillis = 200, timeoutMillis = 1_000) }
    }
}
