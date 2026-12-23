package io.composecast.server.sdk

import io.composecast.protocol.Action
import io.composecast.protocol.Dimension
import io.composecast.protocol.Modifier
import io.composecast.server.sdk.glb.TestGlb
import io.composecast.server.sdk.render.MAX_DOCUMENT_BITMAP_BYTES
import io.composecast.server.sdk.render.RemoteComposeRenderer
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** `model3d` in Remote Compose documents (T-105, ADR 0070); how it looks: compat-tests `Model3dTest`. */
class Model3dRenderTest {
    /** A square with a texture of [size] × [size] px. */
    private fun textured(size: Int): ByteArray = TestGlb().run {
        val positions = floats("VEC3", 0, 0, 0, 1, 0, 0, 1, 1, 0, 0, 1, 0)
        val uv = floats("VEC2", 0, 0, 1, 0, 1, 1, 0, 1)
        val indices = shorts("SCALAR", 0, 1, 2, 0, 2, 3)
        val image = bytes(TestGlb.png(size, size) { _, _ -> 0xFF336699.toInt() })
        build(
            """
            "nodes": [{"mesh": 0}],
            "meshes": [{"primitives": [{"attributes": {"POSITION": $positions, "TEXCOORD_0": $uv},
              "indices": $indices, "material": 0}]}],
            "materials": [{"pbrMetallicRoughness": {"baseColorTexture": {"index": 0}}}],
            "textures": [{"source": 0}], "images": [{"bufferView": $image}]
            """.trimIndent(),
        )
    }

    private val small = textured(8)
    private val loader = ImageLoader { url ->
        when {
            url.endsWith("broken.glb") -> "not a model".toByteArray()
            url.endsWith("large.glb") -> textured(1024)
            url.endsWith(".glb") -> small
            else -> TestGlb.png(1024, 1024) { _, _ -> 0xFF996633.toInt() }
        }
    }

    private fun String.count(operation: String) = Regex("\\b$operation\\b").findAll(this).count()

    private fun describe(body: ScreenBuilder.() -> Unit): String =
        composeCast(loader) { screen("m", body) }.render("m", RenderContext())!!.describe()

    @Test
    fun `a model is a 3D scene that the finger turns, described like an image`() {
        val dump = describe { model3d("https://example.com/a.glb", alt = "A square", rotation = "90") }
        assertContains(dump, "DefineMesh3D(id=1, tris=2, verts=4, normals=false)")
        assertContains(dump, "DrawMesh3D(meshId=1")
        assertContains(dump, "SEMANTICS IMAGE")
        assertContains(dump, "\"A square\"")
        assertContains(dump, "Height(EXACT, 240.0)")
        assertContains(dump, "FloatConstant[67] = 90.0")
        assertContains(dump, "TouchExpression")

        val fixed = describe { model3d("https://example.com/a.glb", dragToRotate = false) }
        assertFalse("TouchExpression" in fixed, fixed)
    }

    @Test
    fun `its size, description and action come from the modifier`() {
        val dump = describe {
            model3d(
                "https://example.com/a.glb",
                alt = "A square",
                modifier = Modifier(height = Dimension.Dp(100), action = Action.Navigate("m")),
            )
        }
        assertContains(dump, "Height(EXACT, 100.0)")
        assertFalse("SEMANTICS IMAGE" in dump, "a model with an action is announced as a button, not an image:\n$dump")
    }

    @Test
    fun `every canvas defines the meshes it draws, models with the same url share their texture`() {
        val dump = describe {
            model3d("https://example.com/a.glb")
            row { model3d("https://example.com/a.glb", rotation = "180", modifier = Modifier(weight = 1f)) }
            model3d("https://example.com/b.glb")
        }
        // The web player never runs a definition at document level: the model would stay invisible there.
        val meshes = Regex("(Define|Draw)Mesh3D\\((?:id|meshId)=(\\d+)").findAll(dump)
            .map { it.groupValues[1] + it.groupValues[2] }.toList()
        assertEquals(listOf("Define1", "Draw1", "Define1", "Draw1", "Define2", "Draw2"), meshes)
        assertEquals(2, dump.count("BITMAP DATA"))
    }

    @Test
    fun `a model that cannot be shown leaves its alt text`() {
        val dump = describe { model3d("https://example.com/broken.glb", alt = "Broken") }
        assertContains(dump, "\"Broken\"")
        assertFalse("DrawMesh3D" in dump, dump)
    }

    @Test
    fun `textures share the bitmap budget with the images`() {
        val screen = composeCast(loader) {
            screen("m") {
                (1..3).forEach { model3d("https://example.com/$it-large.glb") }
                (1..3).forEach { image("https://example.com/$it.png") }
            }
        }.render("m", RenderContext())!!
        assertTrue(RemoteComposeRenderer.bitmapMemory(screen.document) <= MAX_DOCUMENT_BITMAP_BYTES)
        assertEquals(3, screen.describe().count("DrawMesh3D"))
    }

    @Test
    fun `a client that loads images itself still gets the models`() {
        val registry = composeCast(loader) {
            screen("m") {
                model3d("https://example.com/a.glb")
                image("https://example.com/a.png")
            }
        }
        val dump = registry.render("m", RenderContext(imageMode = ImageMode.ClientNamed))!!.describe()
        assertEquals(1, dump.count("DefineMesh3D"), dump)
        assertContains(dump, "SetTexture3D")
    }

    @Test
    fun `players without 3D operations are asked to update`() {
        val registry = composeCast(loader) { screen("m") { model3d("https://example.com/a.glb") } }
        assertFailsWith<UnsupportedClientVersionException> {
            registry.render("m", RenderContext(playerVersion = "1.0.0-alpha24"))
        }
        assertNotNull(registry.render("m", RenderContext(playerVersion = "1.0.0-alpha25")))
    }

    @Test
    fun `live data turns the model without sending it again`() {
        var degrees = 10
        val data = DataLoader { """{"heading": $degrees}""" }
        val registry = composeCast(loader, data) {
            screen("m") {
                live(everyMs = 500)
                data("ship", url = "https://example.com/ship", cacheSeconds = 0)
                model3d("https://example.com/a.glb", rotation = "{{ship.heading}}")
                text("Heading {{ship.heading}}")
                button("After the model", Action.Navigate("m"))
            }
        }
        val frames = LiveFrames("m", RenderContext()) { registry }
        val first = assertNotNull(frames.next())
        assertTrue(first.full)

        degrees = 55
        val update = assertNotNull(frames.next())
        assertFalse(update.full, "the angle is a number the player can replace")
        val dump = RemoteComposeRenderer.describe(update.document)
        assertContains(dump, "= 55.0")
        assertContains(dump, "\"Heading 55\"")
        for (heavy in listOf("DefineMesh3D", "BITMAP DATA", "DrawMesh3D")) assertEquals(0, dump.count(heavy), heavy)
        // The player replaces values by id: everything after the model must keep the id of the full document.
        fun ids(document: ByteArray) = Regex("(TextData|FloatConstant|FloatExpression|TouchExpression)\\[\\d+]")
            .findAll(RemoteComposeRenderer.describe(document)).map { it.value }.toList()
        assertEquals(ids(first.document), ids(update.document))
    }

    @Test
    fun `the url and the angle can be bound, a model without a url is left out`() {
        val registry = composeCast(loader) {
            screen("m") {
                param("angle", default = "45")
                param("url", default = "")
                model3d("https://example.com/a.glb", rotation = "{{params.angle}}")
                model3d("{{params.url}}", alt = "Second")
            }
        }
        val one = registry.render("m", RenderContext())!!.describe()
        assertContains(one, "= 45.0")
        assertEquals(1, one.count("DrawMesh3D"))
        assertFalse("Second" in one, one)
        val two = registry.render("m", RenderContext(mapOf("url" to "https://example.com/b.glb")))!!.describe()
        assertEquals(2, two.count("DrawMesh3D"))
        assertFailsWith<IllegalArgumentException> { registry.render("m", RenderContext(mapOf("angle" to "north"))) }
    }
}
