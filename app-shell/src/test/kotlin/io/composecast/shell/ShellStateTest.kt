package io.composecast.shell

import io.composecast.android.ComposeCastError
import io.composecast.protocol.AppUpdate
import io.composecast.protocol.PreviewIds
import io.composecast.protocol.PublicApp
import io.composecast.protocol.ScreenChrome
import io.composecast.protocol.Toolbar
import io.composecast.protocol.ToolbarNavigation
import org.junit.Test
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** T-056: the shell's decisions, without an emulator. */
class ShellStateTest {
    private val link = PreviewLink.Link(serverUrl = "https://linked.example.com", screen = "__preview-abc")

    @Test
    fun `a regular app always starts on its configured server, links are ignored`() {
        val launch = ShellLaunch.of(false, link, restored = false, storedServer = "x", configuredServer = "https://app")
        assertEquals(ShellLaunch("https://app", openRequest = null, rememberServer = null), launch)
    }

    @Test
    fun `the Preview app starts on a link's server, remembers it and opens its screen once`() {
        val fresh = ShellLaunch.of(true, link, restored = false, storedServer = "https://old", configuredServer = "")
        assertEquals("https://linked.example.com", fresh.serverUrl)
        assertEquals("https://linked.example.com", fresh.rememberServer)
        assertEquals(OpenRequest("__preview-abc", 0), fresh.openRequest)

        // Rotation: same intent again, the screen is already on the saved back stack.
        val rotated = ShellLaunch.of(
            true,
            link,
            restored = true,
            storedServer = "https://linked.example.com",
            configuredServer = "",
        )
        assertNull(rotated.openRequest)
    }

    @Test
    fun `without a link the Preview app uses the stored server, or shows the connect screen`() {
        assertEquals("https://old", ShellLaunch.of(true, null, false, "https://old", "").serverUrl)
        val none = ShellLaunch.of(true, null, false, storedServer = null, configuredServer = "")
        assertNull(none.serverUrl)
        assertNull(none.rememberServer)
    }

    @Test
    fun `each scanned link is a new request, even for the same screen`() {
        val first = OpenRequest.next(null, "s")
        val again = OpenRequest.next(first, "s")
        assertEquals(1, first.seq)
        assertEquals(2, again.seq)
        assertTrue(shouldOpen(again, handledSeq = first.seq, homeScreen = "main"))
        assertFalse(shouldOpen(again, handledSeq = again.seq, homeScreen = "main"))
        assertFalse(shouldOpen(again, handledSeq = -1, homeScreen = null)) // home not known yet
        assertFalse(shouldOpen(null, handledSeq = -1, homeScreen = "main"))
    }

    @Test
    fun `refresh re-reads the home only at the home screen with nothing above it`() {
        assertTrue(reloadChecksHome(1, "main", "main"))
        assertFalse(reloadChecksHome(2, "main", "main"))
        assertFalse(reloadChecksHome(1, "detail", "main"))
        assertFalse(reloadChecksHome(1, null, "main"))
    }

    @Test
    fun `the title is the document's, the last one while loading, the app name on a first error`() {
        assertEquals("Weather", frameTitle("Weather", false, "Old", "App", "main"))
        assertEquals("Old", frameTitle(null, false, "Old", "App", "main"))
        assertEquals("", frameTitle(null, false, "", "App", "main")) // loading: never the raw id
        assertEquals("Old", frameTitle(null, true, "Old", "App", "main"))
        assertEquals("App", frameTitle(null, true, "", "App", "main"))
    }

    @Test
    fun `a draft preview is marked in the title`() {
        val preview = PreviewIds.PREFIX + "0123"
        assertTrue(PreviewIds.isPreview(preview))
        assertEquals("Preview · Home", frameTitle("Home", false, "", "App", preview))
        assertEquals("Preview", frameTitle(null, false, "", "App", preview))
    }

    @Test
    fun `error texts tell an old app, a server answer and an unreachable server apart`() {
        assertEquals(
            "Please update the app to continue.",
            errorText(ComposeCastError.UpgradeRequired(7, "426"), "main", "https://s", "hint"),
        )
        assertEquals(
            "Server error 404 for screen 'nope'.",
            errorText(ComposeCastError.Http(404, "Not Found"), "nope", "https://s", "hint"),
        )
        assertEquals(
            "Cannot reach https://s.\n${unreachableHint(false)}\n\ntimeout",
            errorText(ComposeCastError.Network(IOException("timeout")), "main", "https://s", unreachableHint(false)),
        )
    }

    @Test
    fun `the toolbar's navigation icon follows the screen and the back stack (T-086)`() {
        assertNull(navigationIconName(canGoBack = false, ToolbarNavigation.Auto))
        assertNull(navigationIconName(canGoBack = false, ToolbarNavigation.Close))
        assertEquals("arrow_back", navigationIconName(canGoBack = true, ToolbarNavigation.Auto))
        assertEquals("close", navigationIconName(canGoBack = true, ToolbarNavigation.Close))
        assertNull(navigationIconName(canGoBack = true, ToolbarNavigation.None))
    }

    @Test
    fun `shownChrome uses the screen's remembered chrome while switching tabs`() {
        val visible = ScreenChrome.DEFAULT
        val hidden = ScreenChrome(toolbar = Toolbar(hidden = true))
        val known = mapOf("home" to visible, "dash" to hidden)

        assertEquals(hidden, shownChrome("dash", ready = null, knownByScreen = known, last = visible))
        assertEquals(visible, shownChrome("home", ready = null, knownByScreen = known, last = hidden))
        assertEquals(visible, shownChrome("unseen", ready = null, knownByScreen = known, last = visible))
        assertEquals(visible, shownChrome("dash", ready = visible, knownByScreen = known, last = hidden))
    }

    @Test
    fun `preview notification actions parse known wire names and increment sequence numbers`() {
        assertEquals(PreviewControlAction.Refresh, PreviewControlAction.parse("refresh"))
        assertEquals(PreviewControlAction.Extension, PreviewControlAction.parse("extension"))
        assertEquals(PreviewControlAction.Settings, PreviewControlAction.parse("settings"))
        assertNull(PreviewControlAction.parse("unknown"))
        assertNull(PreviewControlAction.parse(null))

        val first = PreviewControlRequest.next(null, PreviewControlAction.Refresh)
        val second = PreviewControlRequest.next(first, PreviewControlAction.Refresh)
        assertEquals(1, first.seq)
        assertEquals(2, second.seq)
    }

    @Test
    fun `preview notification subtitle shows active app name when available and server root`() {
        val apps = listOf(PublicApp(slug = "allegro", name = "Allegro", default = false, url = "/allegro"))
        assertEquals("Allegro · https://cast.example", previewNotificationText("https://cast.example", "allegro", apps))
        assertEquals("other · https://cast.example", previewNotificationText("https://cast.example", "other", apps))
        assertEquals("https://cast.example", previewNotificationText("https://cast.example", null, apps))
    }

    @Test
    fun `the app starts over only when a live link shows another app or screen`() {
        val start = ShownTarget()
        assertEquals(start, start.next(null))
        val first = start.next(AppUpdate("xtb", 1))
        assertEquals(ShownTarget(AppUpdate("xtb", 1), 0), first) // the first message is not a change
        assertEquals(0, first.next(AppUpdate("xtb", 2)).generation)
        assertEquals(1, first.next(AppUpdate("inpost", 2)).generation)
        assertEquals(1, first.next(AppUpdate("xtb", 1, "offers")).generation)
        assertEquals(first, first.next(null))
    }

    @Test
    fun `the chat edits the app behind a live link`() {
        val apps = listOf(PublicApp("xtb", "XTB", true, "u"), PublicApp("live", "live", false, "u", aliasOf = "xtb"))
        val controls = PreviewAppControls("http://s", "live", apps, onSelectApp = {}, onChangeServer = {})
        assertEquals("xtb", controls.editedApp)
        assertEquals("inpost", controls.copy(shownApp = "inpost").editedApp)
        assertEquals("xtb", controls.copy(appSlug = "xtb").editedApp)
        assertEquals("live link · now xtb", appSubtitle(apps[1]))
    }
}
