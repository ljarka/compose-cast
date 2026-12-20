package io.composecast.server.admin.playwright

import com.microsoft.playwright.Browser
import com.microsoft.playwright.BrowserType
import com.microsoft.playwright.Page
import com.microsoft.playwright.Playwright
import com.microsoft.playwright.options.LoadState
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test

/**
 * README screenshots of the admin panel, not a test: skipped unless `-Dcomposecast.adminScreenshots=<dir>`
 * and `-Dcomposecast.adminBaseUrl=<url>` are set. Run `./scripts/admin-screenshots.sh`: it starts the
 * real server in admin mode with the demo (`examples/demo`) and a `preview-renderer`, so the editors
 * show real phone previews (the test host's documents are fakes).
 */
class AdminReadmeScreenshots {
    @Test
    fun `admin panel screenshots for the README`() {
        val out = System.getProperty("composecast.adminScreenshots")?.let(Path::of) ?: return
        val baseUrl = System.getProperty("composecast.adminBaseUrl") ?: return
        val email = System.getProperty("composecast.adminEmail", "admin@example.com")
        val password = checkNotNull(System.getProperty("composecast.adminPassword"))
        Files.createDirectories(out)
        Playwright.create().use { playwright ->
            playwright.chromium().launch(BrowserType.LaunchOptions().setHeadless(true)).use { browser ->
                browser.newContext(
                    Browser.NewContextOptions().setBaseURL(
                        baseUrl,
                    ).setViewportSize(1440, 900).setDeviceScaleFactor(1.0),
                ).use { context ->
                    val page = context.newPage()
                    page.navigate("/admin/login")
                    page.fill("#email", email)
                    page.fill("#password", password)
                    page.waitForNavigation { page.click("button[type=submit]") }
                    shot(page, "/admin/apps/default/screens", out.resolve("screens.png"))
                    shot(page, "/admin/apps/default/screens/main/visual", out.resolve("visual-editor.png")) {
                        // A selected button shows its generated property form next to the tree.
                        page.waitForNavigation { page.click(".tree a:has-text(\"Get started\")") }
                    }
                    shot(
                        page,
                        "/admin/apps/default/components/promo-card/design",
                        out.resolve("component-designer.png"),
                    )
                    // Last: the data screen's phone.png makes the renderer fetch external APIs, which
                    // can hang under amd64 emulation; static documents above are captured first.
                    shot(page, "/admin/apps/default/screens/data/visual", out.resolve("data-binding.png"))
                }
            }
        }
    }

    private fun shot(page: Page, url: String, file: Path, prepare: () -> Unit = {}) {
        page.navigate(url)
        prepare()
        // The emulated (linux/amd64 on Apple silicon) renderer can need >30 s for the first phone PNG,
        // which keeps the network busy; give NETWORKIDLE the same budget as the image wait below.
        page.waitForLoadState(
            LoadState.NETWORKIDLE,
            Page.WaitForLoadStateOptions().setTimeout(180_000.0),
        )
        // Phone frames load their PNG from the renderer (emulated on Apple silicon: slow) after the
        // page; wait until every image in the viewport is drawn (lazy ones below it never load).
        page.waitForFunction(
            "() => [...document.images].filter(i => i.getBoundingClientRect().top < innerHeight)" +
                ".every(i => i.complete)",
            null,
            Page.WaitForFunctionOptions().setTimeout(180_000.0),
        )
        page.waitForTimeout(500.0)
        page.screenshot(Page.ScreenshotOptions().setPath(file))
    }
}
