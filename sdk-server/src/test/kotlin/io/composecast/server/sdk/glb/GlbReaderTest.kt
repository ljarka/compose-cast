package io.composecast.server.sdk.glb

import java.awt.Transparency
import java.awt.color.ColorSpace
import java.awt.image.BufferedImage
import java.awt.image.ComponentColorModel
import java.awt.image.DataBuffer
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.floor
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** `.glb` files as triangles for the player (T-105, ADR 0070). */
class GlbReaderTest {
    private fun read(json: String, data: TestGlb.() -> Unit = {}): GlbModel =
        GlbReader.read(TestGlb().apply(data).build(json))

    private fun mesh(attributes: String, more: String = "") =
        """"meshes": [{"primitives": [{"attributes": {$attributes} $more}]}]"""

    private fun GlbPart.position(vertex: Int) = positions.slice(vertex * 3 until vertex * 3 + 3)

    private fun assertPositions(part: GlbPart, vararg expected: List<Number>) {
        val actual = part.indices.map { part.position(it) }
        assertEquals(expected.size, actual.size, "$actual")
        expected.zip(actual).forEach { (e, a) ->
            assertTrue(e.zip(a).all { (x, y) -> abs(x.toFloat() - y) < 1e-4 }, "expected $e, was $a in $actual")
        }
    }

    private fun minus(a: List<Float>, b: List<Float>) = a.zip(b) { x, y -> x - y }

    private fun dot(a: List<Float>, b: List<Float>) = a.zip(b) { x, y -> x * y }.sum()

    /** The direction every triangle faces by the order of its corners. */
    private fun fronts(part: GlbPart): List<List<Float>> = part.indices.toList().chunked(3).map { (a, b, c) ->
        val (x1, y1, z1) = minus(part.position(b), part.position(a))
        val (x2, y2, z2) = minus(part.position(c), part.position(a))
        listOf(y1 * z2 - z1 * y2, z1 * x2 - x1 * z2, x1 * y2 - y1 * x2)
    }

    @Test
    fun `a model is centered and scaled to 1`() {
        val model = GlbReader.read(TestGlb.triangle())
        assertEquals(0.5f, model.radius)
        assertEquals(1f, model.halfHeight)
        assertEquals(1, model.triangles)
        val part = model.parts.single()
        assertPositions(part, listOf(-0.5, -1, 0), listOf(0.5, -1, 0), listOf(-0.5, 1, 0))
        assertEquals(GlbMaterial(), part.material)
        assertNull(part.normals, "no normals in the file: flat shading")
        assertNull(part.uv)
    }

    @Test
    fun `nodes move, turn and scale their children`() {
        val model = read(
            """"nodes": [{"translation": [10, 0, 0], "children": [1]},
                {"rotation": [0, 0.70710678, 0, 0.70710678], "scale": [2, 2, 2], "mesh": 0}],
                ${mesh("\"POSITION\": 0")}""",
        ) { floats("VEC3", 0, 0, 0, 1, 0, 0, 0, 1, 0) }
        // A quarter turn about +y takes +x to -z.
        assertPositions(model.parts.single(), listOf(0, -1, 1), listOf(0, -1, -1), listOf(0, 1, 1))
    }

    @Test
    fun `only the scene's nodes are shown`() {
        val json = """"nodes": [{"mesh": 0}, {"mesh": 0, "translation": [5, 0, 0]}], ${mesh("\"POSITION\": 0")}"""
        val data: TestGlb.() -> Unit = { floats("VEC3", 0, 0, 0, 1, 0, 0, 0, 1, 0) }
        assertEquals(2, read(json, data).triangles, "a file without scenes shows everything")
        assertEquals(1, read(""""scene": 0, "scenes": [{"nodes": [1]}], $json""", data).triangles)
    }

    @Test
    fun `normals stay perpendicular under uneven scaling and mirrored triangles keep their front`() {
        for (scale in listOf("[1, 3, 1]", "[-1, 3, 1]", "[-1, -2, -1]")) {
            val part = read(
                """"nodes": [{"mesh": 0, "scale": $scale}], ${mesh("\"POSITION\": 0, \"NORMAL\": 1")}""",
            ) {
                floats("VEC3", 1, 0, 0, 0, 1, -1, 0, 1, 0)
                floats("VEC3", 1, 1, 0, 1, 1, 0, 1, 1, 0)
            }.parts.single()
            val normal = assertNotNull(part.normals).slice(0 until 3)
            assertEquals(1f, dot(normal, normal), 1e-4f)
            val (a, b, c) = part.indices.map { part.position(it) }
            assertEquals(0f, dot(normal, minus(b, a)), 1e-4f, scale)
            assertEquals(0f, dot(normal, minus(c, a)), 1e-4f, scale)
            assertTrue(dot(normal, fronts(part).single()) > 0, "the front must stay the front with scale $scale")
        }
    }

    @Test
    fun `a skinned mesh follows its joints, not its node`() {
        val model = read(
            """"nodes": [{"mesh": 0, "skin": 0, "scale": [1, 10, 1]}, {}, {"translation": [0, 3, 0]}],
                "skins": [{"joints": [1, 2]}],
                ${mesh("\"POSITION\": 0, \"JOINTS_0\": 1, \"WEIGHTS_0\": 2")}""",
        ) {
            floats("VEC3", 0, 0, 0, 1, 0, 0, 0, 1, 0)
            shorts("VEC4", 0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 0)
            floats("VEC4", 1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0)
        }
        assertPositions(model.parts.single(), listOf(-0.25, -1, 0), listOf(0.25, -1, 0), listOf(-0.25, 1, 0))
    }

    @Test
    fun `strips and fans become triangles with the same front`() {
        val strip = read(""""nodes": [{"mesh": 0}], ${mesh("\"POSITION\": 0", ", \"mode\": 5")}""") {
            floats("VEC3", 0, 0, 0, 1, 0, 0, 0, 1, 0, 1, 1, 0)
        }
        val fan = read(""""nodes": [{"mesh": 0}], ${mesh("\"POSITION\": 0", ", \"mode\": 6")}""") {
            floats("VEC3", 0, 0, 0, 1, 0, 0, 1, 1, 0, 0, 1, 0)
        }
        for (model in listOf(strip, fan)) {
            assertEquals(2, model.triangles)
            assertTrue(fronts(model.parts.single()).all { (_, _, z) -> z > 0 })
        }
    }

    // --- Materials and textures ---

    private val opaquePng = TestGlb.png(4, 4) { x, _ -> if (x < 2) 0xFFFF0000.toInt() else 0xFF0000FF.toInt() }
    private val halfClearPng = TestGlb.png(2, 1) { x, _ -> if (x == 0) 0xFF00FF00.toInt() else 0x6400FF00 }

    /** A 1 × 1 square whose texture coordinates run from 0 to [repeat], v = 0 at the bottom. */
    private fun square(material: String, png: ByteArray, repeat: Int = 1, sampler: String = "{}"): GlbModel = read(
        """"nodes": [{"mesh": 0}],
            ${mesh("\"POSITION\": 0, \"TEXCOORD_0\": 1", ", \"indices\": 2, \"material\": 0")},
            "materials": [{$material}], "samplers": [$sampler],
            "textures": [{"source": 0, "sampler": 0}], "images": [{"bufferView": 3, "mimeType": "image/png"}]""",
    ) {
        floats("VEC3", 0, 0, 0, 1, 0, 0, 1, 1, 0, 0, 1, 0)
        floats("VEC2", 0, 0, repeat, 0, repeat, repeat, 0, repeat)
        shorts("SCALAR", 0, 1, 2, 0, 2, 3)
        bytes(png)
    }

    private fun textured(more: String = "") = """"pbrMetallicRoughness": {"baseColorTexture": {"index": 0 $more}}"""

    /**
     * The centre of every triangle: its place in the square (0..1; the reader made it 2 × 2 around the
     * origin) and its texture coordinates, counted the way glTF does.
     */
    private fun GlbPart.centres(): List<Pair<List<Float>, List<Float>>> = indices.toList().chunked(3).map { corners ->
        fun centre(value: (Int) -> Float) = corners.map(value).average().toFloat()
        val place = listOf(centre { positions[it * 3] / 2 + 0.5f }, centre { positions[it * 3 + 1] / 2 + 0.5f })
        place to listOf(centre { uv!![it * 2] }, centre { 1 - uv!![it * 2 + 1] })
    }

    @Test
    fun `texture coordinates count from the bottom row`() {
        val part = square(textured(), opaquePng).parts.single()
        assertEquals(6, part.indices.size)
        assertEquals(listOf(0f, 1f, 1f, 1f, 1f, 0f, 0f, 0f), assertNotNull(part.uv).toList())
    }

    @Test
    fun `a repeated texture is cut into tiles, because the player does not repeat`() {
        val part = square(textured(), opaquePng, repeat = 3).parts.single()
        assertTrue(assertNotNull(part.uv).all { it in -1e-4f..1.0001f })
        part.centres().forEach { (place, uv) ->
            place.zip(uv).forEach { (at, value) -> assertEquals(at * 3 - floor(at * 3), value, 1e-3f) }
        }
        val areas = fronts(part).map { (_, _, z) -> z / 2 }
        assertEquals(4f, areas.sum(), 1e-3f, "the pieces cover the square")
        assertTrue(areas.all { it > 1e-3f }, "no empty triangles where a tile is only touched: $areas")
    }

    @Test
    fun `a mirrored texture turns around in every other tile`() {
        val mirrored = """{"wrapS": 33648, "wrapT": 33648}"""
        val part = square(textured(), opaquePng, repeat = 2, sampler = mirrored).parts.single()
        part.centres().forEach { (place, uv) ->
            place.zip(uv).forEach { (at, value) -> assertEquals(1 - abs(at * 2 - 1), value, 1e-3f) }
        }
    }

    @Test
    fun `a clamped texture stays as it is`() {
        val clamped = """{"wrapS": 33071, "wrapT": 33071}"""
        val part = square(textured(), opaquePng, repeat = 2, sampler = clamped).parts.single()
        assertEquals(listOf(0f, 1f, 2f, 1f, 2f, -1f, 0f, -1f), assertNotNull(part.uv).toList())
    }

    @Test
    fun `KHR_texture_transform moves, turns and scales the texture`() {
        val transform = """, "extensions": {"KHR_texture_transform":
            {"offset": [0, 1], "rotation": 1.5707963, "scale": [0.5, 0.5]}}"""
        val clamped = """{"wrapS": 33071, "wrapT": 33071}"""
        val uv = square(textured(transform), opaquePng, sampler = clamped).parts.single().uv
        // (u, v) → (v / 2, 1 - u / 2), then v counted from the bottom.
        val expected = listOf(0f, 0f, 0f, 0.5f, 0.5f, 0.5f, 0.5f, 0f)
        expected.zip(assertNotNull(uv).toList()).forEach { (e, a) -> assertEquals(e, a, 1e-4f) }
    }

    private fun GlbModel.texture() = assertNotNull(parts.single().material.texture)

    private fun GlbTexture.decode() = ImageIO.read(ByteArrayInputStream(bytes))

    @Test
    fun `alpha counts only as far as the material says`() {
        val opaque = square(textured(), halfClearPng)
        assertTrue(!opaque.texture().decode().colorModel.hasAlpha(), "an opaque material has no holes")

        val masked = square(""""alphaMode": "MASK", ${textured()}""", halfClearPng)
        val pixels = masked.texture().decode()
        assertEquals(listOf(0xFF, 0), listOf(pixels.getRGB(0, 0) ushr 24, pixels.getRGB(1, 0) ushr 24))
        assertTrue(!masked.parts.single().material.transparent)

        val blended = square(""""alphaMode": "BLEND", ${textured()}""", halfClearPng)
        assertTrue(blended.parts.single().material.transparent)
        assertTrue(blended.texture().bytes.contentEquals(halfClearPng), "an image that is right is kept")

        val solid = square(""""alphaMode": "BLEND", ${textured()}""", opaquePng)
        assertTrue(!solid.parts.single().material.transparent, "BLEND without a clear pixel is opaque")
    }

    @Test
    fun `transparent parts come last and equal materials share a part`() {
        val model = read(
            """"nodes": [{"mesh": 0}],
                "materials": [
                  {"alphaMode": "BLEND", "pbrMetallicRoughness": {"baseColorFactor": [0, 0, 1, 0.5]}},
                  {"doubleSided": true, "pbrMetallicRoughness": {"baseColorFactor": [0.5, 0, 0, 1]}},
                  {"doubleSided": true, "pbrMetallicRoughness": {"baseColorFactor": [0.5, 0, 0, 1]}}],
                "meshes": [{"primitives": [${
                (0..2).joinToString { """{"attributes": {"POSITION": 0}, "material": $it}""" }
            }]}]""",
        ) { floats("VEC3", 0, 0, 0, 1, 0, 0, 0, 1, 0) }
        assertEquals(listOf(2, 1), model.parts.map { it.indices.size / 3 })
        // glTF colors are linear: 0.5 is 0xBC in sRGB.
        assertEquals(listOf(0xFFBC0000.toInt(), 0x800000FF.toInt()), model.parts.map { it.material.color })
        assertEquals(listOf(false, true), model.parts.map { it.material.transparent })
        assertEquals(listOf(true, false), model.parts.map { it.material.doubleSided })
    }

    @Test
    fun `a smooth material shines, a rough or unlit one does not`() {
        fun material(json: String) = square(json, opaquePng).parts.single().material
        assertEquals(0f, material(""""pbrMetallicRoughness": {}""").specular)
        val smooth = material(""""pbrMetallicRoughness": {"roughnessFactor": 0.2}""")
        assertTrue(smooth.specular > 0.4f && smooth.shininess > 100f, "$smooth")
        assertTrue(material(""""extensions": {"KHR_materials_unlit": {}}""").unlit)
    }

    @Test
    fun `large textures are scaled down without changing their colors`() {
        val gray = TestGlb.png(1500, 500, BufferedImage.TYPE_BYTE_GRAY) { _, _ -> 0xFF808080.toInt() }
        for (png in listOf(gray, TestGlb.png(1500, 500) { _, _ -> 0xFF808080.toInt() })) {
            val before = ImageIO.read(ByteArrayInputStream(png)).raster.getSample(700, 250, 0)
            val texture = square(textured(), png).texture()
            assertEquals(1024 to 341, texture.width to texture.height)
            assertEquals(before, texture.decode().raster.getSample(500, 170, 0), "brightness changed")
        }
    }

    @Test
    fun `a gray texture with alpha keeps its brightness`() {
        val colors = ComponentColorModel(
            ColorSpace.getInstance(ColorSpace.CS_GRAY),
            true,
            false,
            Transparency.TRANSLUCENT,
            DataBuffer.TYPE_BYTE,
        )
        val image = BufferedImage(colors, colors.createCompatibleWritableRaster(2, 2), false, null)
        for (y in 0..1) for (x in 0..1) image.raster.setPixel(x, y, intArrayOf(128, 200))
        val png = ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
        val texture = square(textured(), png).texture()
        assertEquals(0xFF808080.toInt(), texture.decode().getRGB(0, 0))
    }

    // --- Files that cannot be shown ---

    @Test
    fun `a file that cannot be shown says why`() {
        fun problem(bytes: ByteArray) = assertFailsWith<IllegalArgumentException> { GlbReader.read(bytes) }.message!!
        fun problemOf(json: String) =
            problem(TestGlb().run { build(json.also { floats("VEC3", 0, 0, 0, 1, 0, 0, 0, 1, 0) }) })
        val shown = """"nodes": [{"mesh": 0}], ${mesh("\"POSITION\": 0")}"""

        assertEquals("not a .glb file (binary glTF 2.0)", problem("<html></html>".toByteArray()))
        assertContains(problem(TestGlb.pack("{}", version = 1)), "glTF version 1 is not supported")
        assertContains(problem(TestGlb.triangle().let { it.copyOf(it.size - 8) }), "cut off")
        assertContains(problemOf(""""nodes": []"""), "no triangles")
        for ((extension, advice) in listOf(
            "KHR_draco_mesh_compression" to "without mesh compression",
            "EXT_meshopt_compression" to "without mesh compression",
            "KHR_texture_basisu" to "PNG or JPEG",
        )) {
            val message = problemOf(""""extensionsRequired": ["$extension"], $shown""")
            assertContains(message, extension)
            assertContains(message, advice)
        }
        assertContains(
            problem(
                TestGlb.pack(
                    """{"buffers": [{"uri": "model.bin"}], "bufferViews": [{"buffer": 0, "byteLength": 36}],
                "accessors": [{"bufferView": 0, "componentType": 5126, "type": "VEC3", "count": 3}], $shown}""",
                ),
            ),
            "('model.bin'): export one .glb with everything inside",
        )
        assertContains(
            problemOf(""""nodes": [{"children": [1]}, {"children": [0]}], "scenes": [{"nodes": [0]}]"""),
            "twice",
        )
        assertContains(problemOf(""""nodes": [{"mesh": 3}], ${mesh("\"POSITION\": 0")}"""), "meshes[3] does not exist")
    }

    @Test
    fun `a model with too many triangles is refused, also when a texture repeats too often`() {
        val square = TestGlb().run {
            floats("VEC3", 0, 0, 0, 1, 0, 0, 1, 1, 0, 0, 1, 0)
            shorts("SCALAR", 0, 1, 2, 0, 2, 3)
            build(""""nodes": [{"mesh": 0}], ${mesh("\"POSITION\": 0", ", \"indices\": 1")}""")
        }
        assertEquals(2, GlbReader.read(square, maxTriangles = 2).triangles)
        val message = assertFailsWith<IllegalArgumentException> { GlbReader.read(square, maxTriangles = 1) }.message
        assertContains(message.orEmpty(), "more than 1 triangles")
        assertContains(
            assertFailsWith<IllegalArgumentException> { square(textured(), opaquePng, repeat = 100_000) }.message!!,
            "a texture repeats",
        )
    }

    @Test
    fun `an index outside the vertices is refused`() {
        val message = assertFailsWith<IllegalArgumentException> {
            read(""""nodes": [{"mesh": 0}], ${mesh("\"POSITION\": 0", ", \"indices\": 1")}""") {
                floats("VEC3", 0, 0, 0, 1, 0, 0, 0, 1, 0)
                shorts("SCALAR", 0, 1, 7)
            }
        }.message
        assertEquals("a triangle uses vertex 7 of 3", message)
    }

    @Test
    fun `a damaged file fails cleanly`() {
        val whole = TestGlb().run {
            floats("VEC3", 0, 0, 0, 1, 0, 0, 1, 1, 0, 0, 1, 0)
            floats("VEC2", 0, 0, 2, 0, 2, 2, 0, 2)
            shorts("SCALAR", 0, 1, 2, 0, 2, 3)
            bytes(opaquePng)
            build(
                """"nodes": [{"children": [1]}, {"mesh": 0, "scale": [2, 1, 1]}], "scenes": [{"nodes": [0]}],
                ${mesh("\"POSITION\": 0, \"TEXCOORD_0\": 1", ", \"indices\": 2, \"material\": 0")},
                "materials": [{${textured()}}], "textures": [{"source": 0}], "images": [{"bufferView": 3}]""",
            )
        }
        GlbReader.read(whole)
        val random = Random(105)
        repeat(3000) {
            val damaged = whole.copyOf()
            repeat(1 + random.nextInt(4)) { damaged[random.nextInt(damaged.size)] = random.nextInt().toByte() }
            // Any exception shows the alt text; an Error or an endless loop would hurt the server.
            try {
                GlbReader.read(damaged)
            } catch (_: Exception) {
            }
        }
    }
}
