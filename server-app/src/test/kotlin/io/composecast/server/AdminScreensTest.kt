package io.composecast.server

import io.composecast.protocol.BrandConfig
import io.composecast.protocol.ChromeJson
import io.composecast.protocol.Headers
import io.composecast.protocol.NavigationConfig
import io.composecast.protocol.ScreenJson
import io.composecast.server.admin.AdminAuth
import io.composecast.server.admin.AdminStores
import io.composecast.server.admin.AppPublishing
import io.composecast.server.sdk.DataLoader
import io.composecast.server.sdk.Documents
import io.composecast.server.sdk.ImageLoader
import io.composecast.server.sdk.RenderContext
import io.composecast.server.sdk.ScreenRegistry
import io.composecast.server.store.AppStore
import io.composecast.server.store.ScreenStore
import io.composecast.server.store.ServerSettingsStore
import io.composecast.server.store.SettingsStore
import io.composecast.server.store.UserStore
import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.forms.formData
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.forms.submitFormWithBinaryData
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.parameters
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.readBytes
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.io.path.copyToRecursively
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** T-007 A1: admin mode serves exactly what files mode served, from the database. */
class AdminScreensTest {
    private val fakeImages = ImageLoader { _ ->
        ByteArrayOutputStream().also { ImageIO.write(BufferedImage(40, 20, BufferedImage.TYPE_INT_RGB), "png", it) }
            .toByteArray()
    }
    private val fixtureData = DataLoader { """{"current":{"temperature_2m":21.4,"weather_code":2}}""" }
    private val demo = Path.of(System.getProperty("composecast.examples"), "demo")

    @OptIn(kotlin.io.path.ExperimentalPathApi::class)
    private val dataDir: Path = Files.createTempDirectory("composecast-admin").resolve("data").also {
        demo.copyToRecursively(it, followLinks = false)
    }

    private fun admin() = AdminScreens.open(dataDir, fakeImages, fixtureData)

    private fun documents(registry: ScreenRegistry) =
        registry.ids().associateWith { registry.render(it, RenderContext(emptyMap()))!!.document.toList() }

    @Test
    fun `first start imports the data directory and serves byte-identical documents`() {
        val files = loadScreens(dataDir, fakeImages, fixtureData)
        val admin = admin()
        assertEquals(files.ids().size, admin.importIfEmpty(dataDir))
        val fromDatabase = admin.load()

        assertEquals(files.brand, fromDatabase.brand)
        assertEquals(files.ids(), fromDatabase.ids())
        val expected = documents(files)
        documents(fromDatabase).forEach { (id, bytes) ->
            assertContentEquals(expected.getValue(id), bytes, "screen '$id' differs from files mode")
        }
    }

    @Test
    fun `navigation json is imported, publishes only with live screens and keeps its screens (T-086)`() {
        val json = """{"items":[{"id":"home","label":"Home","icon":"home","screen":"main"},""" +
            """{"id":"layouts","label":"Layouts","icon":"list","screen":"layouts"}]}"""
        dataDir.resolve("navigation.json").writeText(json)
        assertEquals(
            ChromeJson.decodeNavigation(json, "test"),
            loadScreens(dataDir, fakeImages, fixtureData).navigation,
        )
        val admin = admin()
        admin.importIfEmpty(dataDir)
        assertEquals(listOf("main", "layouts"), admin.load().navigation.items.map { it.screen })

        val unknown = """{"items":[{"id":"a","label":"A","icon":"home","screen":"main"},""" +
            """{"id":"b","label":"B","icon":"star","screen":"nope"}]}"""
        assertFailsWith<IllegalArgumentException> { admin.publishNavigation(unknown) {} }
        assertEquals(listOf("main", "layouts"), admin.load().navigation.items.map { it.screen }, "nothing changed")
        val refused = assertFailsWith<IllegalArgumentException> { admin.delete("layouts") {} }
        assertContains(refused.message.orEmpty(), "bottom navigation")

        var served: ScreenRegistry? = null
        admin.publishNavigation("{}") { served = it }
        assertEquals(NavigationConfig.EMPTY, served?.navigation)
        assertEquals(NavigationConfig.EMPTY, admin.load().navigation)
        admin.delete("layouts") {}
    }

    @Test
    fun `an included screen changes the including one, which protects it, and previews show it (T-109)`() {
        val admin = admin()
        admin.importIfEmpty(dataDir)
        var served = admin.load()
        val before = served.get("include") ?: served.render("include")!!
        val help = served.definitions().getValue("help")
        val changed = ScreenJson.encode(help).replace("Need help?", "Ask us!")
        admin.publish("help", changed, by = "test") { served = it }
        val after = served.render("include")!!
        assertContains(after.describe(), "Ask us!")
        assertFalse(before.etag == after.etag)

        val error = assertFailsWith<IllegalArgumentException> { admin.delete("help") { served = it } }
        assertContains(error.message.orEmpty(), "unknown screen 'help'")

        val draft = """{"id":"draft","components":[{"type":"include","screen":"help"}]}"""
        assertContains(admin.describe(draft), "Ask us!")
        assertContains(admin.preview(draft, "__preview-1").render("__preview-1")!!.describe(), "Ask us!")

        // Editing a live screen to include itself or close a cycle must fail in preview just like on publish.
        val selfInclude = """{"id":"help","components":[{"type":"include","screen":"help"}]}"""
        val selfError = assertFailsWith<IllegalArgumentException> { admin.preview(selfInclude, "__preview-self") }
        assertContains(selfError.message.orEmpty(), "help includes help")

        val cycleDraft = """{"id":"help","components":[{"type":"include","screen":"include"}]}"""
        val cycleError = assertFailsWith<IllegalArgumentException> { admin.preview(cycleDraft, "__preview-cycle") }
        assertContains(cycleError.message.orEmpty(), "help includes include")
    }

    @Test
    fun `later starts keep the database and ignore the files`() {
        admin().importIfEmpty(dataDir)
        val ids = admin().load().ids()

        dataDir.resolve("screens/main.json").writeText("""{"id": "main", "title": "Changed on disk"}""")
        val restarted = admin()
        assertEquals(0, restarted.importIfEmpty(dataDir), "an existing database is never re-imported")
        assertEquals(ids, restarted.load().ids())
        assertEquals("Home", restarted.load().definitions().getValue("main").title)
    }

    @Test
    fun `the first admin comes from the environment, which is required until an account exists`() {
        val auth = AdminAuth(UserStore(AdminScreens.openDatabase(dataDir)), bcryptCost = 4)
        val missing = assertFailsWith<IllegalArgumentException> { auth.bootstrapFromEnv(null, null) }
        assertContains(missing.message!!, "COMPOSECAST_ADMIN_EMAIL")

        auth.bootstrapFromEnv("owner@example.com", "correct horse battery")
        auth.bootstrapFromEnv(null, null) // accounts exist: nothing needed
        assertNotNull(auth.login("owner@example.com", "correct horse battery"))
    }

    @Test
    fun `admin mode mounts the panel at admin, files mode does not`() {
        val database = AdminScreens.openDatabase(dataDir)
        val auth = AdminAuth(UserStore(database), bcryptCost = 4)
        val screens = LiveScreens(loadScreens(dataDir, fakeImages, fixtureData))
        val stores = AdminStores(
            AppStore(database),
            ServerSettingsStore(database),
            ScreenStore(database),
            SettingsStore(database),
        )
        for ((admin, expected) in listOf(
            AdminPanelConfig(auth, stores, AppPublishing.single(AdminPublishing(admin(), screens))) to
                HttpStatusCode.SeeOther,
            null to HttpStatusCode.NotFound,
        )) {
            testApplication {
                application { module(screens, admin) }
                val client = createClient { followRedirects = false }
                assertEquals(expected, client.get("/admin").status, "admin = $admin")
                assertEquals(HttpStatusCode.OK, client.get("/screens/main").status)
            }
        }
    }

    /** Admin mode on the test host after the first-start import, logged in as the env admin. */
    private fun adminMode(test: suspend ApplicationTestBuilder.(HttpClient, String, ScreenStore) -> Unit) {
        val admin = admin()
        admin.importIfEmpty(dataDir)
        val database = AdminScreens.openDatabase(dataDir)
        val auth = AdminAuth(UserStore(database), bcryptCost = 4)
        auth.bootstrapAdmin("owner@example.com", "correct horse battery")
        val live = LiveScreens(admin.load())
        val store = ScreenStore(database)
        val stores = AdminStores(AppStore(database), ServerSettingsStore(database), store, SettingsStore(database))
        testApplication {
            application {
                module(live, AdminPanelConfig(auth, stores, AppPublishing.single(AdminPublishing(admin, live))))
            }
            val client = createClient { followRedirects = false }
            val login = client.submitForm(
                "/admin/login",
                parameters {
                    append("email", "owner@example.com")
                    append("password", "correct horse battery")
                },
            )
            test(client, login.headers[HttpHeaders.SetCookie]!!.substringBefore(';'), store)
        }
    }

    private suspend fun HttpClient.post(cookie: String, path: String, name: String, value: String) =
        submitForm(path, parameters { append(name, value) }) { header(HttpHeaders.Cookie, cookie) }

    @Test
    fun `a draft saved in the admin panel does not change what apps get`() = adminMode { client, cookie, store ->
        val before = client.get("/screens/main").readRawBytes()
        val saved = client.post(
            cookie,
            "/admin/apps/default/screens/main",
            "json",
            """{"id": "main", "title": "Draft"}""",
        )
        assertEquals(HttpStatusCode.SeeOther, saved.status)
        assertEquals("Draft", ScreenJson.decode(store.get("main")!!.draftJson!!, "draft").title)
        assertContentEquals(before, client.get("/screens/main").readRawBytes())
    }

    @Test
    fun `publish serves the new document without a restart, rollback restores the old bytes`() =
        adminMode { client, cookie, store ->
            val before = client.get("/screens/main").readRawBytes()
            val published = client.post(
                cookie,
                "/admin/apps/default/screens/main/publish",
                "json",
                """{"id": "main", "title": "Published"}""",
            )
            assertEquals(HttpStatusCode.SeeOther, published.status)
            val after = client.get("/screens/main")
            assertEquals("Published", after.headers[Headers.SCREEN_TITLE])
            assertFalse(before.contentEquals(after.readRawBytes()))

            val imported = store.history("main").last()
            client.post(cookie, "/admin/apps/default/screens/main/rollback", "revision", imported.id.toString())
            assertContentEquals(before, client.get("/screens/main").readRawBytes(), "the imported bytes again")
            assertEquals(3, store.history("main").size, "history is append-only")
            assertEquals(admin().load().ids(), (store.live().keys.sorted()), "a restart serves the same screens")
        }

    @Test
    fun `a screen that does not build is not published and nothing changes`() = adminMode { client, cookie, store ->
        val before = client.get("/screens/main").readRawBytes()
        val liveBefore = store.get("main")!!.liveJson
        val secret = """{"id": "main", "data": {"x": {"url": "https://example.com/?k={{secret.SURELY_NOT_SET_42}}"}},
            "components": [{"type": "text", "text": "{{x.a}}"}]}"""
        val failed = client.post(cookie, "/admin/apps/default/screens/main/publish", "json", secret)
        assertEquals(HttpStatusCode.UnprocessableEntity, failed.status)
        assertContains(failed.bodyAsText(), "Not published, nothing changed")
        assertContains(failed.bodyAsText(), "SURELY_NOT_SET_42")
        assertEquals(1, store.history("main").size)
        assertContentEquals(before, client.get("/screens/main").readRawBytes())
        assertEquals(liveBefore, store.get("main")!!.liveJson, "database unchanged")
    }

    @Test
    fun `a new screen becomes available to apps once published`() = adminMode { client, cookie, _ ->
        client.post(cookie, "/admin/apps/default/screens", "id", "settings")
        assertEquals(HttpStatusCode.NotFound, client.get("/screens/settings").status)
        client.post(
            cookie,
            "/admin/apps/default/screens/settings/publish",
            "json",
            """{"id": "settings", "title": "Settings"}""",
        )
        assertEquals(HttpStatusCode.OK, client.get("/screens/settings").status)
        assertContains(client.get("/screens").bodyAsText(), "settings")
    }

    private suspend fun HttpClient.saveSettings(cookie: String, brand: BrandConfig) = submitFormWithBinaryData(
        "/admin/apps/default/settings",
        formData {
            append("name", brand.name)
            append("primaryColor", brand.primaryColor)
            append("secondaryColor", brand.secondaryColor)
            append("backgroundColor", brand.backgroundColor)
            append("surfaceColor", brand.surfaceColor.orEmpty())
            append("textColor", brand.textColor.orEmpty())
            append("outlineColor", brand.outlineColor.orEmpty())
        },
    ) { header(HttpHeaders.Cookie, cookie) }

    @Test
    fun `a brand change is served by brand and re-renders the screens without a restart`() =
        adminMode { client, cookie, _ ->
            val brand = Json.decodeFromString(BrandConfig.serializer(), client.get("/brand").bodyAsText())
            val before = client.get("/screens/main").readRawBytes()

            val changed = brand.copy(primaryColor = "#C2185B", surfaceColor = "#FFF0F5")
            assertEquals(HttpStatusCode.SeeOther, client.saveSettings(cookie, changed).status)
            assertEquals(changed, Json.decodeFromString(BrandConfig.serializer(), client.get("/brand").bodyAsText()))
            assertFalse(before.contentEquals(client.get("/screens/main").readRawBytes()), "screens re-rendered")
            assertEquals(changed, admin().load().brand, "a restart serves the same brand")

            val invalid = client.saveSettings(cookie, changed.copy(secondaryColor = "pink"))
            assertEquals(HttpStatusCode.UnprocessableEntity, invalid.status)
            assertContains(invalid.bodyAsText(), "secondaryColor: expected #RRGGBB or #AARRGGBB, was &#39;pink&#39;")
            assertEquals(changed, Json.decodeFromString(BrandConfig.serializer(), client.get("/brand").bodyAsText()))
        }

    @Test
    fun `a preview is served to apps under its own id, nothing else changes`() = adminMode { client, cookie, store ->
        val before = client.get("/screens/main").readRawBytes()
        val page = client.post(
            cookie,
            "/admin/apps/default/screens/main/preview",
            "json",
            """{"id": "main", "title": "Draft preview"}""",
        )
        assertEquals(HttpStatusCode.OK, page.status)
        val previewId = Regex("/connect\\?screen=(__preview-[0-9a-f]{32})").find(page.bodyAsText())!!.groupValues[1]

        val preview = client.get("/screens/$previewId")
        assertEquals(HttpStatusCode.OK, preview.status)
        assertEquals("Draft+preview", preview.headers[Headers.SCREEN_TITLE])
        assertContentEquals(before, client.get("/screens/main").readRawBytes(), "the live screen is unchanged")
        assertNull(store.get("main")!!.draftJson)
        assertFalse(previewId in client.get("/screens").bodyAsText(), "previews are not listed")
        assertEquals(HttpStatusCode.NotFound, client.get("/screens/__preview-0000").status)

        val connect = client.get("/connect?screen=$previewId").bodyAsText()
        assertContains(connect, "&amp;screen=$previewId")
        assertEquals(HttpStatusCode.BadRequest, client.get("/connect?screen=..%2Fx").status)
    }

    @Test
    fun `an edit saved in the panel reaches a phone showing the preview within a second (T-032)`() =
        adminMode { client, cookie, _ ->
            val page = client.post(
                cookie,
                "/admin/apps/default/screens/main/preview",
                "json",
                """{"id": "main", "title": "T"}""",
            )
            val previewId = Regex("/connect\\?screen=(__preview-[0-9a-f]{32})").find(page.bodyAsText())!!.groupValues[1]
            assertEquals("500", client.get("/screens/$previewId").headers[Headers.LIVE], "previews are live")
            val again = client.post(
                cookie,
                "/admin/apps/default/screens/main/preview",
                "json",
                """{"id": "main", "title": "T"}""",
            )
            assertContains(again.bodyAsText(), previewId, message = "the same QR code: no new scan")

            createClient { install(WebSockets) }.webSocket("/screens/$previewId/live") {
                val first = Documents.describe((withTimeout(5_000) { incoming.receive() } as Frame.Binary).readBytes())
                assertFalse("Edited on the panel" in first)

                val started = System.nanoTime()
                val saved = client.post(
                    cookie,
                    "/admin/apps/default/screens/main",
                    "json",
                    """{"id": "main", "title": "T", "components": [{"type": "text", "text": "Edited on the panel"}]}""",
                )
                assertEquals(HttpStatusCode.SeeOther, saved.status)
                val next = Documents.describe((withTimeout(5_000) { incoming.receive() } as Frame.Binary).readBytes())
                val ms = (System.nanoTime() - started) / 1_000_000
                assertTrue("Edited " in next, next)
                assertFalse("DOC_DATA_UPDATE" in next, "an edit is a full document (text re-measured)")
                assertTrue(ms < 2_000, "took $ms ms")

                // Logging out ends the preview: the stream closes, GET answers 404.
                client.post(cookie, "/admin/logout", "x", "y")
                val close = withTimeout(5_000) { closeReason.await() }
                assertEquals(CloseReason.Codes.CANNOT_ACCEPT.code, close?.code)
            }
            assertEquals(HttpStatusCode.NotFound, client.get("/screens/$previewId").status)
        }

    @Test
    fun `setting a home screen exposes it in brand and keeps main distinct`() = adminMode { client, cookie, store ->
        store.saveDraft("shows", """{"id": "shows", "title": "TV Shows"}""")
        val shows = client.post(
            cookie,
            "/admin/apps/default/screens/shows/publish",
            "json",
            """{"id": "shows", "title": "TV Shows"}""",
        )
        assertEquals(HttpStatusCode.SeeOther, shows.status)
        val setHome = client.post(cookie, "/admin/apps/default/screens/shows/home", "x", "1")
        assertEquals(HttpStatusCode.SeeOther, setHome.status)

        val brand = Json.decodeFromString(BrandConfig.serializer(), client.get("/brand").bodyAsText())
        assertEquals("shows", brand.homeScreen)
        assertEquals("Home", client.get("/screens/main").headers[Headers.SCREEN_TITLE])
        assertEquals("TV+Shows", client.get("/screens/shows").headers[Headers.SCREEN_TITLE])

        // Re-publishing a screen with identical body but different title must change the ETag (no 304).
        val before = client.get("/screens/shows")
        client.post(
            cookie,
            "/admin/apps/default/screens/shows/publish",
            "json",
            """{"id": "shows", "title": "Shows v2"}""",
        )
        val updated = client.get("/screens/shows") {
            header(HttpHeaders.IfNoneMatch, before.headers[HttpHeaders.ETag]!!)
        }
        assertEquals(HttpStatusCode.OK, updated.status)
        assertEquals("Shows+v2", updated.headers[Headers.SCREEN_TITLE])

        val removed = client.post(cookie, "/admin/apps/default/screens/shows/delete", "x", "1")
        assertEquals(HttpStatusCode.UnprocessableEntity, removed.status, "cannot delete active home screen")
        client.post(cookie, "/admin/apps/default/screens/main/home", "x", "1")
        assertEquals(
            HttpStatusCode.SeeOther,
            client.post(cookie, "/admin/apps/default/screens/shows/delete", "x", "1").status,
        )
        assertEquals(HttpStatusCode.NotFound, client.get("/screens/shows").status)
        assertFalse("shows" in client.get("/screens").bodyAsText())
    }

    @Test
    fun `custom components are imported, re-render screens when published and cannot break live screens (T-049)`() {
        val admin = admin()
        admin.importIfEmpty(dataDir)
        val store = io.composecast.server.store.ComponentStore(AdminScreens.openDatabase(dataDir))
        assertEquals(setOf("parcel-tile", "promo-card"), store.live().keys)
        var served = admin.load()
        val before = served.render("custom")!!.document

        val tile = io.composecast.protocol.ComponentJson.decode(store.live().getValue("parcel-tile"), "t")
        val darker = tile.copy(
            version = 2,
            params = tile.params + ("background" to tile.params.getValue("background").copy(default = "#000000")),
        )
        admin.publishComponent("parcel-tile", io.composecast.protocol.ComponentJson.encode(darker), "a@x") {
            served = it
        }
        assertTrue(!before.contentEquals(served.render("custom")!!.document), "the screen uses the new version")
        assertEquals(2, store.history("parcel-tile").size)

        // A new required param the live screen does not pass would break it: refused, nothing changes.
        val broken = darker.copy(params = darker.params + ("badge" to io.composecast.protocol.ComponentParam()))
        assertFailsWith<IllegalArgumentException> {
            admin.publishComponent("parcel-tile", io.composecast.protocol.ComponentJson.encode(broken), "a@x") {}
        }
        assertFailsWith<IllegalArgumentException> { admin.deleteComponent("parcel-tile") {} }
        assertEquals(2, store.history("parcel-tile").size)

        // The editor's phone image: the component alone with its sample arguments.
        assertTrue(admin.componentDocument(io.composecast.protocol.ComponentJson.encode(darker)).isNotEmpty())
    }

    @Test
    fun `publishing the first screen of an empty app sets it as the home screen and serves brand`() = testApplication {
        val db = AdminScreens.openDatabase(Files.createTempDirectory("composecast-first-home"))
        val apps = AppStore(db)
        apps.create("xtb", "XTB")
        val live = LiveScreens.fromStore(apps) { slug ->
            val appAdmin = AdminScreens(
                ScreenStore(db).forApp(slug),
                SettingsStore(db).forApp(slug),
                fakeImages,
                fixtureData,
                apps = apps,
            )
            LiveScreens.AppSlot(slug, appAdmin.load(), appAdmin.homeScreen())
        }
        val publishing = MultiAppPublishing(db, apps, live, fakeImages, fixtureData)
        application { module(live) }

        // Before publishing, the empty app has no home screen and /brand returns 404.
        assertEquals(HttpStatusCode.NotFound, client.get("/xtb/brand").status)

        // Publishing the first screen makes it the home screen; /brand now returns 200 with it.
        publishing.forApp("xtb").publish("home", """{"id": "home", "title": "Markets"}""", "owner@example.com")
        val brandResponse = client.get("/xtb/brand")
        assertEquals(HttpStatusCode.OK, brandResponse.status)
        val brand = Json.decodeFromString(BrandConfig.serializer(), brandResponse.bodyAsText())
        assertEquals("XTB", brand.name)
        assertEquals("home", brand.homeScreen)
        assertEquals(HttpStatusCode.OK, client.get("/xtb/screens/home").status)

        // Publishing a second screen keeps the first one as home.
        publishing.forApp("xtb").publish("details", """{"id": "details", "title": "Details"}""", "owner@example.com")
        val afterSecond = Json.decodeFromString(BrandConfig.serializer(), client.get("/xtb/brand").bodyAsText())
        assertEquals("home", afterSecond.homeScreen)
    }
}
