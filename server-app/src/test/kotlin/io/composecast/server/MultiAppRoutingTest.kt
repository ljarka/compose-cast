package io.composecast.server

import io.composecast.protocol.BrandConfig
import io.composecast.protocol.ErrorResponse
import io.composecast.protocol.Headers
import io.composecast.protocol.PublicApp
import io.composecast.protocol.ScreenJson
import io.composecast.server.sdk.ImageLoader
import io.composecast.server.store.AppSlug
import io.composecast.server.store.AppStore
import io.composecast.server.store.ComponentStore
import io.composecast.server.store.MediaStore
import io.composecast.server.store.ScreenStore
import io.composecast.server.store.SettingsStore
import io.composecast.server.store.StoreDatabase
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import io.ktor.websocket.Frame
import io.ktor.websocket.readBytes
import kotlinx.serialization.json.Json
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Multi-app serving under `/{slug}`, root compatibility, and `GET /apps` (T-090, ADR 0062). */
class MultiAppRoutingTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val fakeImages = ImageLoader { ByteArray(0) }

    private fun multiAppServer(): Triple<StoreDatabase, AppStore, LiveScreens> {
        val db = StoreDatabase.open(Files.createTempDirectory("composecast-multi").resolve("compose-cast.db"))
        val apps = AppStore(db)
        apps.rename(AppSlug.DEFAULT, "Allegro")
        apps.create("inpost", "InPost")

        ScreenStore(db).forApp(AppSlug.DEFAULT)
            .publish("main", """{"id":"main","title":"Allegro Home","components":[]}""", "admin")
        ScreenStore(db).forApp("inpost")
            .publish("main", """{"id":"main","title":"InPost Home","components":[]}""", "admin")

        SettingsStore(db).forApp(AppSlug.DEFAULT)[SettingsStore.BRAND] =
            Json.encodeToString(BrandConfig.serializer(), BrandConfig("Old Allegro", "#FF5A00", "#111111"))
        SettingsStore(db).forApp("inpost")[SettingsStore.BRAND] =
            Json.encodeToString(BrandConfig.serializer(), BrandConfig("InPost", "#FFCC00", "#222222"))

        MediaStore(db).forApp(AppSlug.DEFAULT).save("hero.png", "image/png", byteArrayOf(1, 2, 3), "a")
        MediaStore(db).forApp("inpost").save("hero.png", "image/png", byteArrayOf(4, 5, 6), "b")

        val live = LiveScreens.fromStore(apps) { slug ->
            val media = MediaStore(db).forApp(slug)
            val admin = AdminScreens(
                ScreenStore(db).forApp(slug),
                SettingsStore(db).forApp(slug),
                fakeImages,
                components = ComponentStore(db).forApp(slug),
                media = media,
                apps = apps,
            )
            LiveScreens.AppSlot(slug, admin.load(), admin.homeScreen(), media)
        }
        return Triple(db, apps, live)
    }

    @Test
    fun `two apps serve different main screens, default also at root with same ETag, and GET apps lists both`() =
        testApplication {
            val (_, _, live) = multiAppServer()
            application { module(live) }

            val defaultBySlug = client.get("/default/screens/main")
            val defaultAtRoot = client.get("/screens/main")
            val inpost = client.get("/inpost/screens/main")

            assertEquals(HttpStatusCode.OK, defaultBySlug.status)
            assertEquals(HttpStatusCode.OK, defaultAtRoot.status)
            assertEquals(HttpStatusCode.OK, inpost.status)

            assertEquals("Allegro+Home", defaultBySlug.headers[Headers.SCREEN_TITLE])
            assertEquals("Allegro+Home", defaultAtRoot.headers[Headers.SCREEN_TITLE])
            assertEquals("InPost+Home", inpost.headers[Headers.SCREEN_TITLE])
            assertEquals(defaultBySlug.headers[HttpHeaders.ETag], defaultAtRoot.headers[HttpHeaders.ETag])
            assertNotEquals(defaultBySlug.headers[HttpHeaders.ETag], inpost.headers[HttpHeaders.ETag])

            val appsResponse = client.get("/apps") {
                header(HttpHeaders.Host, "cast.example.com")
                header("X-Forwarded-Proto", "https")
            }
            assertEquals(HttpStatusCode.OK, appsResponse.status)
            assertEquals("no-cache", appsResponse.headers[HttpHeaders.CacheControl])
            val listed = json.decodeFromString<List<PublicApp>>(appsResponse.bodyAsText())
            assertEquals(
                listOf(
                    PublicApp("default", "Allegro", true, "https://cast.example.com/default"),
                    PublicApp("inpost", "InPost", false, "https://cast.example.com/inpost"),
                ),
                listed,
            )

            // Brand name uses apps.name (single source of truth).
            val brand = json.decodeFromString(BrandConfig.serializer(), client.get("/default/brand").bodyAsText())
            assertEquals("Allegro", brand.name)

            // Unknown slug returns 404 unknown_app.
            val unknown = client.get("/unknown/brand")
            assertEquals(HttpStatusCode.NotFound, unknown.status)
            assertEquals("unknown_app", json.decodeFromString<ErrorResponse>(unknown.bodyAsText()).code)
        }

    @Test
    fun `zero apps returns 404 unknown_app at root and empty list from GET apps`() = testApplication {
        val (_, apps, live) = multiAppServer()
        apps.delete("inpost")
        apps.delete(AppSlug.DEFAULT)
        application { module(live) }

        val root = client.get("/screens/main")
        assertEquals(HttpStatusCode.NotFound, root.status)
        assertEquals("unknown_app", json.decodeFromString<ErrorResponse>(root.bodyAsText()).code)

        val listed = json.decodeFromString<List<PublicApp>>(client.get("/apps").bodyAsText())
        assertTrue(listed.isEmpty())
    }

    @Test
    fun `media assets, connect links, and draft previews are isolated per app`() = testApplication {
        val (db, apps, live) = multiAppServer()
        application { module(live) }

        assertContentEquals(byteArrayOf(1, 2, 3), client.get("/default/media/hero.png").readRawBytes())
        assertContentEquals(byteArrayOf(1, 2, 3), client.get("/media/hero.png").readRawBytes())
        assertContentEquals(byteArrayOf(4, 5, 6), client.get("/inpost/media/hero.png").readRawBytes())

        val inpostConnect = client.get("/inpost/connect") {
            header(HttpHeaders.Host, "cast.example.com")
            header("X-Forwarded-Proto", "https")
        }.bodyAsText()
        assertTrue("url=https%3A%2F%2Fcast.example.com%2Finpost" in inpostConnect, inpostConnect)

        // Draft preview of default app is served under /default (and root) but not under /inpost.
        val adminDefault = AdminScreens(
            ScreenStore(db).forApp(AppSlug.DEFAULT),
            SettingsStore(db).forApp(AppSlug.DEFAULT),
            fakeImages,
            apps = apps,
        )
        val previewJson = ScreenJson.encode(
            ScreenJson.check("""{"id":"main","title":"Draft","components":[]}""").screen!!,
        )
        val previewId = live.previews.open("owner@ex.com", "main", AppSlug.DEFAULT) {
            adminDefault.preview(previewJson, it)
        }
        assertEquals(HttpStatusCode.OK, client.get("/default/screens/$previewId").status)
        assertEquals(HttpStatusCode.OK, client.get("/screens/$previewId").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/inpost/screens/$previewId").status)
    }

    @Test
    fun `live screens of two apps use separate hub feeds and do not cross-notify`() = testApplication {
        val db = StoreDatabase.open(Files.createTempDirectory("composecast-live-multi").resolve("compose-cast.db"))
        val apps = AppStore(db)
        apps.create("inpost", "InPost")

        ScreenStore(db).forApp(AppSlug.DEFAULT).publish(
            "ticker",
            """{"id":"ticker","title":"Allegro Live","live":{"everyMs":100},"components":[{"type":"text","text":"A"}]}""",
            "admin",
        )
        ScreenStore(db).forApp("inpost").publish(
            "ticker",
            """{"id":"ticker","title":"InPost Live","live":{"everyMs":100},"components":[{"type":"text","text":"B"}]}""",
            "admin",
        )
        val live = LiveScreens.fromStore(apps) { slug ->
            val admin = AdminScreens(ScreenStore(db).forApp(slug), SettingsStore(db).forApp(slug), fakeImages)
            LiveScreens.AppSlot(slug, admin.load(), admin.homeScreen())
        }
        application { module(live) }

        val wsClient = createClient { install(WebSockets) }
        var frameA = ByteArray(0)
        var frameB = ByteArray(0)
        wsClient.webSocket("/default/screens/ticker/live") {
            frameA = (incoming.receive() as Frame.Binary).readBytes()
        }
        wsClient.webSocket("/inpost/screens/ticker/live") {
            frameB = (incoming.receive() as Frame.Binary).readBytes()
        }
        assertTrue(frameA.isNotEmpty() && frameB.isNotEmpty())
        assertFalse(frameA.contentEquals(frameB), "two apps with same live screen id must receive their own documents")
    }
}
