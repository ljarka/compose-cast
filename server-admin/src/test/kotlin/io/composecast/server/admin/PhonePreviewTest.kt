package io.composecast.server.admin

import com.sun.net.httpserver.HttpServer
import io.composecast.protocol.Component
import io.composecast.protocol.ScreenDefinition
import io.composecast.protocol.ScreenJson
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import java.net.InetSocketAddress
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** T-048: the editor's phone frame, `phone.png`, and the renderer client. */
class PhonePreviewTest {
    private val host = AdminTestHost()
    private val live = ScreenJson.encode(
        ScreenDefinition(id = "main", title = "Home", components = listOf(Component.Text("Live"))),
    )
    private val draft = ScreenJson.encode(
        ScreenDefinition(id = "main", title = "Home", components = listOf(Component.Text("Draft"))),
    )

    /** Renders to "png:<document>", so tests see what was sent. */
    private val rendered = mutableListOf<String>()
    private val fake = PhoneRenderer { document ->
        "png:${document.decodeToString()}".toByteArray().also {
            rendered +=
                it.decodeToString()
        }
    }

    private suspend fun HttpClient.page(cookie: String, path: String) = get(path) { header(HttpHeaders.Cookie, cookie) }

    @Test
    fun `without a renderer the editor has no phone frame and no image route`() = host.run { client ->
        host.screens.publish("main", live, by = "import")
        val cookie = with(host) { client.loginAs(Role.EDITOR) }

        assertFalse("phone.png" in client.page(cookie, "/admin/apps/default/screens/main").bodyAsText())
        assertEquals(HttpStatusCode.NotFound, client.page(cookie, "/admin/apps/default/screens/main/phone.png").status)
    }

    @Test
    fun `the editor shows the saved draft in a phone frame`() = host.run(phoneRenderer = fake) { client ->
        host.screens.publish("main", live, by = "import")
        host.screens.saveDraft("main", draft)
        val cookie = with(host) { client.loginAs(Role.EDITOR) }

        assertContains(
            client.page(cookie, "/admin/apps/default/screens/main").bodyAsText(),
            "src=\"/admin/apps/default/screens/main/phone.png\"",
        )
        assertContains(
            client.page(cookie, "/admin/apps/default/screens/main/visual").bodyAsText(),
            "src=\"/admin/apps/default/screens/main/phone.png\"",
        )
        val image = client.page(cookie, "/admin/apps/default/screens/main/phone.png")
        assertEquals(ContentType.Image.PNG, image.contentType())
        assertEquals("png:rc:$draft", image.bodyAsText()) // the draft, rendered by publishing.document
    }

    @Test
    fun `the selected component is framed in the preview only`() = host.run(phoneRenderer = fake) { client ->
        host.screens.publish("main", live, by = "import")
        host.screens.saveDraft("main", draft)
        val cookie = with(host) { client.loginAs(Role.EDITOR) }

        val page = client.page(cookie, "/admin/apps/default/screens/main/visual?node=components.0").bodyAsText()
        // Selection frame is drawn client-side in #phone-overlay (#phone-selected) without re-rendering phone.png.
        assertContains(page, "src=\"/admin/apps/default/screens/main/phone.png\"")
        assertFalse("phone.png?node" in page)
        assertContains(page, "data-selected=\"components.0\"")
        assertContains(page, "id=\"phone-selected\"")
        val framed = client.page(cookie, "/admin/apps/default/screens/main/phone.png?node=components.0").bodyAsText()
        assertContains(
            framed,
            "\"border\":{\"width\":${PreviewHighlight.WIDTH},\"color\":\"${PreviewHighlight.COLOR}\"}",
        )
        assertContains(framed, "Draft")
        assertEquals(draft, host.screens.get("main")?.draftJson) // nothing saved

        // The screen, a list heading or an unknown path: the screen as it is, no frame.
        assertFalse("phone.png?node" in client.page(cookie, "/admin/apps/default/screens/main/visual").bodyAsText())
        for (node in listOf("", "components", "components.7", "data.x")) {
            assertEquals(
                "png:rc:$draft",
                client.page(cookie, "/admin/apps/default/screens/main/phone.png?node=$node").bodyAsText(),
            )
        }
    }

    @Test
    fun `framing keeps the component's own modifier and replaces only its border`() {
        val json = """{"title":"T","components":[{"type":"column","children":[""" +
            """{"type":"text","text":"A","modifier":{"padding":8,"border":{"width":1,"color":"#000000"}}}]}]}"""
        val framed = PreviewHighlight.apply(json, "components.0.children.0")!!
        assertContains(framed, "\"padding\":${8 + PreviewHighlight.WIDTH}") // content moves inside the frame
        assertContains(framed, "\"color\":\"${PreviewHighlight.COLOR}\"")
        assertFalse("#000000" in framed)
        val button = PreviewHighlight.apply(
            """{"title":"T","components":[{"type":"button","label":"Go"}]}""",
            "components.0",
        )!!
        assertFalse("padding" in button) // keeps the built-in button padding (an explicit one would replace it)
        assertContains(button, PreviewHighlight.COLOR)
        assertEquals(null, PreviewHighlight.apply("not json", "components.0"))
    }

    @Test
    fun `a selected repeat frames a container of its items that the screen accepts`() {
        val repeat = """{"type":"repeat","items":"shop.items","template":[{"type":"text","text":"{{item.title}}"}]}"""
        fun screen(components: String) =
            """{"id":"s","title":"T","data":{"shop":{"url":"https://example.com"}},"components":[$components]}"""
        val cases = mapOf(
            screen(repeat) to "components.0",
            screen("""{"type":"column","spacing":8,"children":[$repeat]}""") to "components.0.children.0",
            screen("""{"type":"row","spacing":4,"children":[$repeat]}""") to "components.0.children.0",
            screen("""{"type":"box","children":[$repeat]}""") to "components.0.children.0",
            screen("""{"type":"grid","columns":2,"children":[$repeat]}""") to "components.0.children.0",
            screen("""{"type":"carousel","children":[$repeat]}""") to "components.0.children.0",
        )
        for ((json, path) in cases) {
            val framed = assertNotNull(PreviewHighlight.apply(json, path), path)
            assertEquals(emptyList(), ScreenJson.check(framed).problems, framed)
            assertContains(framed, PreviewHighlight.COLOR)
            assertContains(framed, "\"type\":\"repeat\"") // the items are still bound by the repeat
        }
        val inColumn = PreviewHighlight.apply(cases.entries.elementAt(1).key, "components.0.children.0")!!
        assertContains(inColumn, "\"children\":[{\"type\":\"column\",\"spacing\":8") // same spacing as the parent
        val inRow = PreviewHighlight.apply(cases.entries.elementAt(2).key, "components.0.children.0")!!
        assertContains(inRow, "\"children\":[{\"type\":\"row\",\"spacing\":4")
        val inGrid = PreviewHighlight.apply(cases.entries.elementAt(4).key, "components.0.children.0")!!
        assertContains(inGrid, "\"children\":[{\"type\":\"repeat\"") // no wrapper cell: each item is framed
        val inCarousel = PreviewHighlight.apply(cases.entries.elementAt(5).key, "components.0.children.0")!!
        assertContains(inCarousel, "\"children\":[{\"type\":\"repeat\"") // nor one page of all items
    }

    @Test
    fun `a viewer sees the phone frame too`() = host.run(phoneRenderer = fake) { client ->
        host.screens.publish("main", live, by = "import")
        val cookie = with(host) { client.loginAs(Role.VIEWER) }

        assertEquals("png:rc:$live", client.page(cookie, "/admin/apps/default/screens/main/phone.png").bodyAsText())
    }

    @Test
    fun `failures are an escaped message in the frame, not a broken image`() = host.run(
        phoneRenderer = { error("renderer <down>") },
    ) { client ->
        host.screens.publish("main", live, by = "import")
        val cookie = with(host) { client.loginAs(Role.EDITOR) }

        val down = client.page(cookie, "/admin/apps/default/screens/main/phone.png")
        assertEquals(HttpStatusCode.OK, down.status)
        assertEquals(ContentType.Image.SVG, down.contentType())
        assertContains(down.headers["Content-Security-Policy"].orEmpty(), "default-src 'none'")
        val svg = down.bodyAsText()
        assertContains(svg, "No phone preview")
        assertContains(svg, "renderer &lt;down&gt;")
        assertFalse("<down>" in svg)

        host.failWith = "secret NAME is not set"
        assertContains(
            client.page(cookie, "/admin/apps/default/screens/main/phone.png").bodyAsText(),
            "Cannot build this screen",
        )
    }

    @Test
    fun `the cache asks the renderer once per document`() {
        val cached = CachingPhoneRenderer(fake, size = 2)
        repeat(3) { cached.png("a".toByteArray()) }
        cached.png("b".toByteArray())
        cached.png("c".toByteArray()) // evicts "a" (least recently used)
        cached.png("a".toByteArray())
        assertEquals(listOf("png:a", "png:b", "png:c", "png:a"), rendered)
    }

    @Test
    fun `the HTTP client posts the document and reports the service's errors`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/render") { exchange ->
                val body = exchange.requestBody.readAllBytes()
                val bad = body.decodeToString() == "bad"
                val status = if (bad) 400 else 200
                val answer = if (bad) "not a document".toByteArray() else "png:".toByteArray() + body
                exchange.sendResponseHeaders(status, answer.size.toLong())
                exchange.responseBody.use { it.write(answer) }
            }
            start()
        }
        try {
            val renderer = HttpPhoneRenderer("http://127.0.0.1:${server.address.port}/")
            assertContentEquals("png:doc".toByteArray(), renderer.png("doc".toByteArray()))
            val error = assertFailsWith<IllegalStateException> { renderer.png("bad".toByteArray()) }
            assertContains(error.message.orEmpty(), "400: not a document")
        } finally {
            server.stop(0)
        }
        val down = assertFailsWith<IllegalStateException> { HttpPhoneRenderer("http://127.0.0.1:1").png(ByteArray(1)) }
        assertTrue("not reachable" in down.message.orEmpty())
    }

    @Test
    fun `placeholder text wraps and stays inside the frame`() {
        val svg = placeholderSvg("Title", "word ".repeat(200))
        assertEquals(1 + 8, Regex("<text ").findAll(svg).count()) // title + at most 8 lines
    }

    /** A phone-sized PNG (1078×2399, like the preview renderer's) for the thumbnail tests. */
    private val phonePng: ByteArray = run {
        val image = java.awt.image.BufferedImage(1078, 2399, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(image, "png", it) }.toByteArray()
    }

    @Test
    fun `the Screens list shows a small phone image per screen, only with a renderer`() =
        host.run(phoneRenderer = { phonePng }) { client ->
            host.screens.publish("main", live, by = "import")
            val cookie = with(host) { client.loginAs(Role.VIEWER) }
            assertContains(
                client.page(cookie, "/admin/apps/default/screens").bodyAsText(),
                "data-base-src=\"/admin/apps/default/screens/main/thumb.png\"",
            )

            val thumb = client.page(cookie, "/admin/apps/default/screens/main/thumb.png")
            assertEquals(ContentType.Image.PNG, thumb.contentType())
            val image = javax.imageio.ImageIO.read(thumb.bodyAsBytes().inputStream())
            assertEquals(THUMB_WIDTH, image.width)
            assertEquals(2399 * THUMB_WIDTH / 1078, image.height) // aspect kept
            assertEquals(
                HttpStatusCode.NotFound,
                client.page(cookie, "/admin/apps/default/screens/nope/thumb.png").status,
            )
        }

    @Test
    fun `an unchanged thumbnail is a 304 without asking the renderer, a changed one renders again`() {
        var renders = 0
        host.run(phoneRenderer = {
            renders++
            phonePng
        }) { client ->
            host.screens.publish("main", live, by = "import")
            val cookie = with(host) { client.loginAs(Role.VIEWER) }
            suspend fun thumb(etag: String? = null) =
                client.get("/admin/apps/default/screens/main/thumb.png?theme=light") {
                    header(HttpHeaders.Cookie, cookie)
                    etag?.let { header(HttpHeaders.IfNoneMatch, it) }
                }

            val first = thumb()
            val etag = assertNotNull(first.headers[HttpHeaders.ETag])
            assertEquals("private, no-cache", first.headers[HttpHeaders.CacheControl])
            assertEquals(1, renders)

            val again = thumb(etag)
            assertEquals(HttpStatusCode.NotModified, again.status)
            assertEquals(1, renders) // the browser's copy is current: no render

            host.screens.saveDraft("main", draft)
            val changed = thumb(etag)
            assertEquals(HttpStatusCode.OK, changed.status)
            assertTrue(changed.headers[HttpHeaders.ETag] != etag)
            assertEquals(2, renders)
        }
    }

    @Test
    fun `an error placeholder is never cached by the browser`() =
        host.run(phoneRenderer = { error("renderer down") }) { client ->
            host.screens.publish("main", live, by = "import")
            val cookie = with(host) { client.loginAs(Role.VIEWER) }
            val thumb = client.page(cookie, "/admin/apps/default/screens/main/thumb.png")
            assertEquals(ContentType.Image.SVG, thumb.contentType())
            assertEquals(null, thumb.headers[HttpHeaders.ETag])
            assertEquals("no-store", thumb.headers[HttpHeaders.CacheControl])
        }

    @Test
    fun `without a renderer the Screens list has no images`() = host.run { client ->
        host.screens.publish("main", live, by = "import")
        val cookie = with(host) { client.loginAs(Role.EDITOR) }
        assertFalse("thumb.png" in client.page(cookie, "/admin/apps/default/screens").bodyAsText())
        assertEquals(HttpStatusCode.NotFound, client.page(cookie, "/admin/apps/default/screens/main/thumb.png").status)
    }

    @Test
    fun `a thumbnail that cannot be drawn is the SVG message, not a broken image`() =
        host.run(phoneRenderer = { error("renderer down") }) { client ->
            host.screens.publish("main", live, by = "import")
            val cookie = with(host) { client.loginAs(Role.EDITOR) }
            val thumb = client.page(cookie, "/admin/apps/default/screens/main/thumb.png")
            assertEquals(ContentType.Image.SVG, thumb.contentType())
            assertContains(thumb.bodyAsText(), "renderer down")
        }

    @Test
    fun `a component thumbnail is cut to the component and scaled`() {
        val image = java.awt.image.BufferedImage(1078, 2399, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        g.color = java.awt.Color.WHITE
        g.fillRect(0, 0, 1078, 2399)
        g.color = java.awt.Color.RED
        g.fillRect(40, 0, 1000, 400) // the component: 400 px at the top
        g.dispose()
        val png = java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(image, "png", it) }.toByteArray()

        val thumb = javax.imageio.ImageIO.read(componentThumbnail(png).inputStream())
        assertEquals(COMPONENT_THUMB_WIDTH, thumb.width)
        val expected = (400 + 2399 / 100) * COMPONENT_THUMB_WIDTH / 1078 // the band + a 1% margin
        assertTrue(kotlin.math.abs(thumb.height - expected) <= 1, "height ${thumb.height}, expected ~$expected")
    }

    @Test
    fun `phone preview forwards theme=dark, caches themes separately, and editor renders switchers`() {
        val calls = mutableListOf<String>()
        val themedRenderer = object : PhoneRenderer {
            override fun png(document: ByteArray) = png(document, false)
            override fun png(document: ByteArray, dark: Boolean): ByteArray {
                val tag = if (dark) "dark" else "light"
                calls += tag
                return "$tag:${document.decodeToString()}".toByteArray()
            }
        }
        val cached = CachingPhoneRenderer(themedRenderer, size = 4)
        assertEquals("light:doc", cached.png("doc".toByteArray(), false).decodeToString())
        assertEquals("dark:doc", cached.png("doc".toByteArray(), true).decodeToString())
        assertEquals("dark:doc", cached.png("doc".toByteArray(), true).decodeToString())
        assertEquals(listOf("light", "dark"), calls)

        host.run(phoneRenderer = themedRenderer) { client ->
            host.screens.publish("main", live, by = "import")
            val cookie = with(host) { client.loginAs(Role.EDITOR) }
            val editor = client.page(cookie, "/admin/apps/default/screens/main").bodyAsText()
            assertContains(editor, """id="theme-toggle"""")
            assertContains(editor, """data-preview-toggle="true"""")
            assertContains(editor, """data-preview-mode="dark"""")
            assertEquals(
                "light:rc:$live",
                client.page(cookie, "/admin/apps/default/screens/main/phone.png").bodyAsText(),
            )
            assertEquals(
                "dark:rc:$live",
                client.page(cookie, "/admin/apps/default/screens/main/phone.png?theme=dark").bodyAsText(),
            )
        }
    }

    @Test
    fun `PreviewLayoutTags stamps components and repeat templates while keeping screen valid`() {
        val json = """{"id":"s","title":"T","data":{"shop":{"url":"https://example.com"}},"components":[""" +
            """{"type":"column","children":[""" +
            """{"type":"text","text":"Hi","modifier":{"semantics":{"hidden":true}}},""" +
            """{"type":"repeat","items":"shop.items","template":[{"type":"text","text":"{{item.title}}"}]}""" +
            """]}]}"""
        val tagged = PreviewLayoutTags.apply(json)
        assertEquals(emptyList(), ScreenJson.check(tagged).problems, tagged)
        assertContains(tagged, "${PreviewLayoutTags.PREFIX}components.0")
        assertContains(tagged, "${PreviewLayoutTags.PREFIX}components.0.children.0")
        assertContains(tagged, "${PreviewLayoutTags.PREFIX}components.0.children.1.template.0")
        assertFalse("\"hidden\":true" in tagged)
    }

    @Test
    fun `phone-layout json returns enriched bounds and caches layout renders`() {
        var layoutCalls = 0
        val layoutRenderer = object : PhoneRenderer {
            override fun png(document: ByteArray) = phonePng
            override fun renderWithLayout(document: ByteArray, dark: Boolean): PhoneRenderResult {
                layoutCalls++
                return PhoneRenderResult(
                    png = phonePng,
                    layout = PhoneLayout(
                        width = 1078,
                        height = 2399,
                        nodes = listOf(
                            RenderedLayoutNode("${PreviewLayoutTags.PREFIX}components.0", 20, 40, 1058, 200),
                            RenderedLayoutNode("unrelated-accessibility-label", 0, 0, 100, 100),
                        ),
                    ),
                )
            }
        }
        val cached = CachingPhoneRenderer(layoutRenderer, size = 4)
        host.run(phoneRenderer = cached) { client ->
            host.screens.publish("main", live, by = "import")
            val cookie = with(host) { client.loginAs(Role.EDITOR) }

            val first = client.page(cookie, "/admin/apps/default/screens/main/phone-layout.json")
            assertEquals(HttpStatusCode.OK, first.status)
            assertEquals(ContentType.Application.Json, first.contentType()?.withoutParameters())
            val body = first.bodyAsText()
            assertContains(body, "\"width\":1078")
            assertContains(body, "\"path\":\"components.0\"")
            assertContains(body, "\"type\":\"text\"")
            assertFalse("unrelated-accessibility-label" in body)

            // Second fetch hits CachingPhoneRenderer without invoking the renderer again.
            assertEquals(body, client.page(cookie, "/admin/apps/default/screens/main/phone-layout.json").bodyAsText())
            assertEquals(1, layoutCalls)
        }
    }

    @Test
    fun `HttpPhoneRenderer parses format=json layout and falls back on raw png`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/render") { exchange ->
                val query = exchange.requestURI.rawQuery.orEmpty()
                if ("format=json" in query && exchange.requestBody.readAllBytes().decodeToString() == "json") {
                    val encoded = java.util.Base64.getEncoder().encodeToString("png:ok".toByteArray())
                    val nodeJson = """{"d":"__cc_node:components.0","l":10,"t":20,"r":300,"b":80}"""
                    val body = """{"png":"$encoded","width":411,"height":914,"nodes":[$nodeJson]}""".toByteArray()
                    exchange.responseHeaders.add("Content-Type", "application/json")
                    exchange.sendResponseHeaders(200, body.size.toLong())
                    exchange.responseBody.use { it.write(body) }
                } else {
                    val body = "png:fallback".toByteArray()
                    exchange.responseHeaders.add("Content-Type", "image/png")
                    exchange.sendResponseHeaders(200, body.size.toLong())
                    exchange.responseBody.use { it.write(body) }
                }
            }
            start()
        }
        try {
            val renderer = HttpPhoneRenderer("http://127.0.0.1:${server.address.port}")
            val withLayout = renderer.renderWithLayout("json".toByteArray())
            assertContentEquals("png:ok".toByteArray(), withLayout.png)
            val layout = assertNotNull(withLayout.layout)
            assertEquals(411, layout.width)
            assertEquals(1, layout.nodes.size)
            assertEquals("__cc_node:components.0", layout.nodes.first().description)

            val fallback = renderer.renderWithLayout("legacy".toByteArray())
            assertContentEquals("png:fallback".toByteArray(), fallback.png)
            assertEquals(null, fallback.layout)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `preview rc endpoint returns compiled bytes of the draft for the interactive Wasm player`() =
        host.run(phoneRenderer = fake) { client ->
            host.screens.publish("main", live, by = "import")
            host.screens.saveDraft("main", draft)
            val cookie = with(host) { client.loginAs(Role.EDITOR) }

            val rc = client.page(cookie, "/admin/apps/default/screens/main/preview.rc")
            assertEquals(HttpStatusCode.OK, rc.status)
            assertEquals(ContentType.Application.OctetStream, rc.contentType()?.withoutParameters())
            assertEquals("rc:$draft", rc.bodyAsText())

            assertEquals(
                HttpStatusCode.NotFound,
                client.page(cookie, "/admin/apps/default/screens/unknown/preview.rc").status,
            )
        }

    @Test
    fun `injectDragToScroll inserts drag-to-wheel script before closing body tag`() {
        val html = "<html><body><canvas></canvas></body></html>"
        val patched = injectDragToScroll(html.toByteArray()).decodeToString()
        assertContains(patched, "new WheelEvent(\"wheel\"")
        assertContains(patched, "cursor: grab;")
        assertTrue(patched.indexOf("WheelEvent") < patched.lastIndexOf("</body>"))
    }
}
