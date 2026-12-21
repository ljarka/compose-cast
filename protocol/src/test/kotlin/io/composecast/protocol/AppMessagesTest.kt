package io.composecast.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** `/updates` and `/events` messages (T-097, T-099). */
class AppMessagesTest {
    @Test
    fun `an update survives the wire, ignores newer fields, and compares targets`() {
        val update = AppUpdate("xtb", 5, "offers")
        assertEquals(update, AppUpdate.decode(update.encode()))
        assertEquals(AppUpdate("xtb", 5), AppUpdate.decode("""{"app":"xtb","revision":5,"later":true}"""))
        assertNull(AppUpdate.decode("not json"))
        assertTrue(update.sameTarget(update.copy(revision = 9)))
        assertFalse(update.sameTarget(update.copy(screen = null)))
        assertFalse(update.sameTarget(update.copy(app = "inpost")))
    }

    @Test
    fun `an event needs a simple name and a plausible client id`() {
        assertNull(AppEvent("thumb_up.v-1", clientId = "123e4567-e89b-12d3-a456-426614174000").problem())
        listOf("", "a b", "a".repeat(65), "ż").forEach { assertNotNull(AppEvent(it).problem(), it) }
        listOf("short", "x".repeat(65), "with space 1").forEach {
            assertNotNull(AppEvent("ok", clientId = it).problem(), it)
        }
    }
}
