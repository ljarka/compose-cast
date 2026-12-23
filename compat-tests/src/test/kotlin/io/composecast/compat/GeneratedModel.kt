package io.composecast.compat

import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.imageio.ImageIO
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Deterministic stand-in for remote 3D models (T-105): a mug as a `.glb` file. Its body has a texture
 * with a letter F (a turned or mirrored texture shows at once), its handle a plain glossy color and
 * smooth normals; the handle is on the right (+x), the letter in front (+z).
 */
internal object GeneratedModel {
    private const val STEPS = 48
    private const val OUTER = 1f
    private const val INNER = 0.9f
    private const val HEIGHT = 2.2f

    fun load(): ByteArray {
        val body = Mesh().apply {
            // Outer wall, rim, inner wall and the two bottoms, turned around the vertical axis.
            surface(listOf(OUTER to 0f, OUTER to HEIGHT))
            surface(listOf(OUTER to HEIGHT, INNER to HEIGHT))
            surface(listOf(INNER to HEIGHT, INNER to 0.1f))
            surface(listOf(INNER to 0.1f, 0f to 0.1f))
            surface(listOf(0f to 0f, OUTER to 0f))
        }
        val handle = Mesh().apply { handle() }
        return glb(body, handle, texture())
    }

    private class Mesh {
        val positions = mutableListOf<Float>()
        val normals = mutableListOf<Float>()
        val uv = mutableListOf<Float>()
        val indices = mutableListOf<Int>()

        fun vertex(position: List<Float>, normal: List<Float>, u: Float = 0f, v: Float = 0f): Int {
            positions += position
            normals += normal
            uv += listOf(u, v)
            return positions.size / 3 - 1
        }

        fun quad(a: Int, b: Int, c: Int, d: Int) {
            indices += listOf(a, b, c, a, c, d)
        }

        /** Turns the line from the first to the second (radius, height) once around the y axis. */
        fun surface(line: List<Pair<Float, Float>>) {
            val (from, to) = line
            val length = hypot(to.first - from.first, to.second - from.second)
            val outwards = (to.second - from.second) / length
            val up = -(to.first - from.first) / length
            val ring = (0..STEPS).map { step ->
                // The seam is at the back; the texture runs to the right, as seen from outside.
                val angle = 2 * PI * step / STEPS - PI
                val (x, z) = sin(angle).toFloat() to cos(angle).toFloat()
                val u = step.toFloat() / STEPS
                listOf(from, to).map { (radius, height) ->
                    vertex(
                        listOf(x * radius, height, z * radius),
                        listOf(x * outwards, up, z * outwards),
                        u,
                        1 - height / HEIGHT,
                    )
                }
            }
            ring.zipWithNext { (a, d), (b, c) -> quad(a, b, c, d) }
        }

        /** Half a torus standing on the right side of the mug. */
        fun handle() {
            val sides = 16
            val rings = (0..STEPS).map { step ->
                val along = PI * step / STEPS - PI / 2
                val (out, up) = cos(along).toFloat() to sin(along).toFloat()
                (0..sides).map { side ->
                    val around = 2 * PI * side / sides
                    val (n, z) = cos(around).toFloat() to sin(around).toFloat()
                    val reach = 0.6f + 0.13f * n
                    vertex(
                        listOf(OUTER - 0.05f + reach * out, HEIGHT / 2 + reach * up, 0.13f * z),
                        listOf(n * out, n * up, z),
                    )
                }
            }
            rings.zipWithNext { low, high ->
                for (i in 0 until sides) quad(low[i], high[i], high[i + 1], low[i + 1])
            }
        }
    }

    private fun texture(): ByteArray {
        val image = BufferedImage(512, 256, BufferedImage.TYPE_INT_RGB)
        with(image.createGraphics()) {
            color = Color(0x62, 0x00, 0xEE)
            fillRect(0, 0, 512, 256)
            color = Color(0x03, 0xDA, 0xC6)
            fillRect(0, 0, 512, 28)
            fillRect(0, 228, 512, 28)
            color = Color.WHITE
            fillRect(226, 64, 20, 128)
            fillRect(226, 64, 68, 22)
            fillRect(226, 112, 52, 22)
            dispose()
        }
        return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
    }

    private fun glb(body: Mesh, handle: Mesh, texture: ByteArray): ByteArray {
        val data = ByteArrayOutputStream()
        val views = mutableListOf<String>()
        fun view(size: Int, write: ByteBuffer.() -> Unit): Int {
            views += """{"buffer": 0, "byteOffset": ${data.size()}, "byteLength": $size}"""
            data.write(
                ByteBuffer.allocate(size + (4 - size % 4) % 4).order(ByteOrder.LITTLE_ENDIAN).apply(write).array(),
            )
            return views.size - 1
        }
        val accessors = mutableListOf<String>()
        fun floats(values: List<Float>, size: Int): Int {
            val view = view(values.size * 4) { values.forEach { putFloat(it) } }
            accessors +=
                """{"bufferView": $view, "componentType": 5126, "type": "VEC$size", "count": ${values.size / size}}"""
            return accessors.size - 1
        }
        fun primitive(mesh: Mesh, material: Int): String {
            val attributes = """"POSITION": ${floats(mesh.positions, 3)}, "NORMAL": ${floats(mesh.normals, 3)}, """ +
                """"TEXCOORD_0": ${floats(mesh.uv, 2)}"""
            val view = view(mesh.indices.size * 2) { mesh.indices.forEach { putShort(it.toShort()) } }
            accessors +=
                """{"bufferView": $view, "componentType": 5123, "type": "SCALAR", "count": ${mesh.indices.size}}"""
            return """{"attributes": {$attributes}, "indices": ${accessors.size - 1}, "material": $material}"""
        }
        val primitives = listOf(primitive(body, 0), primitive(handle, 1))
        val image = view(texture.size) { put(texture) }
        val json = """
            {"asset": {"version": "2.0"}, "nodes": [{"mesh": 0}], "meshes": [{"primitives": $primitives}],
             "materials": [
               {"pbrMetallicRoughness": {"baseColorTexture": {"index": 0}}},
               {"pbrMetallicRoughness": {"baseColorFactor": [1, 0.35, 0.02, 1], "roughnessFactor": 0.35}}],
             "textures": [{"source": 0}], "images": [{"bufferView": $image, "mimeType": "image/png"}],
             "accessors": $accessors, "bufferViews": $views, "buffers": [{"byteLength": ${data.size()}}]}
        """.trimIndent().toByteArray().let {
            it + ByteArray((4 - it.size % 4) % 4) { ' '.code.toByte() }
        }
        return ByteBuffer.allocate(28 + json.size + data.size()).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("glTF".toByteArray()).putInt(2).putInt(capacity())
            putInt(json.size).put("JSON".toByteArray()).put(json)
            putInt(data.size()).put("BIN\u0000".toByteArray()).put(data.toByteArray())
        }.array()
    }
}
