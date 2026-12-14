package io.composecast.server.sdk

import io.composecast.protocol.Action
import io.composecast.protocol.ActionCodec
import io.composecast.protocol.Alignment
import io.composecast.protocol.Arrangement
import io.composecast.protocol.Border
import io.composecast.protocol.Dimension
import io.composecast.protocol.Modifier
import io.composecast.protocol.Padding
import io.composecast.protocol.Shape
import io.composecast.server.sdk.render.MAX_DOCUMENT_BITMAP_BYTES
import io.composecast.server.sdk.render.RemoteComposeRenderer
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class RemoteComposeRendererTest {

    /** Serves a generated 40x20 PNG for every URL, so tests never touch the network. */
    private val fakeImages = ImageLoader { _ ->
        ByteArrayOutputStream().also { ImageIO.write(BufferedImage(40, 20, BufferedImage.TYPE_INT_RGB), "png", it) }
            .toByteArray()
    }

    private val registry = composeCast(fakeImages) {
        brand(name = "Test", primaryColor = "#6200EE", secondaryColor = "#03DAC6")
        screen("main") {
            title = "Home"
            text("Welcome to ComposeCast", style = "h1")
            spacer(16)
            image("https://picsum.photos/400/200", alt = "Hero image")
            button("Get started", action = "navigate:onboarding")
        }
        screen("second") {
            text("Only text")
        }
    }

    @Test
    fun `renders every screen to a non-empty Remote Compose document`() {
        assertEquals(listOf("main", "second"), registry.ids())
        registry.all().values.forEach { assertTrue(it.size > 0, "screen ${it.id} is empty") }
    }

    @Test
    fun `document decodes with the Remote Compose core reader`() {
        val dump = assertNotNull(registry.get("main")).describe()
        println(dump)
        // The tree must contain real layout components, not just a header.
        assertTrue("COLUMN" in dump.uppercase(), "no column in:\n$dump")
        assertTrue("TEXT" in dump.uppercase(), "no text in:\n$dump")
        assertTrue("IMAGE" in dump.uppercase() || "BITMAP" in dump.uppercase(), "no image in:\n$dump")
    }

    @Test
    fun `document carries texts, image url and host action`() {
        val bytes = String(assertNotNull(registry.get("main")).document, Charsets.ISO_8859_1)
        listOf("Welcome to ComposeCast", "Get started", "https://picsum.photos/400/200", "navigate:onboarding")
            .forEach { assertTrue(it in bytes, "'$it' missing from document") }
    }

    @Test
    fun `rendering is deterministic`() {
        val again = composeCast(fakeImages) {
            brand(name = "Test", primaryColor = "#6200EE", secondaryColor = "#03DAC6")
            screen("second") { text("Only text") }
        }
        assertContentEquals(registry.get("second")!!.document, again.get("second")!!.document)
    }

    @Test
    fun `image is embedded with its real size, decodable without URL support`() {
        // describe() runs the RC reader with default Limits, i.e. URL images disabled.
        val dump = registry.get("main")!!.describe()
        assertTrue("BITMAP DATA" in dump, "no bitmap in:\n$dump")
        assertTrue("IMAGE_LAYOUT" in dump, "no image layout in:\n$dump")
    }

    @Test
    fun `sizes are device-side expressions, never collapsed to zero`() {
        val dump = registry.get("main")!!.describe()
        assertTrue("DENSITY_BEHAVIOR 2" in dump, "document not in dp mode:\n$dump")
        assertTrue("Height(EXACT, 0.0)" !in dump, "a height collapsed to 0:\n$dump")
    }

    @Test
    fun `failed image falls back to alt text instead of failing the build`() {
        val broken = composeCast(imageLoader = { error("offline") }) {
            screen("a") { image("https://example.com/x.png", alt = "Hero image") }
        }
        val dump = broken.get("a")!!.describe()
        assertTrue("IMAGE_LAYOUT" !in dump, "unexpected image in:\n$dump")
        assertTrue("Hero image" in String(broken.get("a")!!.document, Charsets.ISO_8859_1))
    }

    @Test
    fun `image on a private host renders alt text (T-026)`() {
        val registry = composeCast(imageLoader = HttpImageLoader()) {
            screen("a") { image("http://127.0.0.1:8080/health", alt = "Blocked image") }
        }
        assertTrue("IMAGE_LAYOUT" !in registry.get("a")!!.describe())
        assertTrue("Blocked image" in String(registry.get("a")!!.document, Charsets.ISO_8859_1))
    }

    @Test
    fun `typed actions with params are encoded deterministically into the document`() {
        fun build() = composeCast(fakeImages) {
            screen("a") {
                button("Open", Action.Navigate("movie", linkedMapOf("id" to "42", "lang" to "pl")))
                button("Legacy", action = "navigate:onboarding")
            }
        }
        val bytes = build().get("a")!!.document
        val text = String(bytes, Charsets.ISO_8859_1)
        assertTrue("navigate:movie?id=42&lang=pl" in text, "encoded action missing")
        assertTrue("navigate:onboarding" in text, "legacy action missing")
        assertContentEquals(bytes, build().get("a")!!.document)
    }

    @Test
    fun `title defaults to id`() {
        assertEquals("Home", registry.get("main")!!.title)
        assertEquals("second", registry.get("second")!!.title)
    }

    @Test
    fun `expandable emits StateLayout and local integer state toggle`() {
        val reg = composeCast(fakeImages) {
            screen("faq") {
                expandable("How does it work?") {
                    text("The server renders both branches into one StateLayout.")
                }
            }
        }
        val screen = assertNotNull(reg.get("faq"))
        val dump = screen.describe()
        assertTrue("STATE_LAYOUT" in dump, "no STATE_LAYOUT in:\n$dump")
        assertTrue("VALUE_INTEGER_CHANGE" in dump || "ValueIntegerChange" in dump, "no state change op in:\n$dump")
        assertTrue("Height(EXACT, 0.0)" !in dump, "a height collapsed to 0:\n$dump")
        val bytes = String(screen.document, Charsets.UTF_8)
        assertTrue("How does it work?" in bytes, "title missing from document")
        assertTrue("The server renders both branches into one StateLayout." in bytes, "body missing from document")
    }

    @Test
    fun `invalid definitions fail at build time`() {
        assertFailsWith<IllegalArgumentException> { composeCast { screen("a") { text("x", style = "huge") } } }
        assertFailsWith<IllegalArgumentException> { composeCast { screen("a") { button("x", action = "goto:b") } } }
        assertFailsWith<IllegalArgumentException> { composeCast { screen("a") { button("x", action = "navigate:") } } }
        assertFailsWith<IllegalArgumentException> { composeCast { screen("a") { expandable(" ") { text("x") } } } }
        assertFailsWith<IllegalArgumentException> { composeCast { screen("a") { expandable("Title") {} } } }
        assertFailsWith<IllegalArgumentException> {
            composeCast { screen("a") { button("x", Action.Custom("x".repeat(ActionCodec.MAX_ENCODED_LENGTH))) } }
        }
        assertFailsWith<IllegalArgumentException> {
            composeCast {
                screen("a") {}
                screen("a") {}
            }
        }
        assertFailsWith<IllegalArgumentException> {
            composeCast {
                brand(name = "B", primaryColor = "purple", secondaryColor = "#000000")
                screen("a") {}
            }
        }
    }

    @Test
    fun `brand surface, text and outline colors replace the component defaults (T-040)`() {
        // The decoded tree does not print colors, so compare documents: every field changes the
        // bytes on its own, and leaving them out (or setting today's defaults) changes nothing.
        fun document(surface: String? = null, text: String? = null, outline: String? = null) = composeCast(fakeImages) {
            brand(
                name = "B",
                primaryColor = "#6200EE",
                secondaryColor = "#000000",
                surfaceColor = surface,
                textColor = text,
                outlineColor = outline,
            )
            screen("a") {
                card { text("Hello") }
                expandable("More") { text("Body") }
                divider()
            }
        }.get("a")!!.document
        val defaults = document()
        assertContentEquals(defaults, document(surface = "#F3EDF7", text = "#1C1B1F", outline = "#D0C8DC"))
        listOf(
            document(surface = "#FFFFFF"),
            document(text = "#0D47A1"),
            document(outline = "#90CAF9"),
        ).forEach { assertTrue(!it.contentEquals(defaults)) }
        assertFailsWith<IllegalArgumentException> { document(surface = "white") }
    }

    @Test
    fun `parses colors`() {
        assertEquals(0xFF6200EE.toInt(), RemoteComposeRenderer.parseColor("#6200EE"))
        assertEquals(0x806200EE.toInt(), RemoteComposeRenderer.parseColor("#806200EE"))
    }

    @Test
    fun `containers and modifiers become RC layouts and modifier operations`() {
        val layouts = composeCast(fakeImages) {
            screen("layouts") {
                row(
                    spacing = 8,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Center,
                ) {
                    column(
                        modifier = Modifier(
                            weight = 1f,
                            padding = Padding(12),
                            background = "#FFFFFF",
                            cornerRadius = 16,
                            border = Border(1, "#D0C8DC"),
                            action = Action.Navigate("detail", mapOf("id" to "7")),
                        ),
                    ) { text("Card") }
                    box(
                        modifier = Modifier(width = Dimension.Dp(48), height = Dimension.Dp(48), shape = Shape.Circle),
                    ) {
                        text("CC")
                    }
                }
            }
        }
        val document = assertNotNull(layouts.get("layouts"))
        val dump = document.describe()
        listOf(
            "ROW", "COLUMN", "BOX", "PaddingModifierOperation", "BackgroundModifierOperation",
            "RoundedClipRectModifierOperation", "BorderModifierOperation", "ClickModifier", "HostNamedActionOperation",
        ).forEach { assertTrue(it in dump, "no $it in:\n$dump") }
        assertTrue(Regex("Width.*WEIGHT", RegexOption.IGNORE_CASE).containsMatchIn(dump), "no weight in:\n$dump")
        val bytes = String(document.document, Charsets.ISO_8859_1)
        assertTrue(ActionCodec.encode(Action.Navigate("detail", mapOf("id" to "7"))) in bytes)
    }

    @Test
    fun `screen padding is 0 unless the screen sets it`() {
        val registry = composeCast(fakeImages) {
            screen("edge") { text("A") }
            screen("framed") {
                padding = io.composecast.protocol.Padding(16)
                text("A")
            }
        }

        // The root column's modifiers come right after its line in the dump.
        fun rootModifiers(id: String) = assertNotNull(registry.get(id)).describe()
            .substringAfter("COLUMN [").substringBefore("CORE_TEXT")
        assertTrue("PaddingModifierOperation" !in rootModifiers("edge"), rootModifiers("edge"))
        assertTrue(
            "PaddingModifierOperation(16.0, 16.0, 16.0, 16.0)" in rootModifiers("framed"),
            rootModifiers("framed"),
        )
    }

    @Test
    fun `spacing is RC spacedBy without weights and spacers with weights or space arrangements`() {
        val registry = composeCast(fakeImages) {
            screen("plain") {
                row(spacing = 12) {
                    text("A")
                    text("B")
                }
            }
            screen("weighted") {
                row(spacing = 12) {
                    text("A", modifier = Modifier(weight = 1f))
                    text("B")
                }
            }
            screen("spread") {
                row(spacing = 12, horizontalArrangement = Arrangement.SpaceBetween) {
                    text("A")
                    text("B")
                }
            }
        }
        val plain = assertNotNull(registry.get("plain")).describe()
        assertTrue("BOX" !in plain, "a spacer box in:\n$plain")
        listOf("weighted", "spread").forEach {
            val dump = assertNotNull(registry.get(it)).describe()
            assertTrue("BOX" in dump, "no spacer in $it:\n$dump")
        }
    }

    @Test
    fun `text options, image options, icon, divider, card and button variants emit expected ops`() {
        val registry = composeCast(fakeImages) {
            screen("styled") {
                text(
                    "Long headline with marquee",
                    color = "#6200EE",
                    fontWeight = io.composecast.protocol.FontWeight.Bold,
                    fontSize = 20,
                    textAlign = io.composecast.protocol.TextAlign.Center,
                    maxLines = 1,
                    overflow = io.composecast.protocol.TextOverflow.Ellipsis,
                    marquee = true,
                )
                image(
                    "https://example.com/photo.png",
                    alt = "Photo",
                    contentScale = io.composecast.protocol.ContentScale.Crop,
                    alpha = 0.75f,
                    aspectRatio = 16f / 9f,
                    modifier = Modifier(cornerRadius = 12),
                )
                icon("https://example.com/star.png", alt = "Star", size = 20)
                divider(thickness = 2, color = "#D0C8DC")
                card(spacing = 8) {
                    button(
                        "Outlined",
                        Action.Reload,
                        variant = io.composecast.protocol.ButtonVariant.Outlined,
                        icon = "https://example.com/star.png",
                    )
                    button("Text", Action.Reload, variant = io.composecast.protocol.ButtonVariant.Text)
                }
            }
        }
        val dump = registry.get("styled")!!.describe()
        assertTrue("Height(EXACT, 0.0)" !in dump, "unexpected zero height in:\n$dump")
        listOf(
            "MarqueeModifierOperation",
            "CORE_TEXT",
            "IMAGE_LAYOUT",
            "PaddingModifierOperation",
            "BackgroundModifierOperation",
            "RoundedClipRectModifierOperation",
            "BorderModifierOperation",
        ).forEach { assertTrue(it in dump, "no $it in:\n$dump") }
    }

    @Test
    fun `renders and decodes at RC API level 8+ and rejects levels below 8`() {
        for (level in listOf(8, 9)) {
            val screen = assertNotNull(registry.render("main", RenderContext(rcApiLevel = level)))
            assertTrue("COLUMN" in screen.describe(), "level $level failed to decode")
        }
        for (tooOld in listOf(5, 6, 7)) {
            val ex = assertFailsWith<UnsupportedClientVersionException> {
                registry.render("main", RenderContext(rcApiLevel = tooOld))
            }
            assertEquals(8, ex.minApiLevel)
        }
    }

    @Test
    fun `gallery, flow and grid emit scroll, FLOW and equal-weight grid rows`() {
        val registry = composeCast(fakeImages) {
            screen("collections") {
                gallery {
                    repeat(3) { i ->
                        image(
                            "https://example.com/$i.png",
                            modifier = Modifier(width = Dimension.Dp(120), height = Dimension.Dp(80)),
                        )
                    }
                }
                flow(maxItemsInEachRow = 3, maxLines = 2) {
                    repeat(4) { i ->
                        text("Chip $i", modifier = Modifier(width = Dimension.Wrap))
                    }
                }
                grid(columns = 2, spacing = 8) {
                    repeat(3) { i ->
                        text("Cell $i")
                    }
                }
            }
        }
        val dump = registry.get("collections")!!.describe()
        assertTrue("ScrollModifierOperation" in dump, "no ScrollModifierOperation in:\n$dump")
        assertTrue("FLOW" in dump, "no FLOW in:\n$dump")
        assertTrue(Regex("Width.*WEIGHT", RegexOption.IGNORE_CASE).containsMatchIn(dump), "no weight in:\n$dump")
    }

    @Test
    fun `fitBox, collapsible row and column, size constraints and fillFraction emit expected ops`() {
        val registry = composeCast(fakeImages) {
            screen("adaptive") {
                fitBox {
                    text("Wide", modifier = Modifier(minWidth = 500))
                    text("Compact")
                }
                row(collapsible = true, spacing = 8) {
                    text("Keep", modifier = Modifier(collapsePriority = 10f))
                    text("Drop", modifier = Modifier(collapsePriority = 1f))
                }
                column(collapsible = true) {
                    text("Top", modifier = Modifier(collapsePriority = 5f, fillFraction = 0.6f, maxHeight = 80))
                }
            }
        }
        val dump = registry.get("adaptive")!!.describe()
        listOf(
            "FITBOX",
            "COLLAPSIBLE_ROW",
            "COLLAPSIBLE_COLUMN",
            "CollapsiblePriority",
            "WidthInModifierOperation",
        ).forEach { assertTrue(it in dump, "no $it in:\n$dump") }
    }

    @Test
    fun `accessibility semantics are emitted for buttons, actions and overrides`() {
        val registry = composeCast(fakeImages) {
            screen("a11y") {
                button("Save", Action.Reload)
                image(
                    "https://example.com/decor.png",
                    alt = "Ignored when hidden",
                    modifier = Modifier(
                        semantics = io.composecast.protocol.Semantics(hidden = true),
                    ),
                )
                text(
                    "Tab",
                    modifier = Modifier(
                        semantics = io.composecast.protocol.Semantics(
                            description = "Weather tab",
                            role = io.composecast.protocol.SemanticsRole.Tab,
                            stateDescription = "Selected",
                        ),
                    ),
                )
            }
        }
        val dump = registry.get("a11y")!!.describe()
        assertTrue("SEMANTICS" in dump, "no SEMANTICS in:\n$dump")
        assertTrue("CLEAR_AND_SET" in dump, "no CLEAR_AND_SET in:\n$dump")
        assertTrue("BUTTON" in dump, "no BUTTON role in:\n$dump")
        assertTrue("TAB" in dump, "no TAB role in:\n$dump")
    }

    @Test
    fun `brand color tokens resolve to RC themed colors across screen components`() {
        val registry = composeCast(fakeImages) {
            brand(
                name = "Demo",
                primaryColor = "#127A76",
                secondaryColor = "#E67700",
                backgroundColor = "#FFFFFF",
                surfaceColor = "#F4F4F6",
                textColor = "#1D1D1F",
                outlineColor = "#DCDCE0",
            )
            screen("themed") {
                text(
                    "Primary",
                    color = "{{brand.primaryColor}}",
                    modifier = Modifier(
                        background = "{{brand.surfaceColor}}",
                        border = io.composecast.protocol.Border(1, "{{brand.outlineColor}}"),
                    ),
                )
                divider(color = "{{brand.secondaryColor}}")
                gauge("70", color = "{{brand.secondaryColor}}", trackColor = "{{brand.outlineColor}}")
                sparkline("1, 3, 2", color = "{{brand.primaryColor}}")
                kpi("99", color = "{{brand.textColor}}")
            }
        }
        val dump = registry.get("themed")!!.describe()
        // Both eager brand roles and lazy brand.secondary (0xFFE67700 = -1673472) are emitted as RC ColorThemes
        // and referenced via ColorId([...]) rather than fixed ARGB ints.
        val secondaryArgb = 0xFFE67700.toInt()
        assertTrue(
            "ColorTheme;" in dump && "lightFallback=$secondaryArgb" in dump,
            "secondary ColorTheme missing:\n$dump",
        )
        assertTrue("ColorId([" in dump, "expected themed ColorId references:\n$dump")
    }

    @Test
    fun `screens exceeding RC 20 MB bitmap memory budget downscale images to fit`() {
        // 1024x1024 RGBA = 4 MB each; 6 distinct images = 24 MB (> RC's 20 MB Limits.MAX_BITMAP_MEMORY).
        val largePng = ByteArrayOutputStream().also {
            ImageIO.write(BufferedImage(1024, 1024, BufferedImage.TYPE_INT_RGB), "png", it)
        }.toByteArray()
        val loader = ImageLoader { _ -> largePng }
        val reg = composeCast(loader) {
            screen("single") {
                image("https://example.com/1.png", alt = "One")
            }
            screen("many") {
                (1..6).forEach { i -> image("https://example.com/$i.png", alt = "Img $i") }
            }
        }
        val singleBytes = reg.get("single")!!.document
        assertEquals(1024L * 1024L * 4L, RemoteComposeRenderer.bitmapMemory(singleBytes))

        val many = reg.get("many")!!
        val memory = RemoteComposeRenderer.bitmapMemory(many.document)
        assertTrue(memory in 1L..MAX_DOCUMENT_BITMAP_BYTES, "expected 1..$MAX_DOCUMENT_BITMAP_BYTES, got $memory")
        assertEquals(6, "IMAGE_LAYOUT".toRegex().findAll(many.describe()).count())
    }

    @Test
    fun `clientImages mode emits distinct USER image placeholders without fetching`() {
        var fetches = 0
        val reg = composeCast(imageLoader = {
            fetches++
            ByteArrayOutputStream().also {
                ImageIO.write(BufferedImage(10, 10, BufferedImage.TYPE_INT_RGB), "png", it)
            }.toByteArray()
        }) {
            dynamicScreen("gallery") {
                image("https://example.com/a.jpg", alt = "A")
                image("https://example.com/b.jpg", alt = "B")
                image("https://example.com/a.jpg", alt = "A again")
            }
        }
        val screen = assertNotNull(reg.render("gallery", RenderContext(imageMode = ImageMode.ClientNamed)))
        assertEquals(0, fetches, "ClientNamed mode must not fetch images on the server")
        val raw = String(screen.document, Charsets.ISO_8859_1)
        assertTrue("USER:image:https://example.com/a.jpg" in raw, "missing first USER:image in document")
        assertTrue("USER:image:https://example.com/b.jpg" in raw, "missing second USER:image in document")
        // Two unique URLs -> two 1x1 RGBA placeholders (8 bytes total), shared by the third image.
        assertEquals(8L, RemoteComposeRenderer.bitmapMemory(screen.document))
    }

    @Test
    fun `ClientUrl mode emits absolute URL bitmaps without fetching`() {
        var fetches = 0
        val reg = composeCast(imageLoader = {
            fetches++
            error("must not fetch")
        }) {
            dynamicScreen("ios") {
                image("/media/hero.png", alt = "Hero")
                image("https://cdn.example.com/pic.jpg", alt = "Pic")
            }
        }
        val screen = assertNotNull(
            reg.render(
                "ios",
                RenderContext(imageMode = ImageMode.ClientUrl, imageBaseUrl = "https://cast.example.com"),
            ),
        )
        assertEquals(0, fetches, "ClientUrl mode must not fetch images on the server")
        val raw = String(screen.document, Charsets.ISO_8859_1)
        assertTrue("https://cast.example.com/media/hero.png" in raw, "relative URL not absolutized")
        assertTrue("https://cdn.example.com/pic.jpg" in raw, "absolute URL missing")
        assertTrue(screen.document.size < 2048, "expected tiny URL-only document, got ${screen.document.size} bytes")
    }
}
