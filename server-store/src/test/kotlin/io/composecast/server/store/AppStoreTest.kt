package io.composecast.server.store

import java.nio.file.Files
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppStoreTest {
    private val now = Instant.parse("2026-12-20T12:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)

    private fun openDb(): StoreDatabase =
        StoreDatabase.open(Files.createTempDirectory("composecast-apps").resolve("compose-cast.db"))

    @Test
    fun `AppSlug validates pattern and rejects every reserved server path`() {
        listOf("allegro", "inpost", "app-2", "ab", "a1234567890123456789012345678901").forEach {
            assertNull(AppSlug.validate(it), "expected valid: $it")
            assertTrue(AppSlug.isValid(it))
        }
        listOf("", "a", "Allegro", "1app", "-app", "app_1", "app.1", "a" + "b".repeat(32)).forEach {
            assertNotNull(AppSlug.validate(it), "expected invalid: $it")
            assertFalse(AppSlug.isValid(it))
        }
        AppSlug.RESERVED.forEach { reserved ->
            assertNotNull(AppSlug.validate(reserved), "expected reserved: $reserved")
        }
    }

    @Test
    fun `only a newly created database is flagged for seeding, never one reopened with 0 apps`() {
        val file = Files.createTempDirectory("composecast-apps").resolve("compose-cast.db")
        val first = StoreDatabase.open(file)
        assertTrue(first.createdFresh)
        assertTrue(AppStore(first, clock).delete(AppSlug.DEFAULT))

        val reopened = StoreDatabase.open(file)

        assertFalse(reopened.createdFresh, "a restart must not seed files into a server without apps")
        // Why it matters: with 0 apps, per-app rows of `default` violate the apps foreign key.
        assertFailsWith<Exception> { SettingsStore(reopened)[SettingsStore.BRAND] = "{}" }
    }

    @Test
    fun `the cached app list follows changes made through any AppStore of the database`() {
        val db = openDb()
        val reader = AppStore(db, clock)
        val writer = AppStore(db, clock)
        assertEquals(listOf(AppSlug.DEFAULT), reader.list().map { it.slug }) // now cached

        writer.create("allegro", "Allegro")
        writer.rename("allegro", "Allegro PL")
        writer.setDefault("allegro")

        assertEquals("Allegro PL", reader.get("allegro")?.name)
        assertEquals("allegro", reader.default()?.slug)
        assertTrue(writer.delete(AppSlug.DEFAULT))
        assertEquals(listOf("allegro"), reader.list().map { it.slug })
    }

    @Test
    fun `apps can be created, renamed, made default, and deleted including the last app`() {
        val db = openDb()
        val apps = AppStore(db, clock)

        val initial = assertNotNull(apps.default())
        assertEquals(AppSlug.DEFAULT, initial.slug)
        assertTrue(initial.isDefault)

        val allegro = apps.create("allegro", "Allegro", by = "admin@example.com")
        assertEquals("allegro", allegro.slug)
        assertEquals("Allegro", allegro.name)
        assertFalse(allegro.isDefault)
        assertEquals(listOf(AppSlug.DEFAULT, "allegro"), apps.list().map { it.slug })

        assertFailsWith<IllegalArgumentException> { apps.create("allegro", "Dup") }
        assertFailsWith<IllegalArgumentException> { apps.create("admin", "Reserved") }
        assertFailsWith<IllegalArgumentException> { apps.create("inpost", "   ") }

        assertTrue(apps.rename("allegro", "Allegro PL"))
        assertEquals("Allegro PL", apps.get("allegro")?.name)

        // Cannot delete default while other apps exist.
        assertFailsWith<IllegalStateException> { apps.delete(AppSlug.DEFAULT) }

        assertTrue(apps.setDefault("allegro"))
        assertEquals("allegro", apps.default()?.slug)
        assertFalse(apps.get(AppSlug.DEFAULT)!!.isDefault)

        // Now default can be deleted, then allegro (as the last remaining app) can be deleted too.
        assertTrue(apps.delete(AppSlug.DEFAULT))
        assertEquals(listOf("allegro"), apps.list().map { it.slug })

        assertTrue(apps.delete("allegro"))
        assertTrue(apps.list().isEmpty())
        assertNull(apps.default())

        // Creating a new app when 0 apps exist makes it the default.
        val inpost = apps.create("inpost", "InPost", by = "admin@example.com")
        assertTrue(inpost.isDefault)
        assertEquals("inpost", apps.default()?.slug)
    }

    @Test
    fun `two apps isolate per-app stores and deleting one leaves the other untouched`() {
        val db = openDb()
        val apps = AppStore(db, clock)
        val users = UserStore(db, clock)
        val user = users.create("editor@example.com", "hash", "editor")
        apps.create("allegro", "Allegro")
        apps.create("inpost", "InPost")

        val allegroScreens = ScreenStore(db, clock).forApp("allegro")
        val inpostScreens = ScreenStore(db, clock).forApp("inpost")
        allegroScreens.publish("main", """{"id":"main","title":"Allegro"}""", "editor@example.com")
        inpostScreens.publish("main", """{"id":"main","title":"InPost"}""", "editor@example.com")

        val allegroComponents = ComponentStore(db, clock).forApp("allegro")
        val inpostComponents = ComponentStore(db, clock).forApp("inpost")
        allegroComponents.publish("badge", """{"id":"badge","app":"a"}""", "editor@example.com")
        inpostComponents.publish("badge", """{"id":"badge","app":"b"}""", "editor@example.com")

        val allegroSettings = SettingsStore(db).forApp("allegro")
        val inpostSettings = SettingsStore(db).forApp("inpost")
        allegroSettings[SettingsStore.HOME_SCREEN] = "home-a"
        inpostSettings[SettingsStore.HOME_SCREEN] = "home-b"

        val allegroChat = ScreenChatStore(db, clock).forApp("allegro")
        val inpostChat = ScreenChatStore(db, clock).forApp("inpost")
        allegroChat.append("main", user.id, "user", "hello allegro")
        inpostChat.append("main", user.id, "user", "hello inpost")

        val allegroMedia = MediaStore(db, clock).forApp("allegro")
        val inpostMedia = MediaStore(db, clock).forApp("inpost")
        allegroMedia.save("hero.png", "image/png", byteArrayOf(1, 2), "a")
        inpostMedia.save("hero.png", "image/png", byteArrayOf(3, 4), "b")

        val tokens = AgentTokenStore(db, clock)
        tokens.create("tok-a", user.id, "A", "editor", "cca_a", null)

        val lessons = AiLessonStore(db, clock)
        lessons.add("spacer.padding", "no padding on spacer", null, "err", "main", null, user.id, maxPending = 10)
        val serverSettings = ServerSettingsStore(db)
        serverSettings[ServerSettingsStore.DEBUG_MODE] = "true"

        assertEquals("""{"id":"main","title":"Allegro"}""", allegroScreens.get("main")?.liveJson)
        assertEquals("""{"id":"main","title":"InPost"}""", inpostScreens.get("main")?.liveJson)

        // Deleting allegro cascades its per-app data, leaving inpost and server-wide data (incl. MCP tokens) untouched.
        assertTrue(apps.delete("allegro"))
        assertNull(apps.get("allegro"))
        assertTrue(allegroScreens.list().isEmpty())
        assertTrue(allegroComponents.list().isEmpty())
        assertNull(allegroSettings[SettingsStore.HOME_SCREEN])
        assertTrue(allegroChat.turns("main", user.id).isEmpty())
        assertNull(allegroMedia.get("hero.png"))
        assertNotNull(tokens.use("tok-a"))

        assertEquals("""{"id":"main","title":"InPost"}""", inpostScreens.get("main")?.liveJson)
        assertEquals("""{"id":"badge","app":"b"}""", inpostComponents.get("badge")?.liveJson)
        assertEquals("home-b", inpostSettings[SettingsStore.HOME_SCREEN])
        assertEquals(listOf("hello inpost"), inpostChat.turns("main", user.id).map { it.content })
        assertContentEquals(byteArrayOf(3, 4), inpostMedia.get("hero.png")!!.bytes)
        assertEquals(1, lessons.list().size)
        assertEquals("true", serverSettings[ServerSettingsStore.DEBUG_MODE])
    }

    @Test
    fun `app memberships grant per-app edit or admin roles and are cleaned up with user or app`() {
        val db = openDb()
        val apps = AppStore(db, clock)
        val users = UserStore(db, clock)
        users.create("admin@example.com", "hash", "admin")
        val alice = users.create("alice@example.com", "hash", "viewer")
        apps.create("allegro", "Allegro")

        assertNull(apps.roleFor(alice.id, "allegro"))
        apps.setMember("allegro", alice.id, "editor")
        assertEquals("editor", apps.roleFor(alice.id, "allegro"))
        apps.setMember("allegro", alice.id, "admin")
        assertEquals("admin", apps.roleFor(alice.id, "allegro"))
        assertEquals(1, apps.members("allegro").size)
        assertEquals(1, apps.membershipsFor(alice.id).size)

        assertFailsWith<IllegalArgumentException> { apps.setMember("allegro", alice.id, "viewer") }

        assertTrue(apps.removeMember("allegro", alice.id))
        assertNull(apps.roleFor(alice.id, "allegro"))

        apps.setMember("allegro", alice.id, "editor")
        assertTrue(users.delete(alice.id))
        assertTrue(apps.members("allegro").isEmpty())
    }

    @Test
    fun `a live link points at an app, moves, and shares the namespace with apps`() {
        val db = openDb()
        val apps = AppStore(db, clock)
        apps.create("xtb", "XTB")

        apps.setAlias("live", AppSlug.DEFAULT, by = "a@b.c")
        assertEquals(AppStore.Alias("live", "xtb", "offers", now, "x"), apps.setAlias("live", "xtb", "offers", "x"))
        assertEquals(listOf("live" to "xtb"), AppStore(db, clock).aliases().map { it.alias to it.app })

        listOf("xtb" to "xtb", "admin" to "xtb", "play" to "xtb", "Live" to "xtb", "other" to "missing").forEach {
            assertFailsWith<IllegalArgumentException>("$it") { apps.setAlias(it.first, it.second) }
        }
        assertFailsWith<IllegalArgumentException> { apps.create("live", "Taken") }
        assertFailsWith<IllegalStateException> { apps.delete("xtb") }

        assertTrue(apps.deleteAlias("live"))
        assertFalse(apps.deleteAlias("live"))
        assertTrue(apps.delete("xtb"))
        assertNull(apps.alias("live"))
    }
}
