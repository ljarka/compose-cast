package io.composecast.server.admin

import io.composecast.protocol.ChromeIcons
import io.composecast.protocol.NavigationConfig
import io.composecast.protocol.NavigationItem
import io.composecast.protocol.ScreenJson
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** T-087: the chrome the admin phone frame draws around the rendered screen. */
class PhoneChromeTest {
    private val tabs = NavigationConfig(
        listOf(
            NavigationItem("contacts", "Contacts", "person", "contacts"),
            NavigationItem("about", "About", "info", "about"),
        ),
    )

    private fun screen(id: String, extra: String = "") =
        ScreenJson.decode("""{"id": "$id", "title": "T $id"$extra, "components": []}""", "test")

    @Test
    fun `every catalog icon has the SDK's path`() {
        assertEquals(ChromeIcons.NAMES.toSet(), chromeIconPaths.keys)
        assertTrue(chromeIconPaths.values.all { it.startsWith("M") })
    }

    @Test
    fun `a tab's first screen has no back arrow and selects its tab`() {
        val chrome = phoneChrome(screen("about"), tabs, homeScreen = "main")
        assertTrue(chrome.toolbar)
        assertEquals("T about", chrome.title)
        assertNull(chrome.navigation)
        assertEquals(listOf(false, true), chrome.tabs.map { it.selected })
        assertEquals(chromeIconPaths["info"], chrome.tabs[1].icon)
    }

    @Test
    fun `an opened screen gets its navigation icon, actions, and may hide the bar`() {
        val form = screen(
            "form",
            """, "toolbar": {"navigation": "close", "actions": [{"icon": "check", "label": "Save",
               "action": {"type": "reload"}}]}, "bottomBar": false""",
        )
        val chrome = phoneChrome(form, tabs, homeScreen = "main")
        assertEquals("Close", chrome.navigation?.label)
        assertEquals(chromeIconPaths["close"], chrome.navigation?.path)
        assertEquals(listOf("Save"), chrome.actions.map { it.label })
        assertTrue(chrome.tabs.isEmpty())

        assertEquals("Back", phoneChrome(screen("detail"), tabs, homeScreen = "main").navigation?.label)
    }

    @Test
    fun `without navigation the home screen is the root, and a hidden toolbar is not drawn`() {
        assertNull(phoneChrome(screen("main"), NavigationConfig.EMPTY, homeScreen = "main").navigation)
        assertEquals(
            "Back",
            phoneChrome(screen("other"), NavigationConfig.EMPTY, homeScreen = "main").navigation?.label,
        )
        assertFalse(phoneChrome(screen("main", """, "toolbar": {"hidden": true}"""), tabs, "main").toolbar)
    }

    @Test
    fun `a thumbnail gets the same bars as paths only`() {
        val thumb = thumbChrome(phoneChrome(screen("detail"), tabs, homeScreen = "main"))
        assertEquals(true, thumb["toolbar"])
        assertEquals(chromeIconPaths["arrow_back"], thumb["navigation"])
        assertEquals(listOf(false, false), (thumb["tabs"] as List<*>).map { (it as Map<*, *>)["selected"] })
    }
}
