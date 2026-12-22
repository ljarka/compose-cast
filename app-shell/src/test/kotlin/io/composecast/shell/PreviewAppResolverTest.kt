package io.composecast.shell

import io.composecast.protocol.PublicApp
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** T-093: Preview app URL resolution (`GET /apps`), per-server memory, older servers, and 0 apps. */
class PreviewAppResolverTest {
    private val twoApps = listOf(
        PublicApp(slug = "default", name = "Default App", default = true, url = "/default"),
        PublicApp(slug = "allegro", name = "Allegro", default = false, url = "/allegro"),
    )

    @Test
    fun `root URL with one app selects it`() = runBlocking {
        val only = listOf(PublicApp(slug = "shop", name = "Shop", default = true, url = "/shop"))
        val resolved = PreviewAppResolver.resolve(
            url = "https://cast.example.com",
            rememberedSlug = { null },
            probe = { if (it == "https://cast.example.com") only else null },
        )
        assertEquals("https://cast.example.com", resolved.serverRootUrl)
        assertEquals("shop", resolved.appSlug)
        assertEquals("https://cast.example.com/shop", resolved.clientUrl)
        assertFalse(resolved.emptyServer)
    }

    @Test
    fun `root URL with several apps uses remembered slug, else default`() = runBlocking {
        val memory = mutableMapOf<String, String>()
        val probe = AppsProbe { if (it == "https://cast.example.com") twoApps else null }

        val initial = PreviewAppResolver.resolve("https://cast.example.com", memory::get, probe)
        assertEquals("default", initial.appSlug)
        assertEquals("https://cast.example.com/default", initial.clientUrl)

        memory["https://cast.example.com"] = "allegro"
        val remembered = PreviewAppResolver.resolve("https://cast.example.com", memory::get, probe)
        assertEquals("allegro", remembered.appSlug)
        assertEquals("https://cast.example.com/allegro", remembered.clientUrl)

        // Deleted remembered slug falls back to default.
        memory["https://cast.example.com"] = "gone"
        val fallback = PreviewAppResolver.resolve("https://cast.example.com", memory::get, probe)
        assertEquals("default", fallback.appSlug)
    }

    @Test
    fun `URL with app slug splits into serverRootUrl and appSlug`() = runBlocking {
        val resolved = PreviewAppResolver.resolve(
            url = "https://cast.example.com/allegro/",
            rememberedSlug = { "default" },
            probe = { if (it == "https://cast.example.com") twoApps else null },
        )
        assertEquals("https://cast.example.com", resolved.serverRootUrl)
        assertEquals("allegro", resolved.appSlug)
        assertEquals("https://cast.example.com/allegro", resolved.clientUrl)
        assertEquals(twoApps, resolved.apps)
    }

    @Test
    fun `older server without apps endpoint falls back to URL as-is`() = runBlocking {
        val resolved = PreviewAppResolver.resolve(
            url = "https://legacy.example.com",
            rememberedSlug = { null },
            probe = { null },
        )
        assertEquals("https://legacy.example.com", resolved.serverRootUrl)
        assertNull(resolved.appSlug)
        assertEquals("https://legacy.example.com", resolved.clientUrl)
        assertTrue(resolved.apps.isEmpty())
        assertFalse(resolved.emptyServer)
        assertFalse(resolved.verified, "no /apps answer: the host keeps trying in the background")
    }

    @Test
    fun `an unreachable server keeps the app last chosen there instead of the root's default`() = runBlocking {
        val resolved = PreviewAppResolver.resolve(
            url = "https://cast.example.com",
            rememberedSlug = { if (it == "https://cast.example.com") "allegro" else null },
            probe = { null },
        )
        assertEquals("https://cast.example.com/allegro", resolved.clientUrl)
        assertFalse(resolved.verified)
    }

    @Test
    fun `a link to a deleted app opens the server's remembered app at its root`() = runBlocking {
        val resolved = PreviewAppResolver.resolve(
            url = "https://cast.example.com/gone",
            rememberedSlug = { if (it == "https://cast.example.com") "allegro" else null },
            probe = { if (it == "https://cast.example.com") twoApps else null },
        )
        assertEquals("https://cast.example.com", resolved.serverRootUrl)
        assertEquals("allegro", resolved.appSlug)
        assertTrue(resolved.verified)
    }

    @Test
    fun `server with zero apps marks emptyServer`() = runBlocking {
        val resolved = PreviewAppResolver.resolve(
            url = "https://empty.example.com",
            rememberedSlug = { null },
            probe = { emptyList() },
        )
        assertEquals("https://empty.example.com", resolved.serverRootUrl)
        assertNull(resolved.appSlug)
        assertTrue(resolved.emptyServer)
    }

    @Test
    fun `a locked server is reported, not taken for an old or unreachable one`() {
        val probe = AppsProbe {
            if (it ==
                "https://cast.example.com"
            ) {
                throw ServerPasswordRequiredException()
            } else {
                null
            }
        }
        assertFailsWith<ServerPasswordRequiredException> {
            runBlocking { PreviewAppResolver.resolve("https://cast.example.com/live", { null }, probe) }
        }
    }
}
