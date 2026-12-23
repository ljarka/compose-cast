package io.composecast.server.sdk.glb

import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.imageio.ImageIO

/** Builds `.glb` files for tests: add the data, then refer to it by the returned index in [build]'s JSON. */
internal class TestGlb {
    private val data = ByteArrayOutputStream()
    private val views = mutableListOf<String>()
    private val accessors = mutableListOf<String>()

    /** An accessor of [type] (`VEC3`, …) with 32-bit floats. */
    fun floats(type: String, vararg values: Number): Int {
        val bytes = little(values.size * 4) { values.forEach { putFloat(it.toFloat()) } }
        return accessor(type, values.size, FLOAT, bytes)
    }

    /** An accessor of [type] (`SCALAR`, …) with 16-bit unsigned integers. */
    fun shorts(type: String, vararg values: Int): Int {
        val bytes = little(values.size * 2) { values.forEach { putShort(it.toShort()) } }
        return accessor(type, values.size, UNSIGNED_SHORT, bytes)
    }

    /** A buffer view with [content], e.g. an image file. */
    fun bytes(content: ByteArray): Int {
        while (data.size() % 4 != 0) data.write(0)
        views += """{"buffer": 0, "byteOffset": ${data.size()}, "byteLength": ${content.size}}"""
        data.write(content)
        return views.size - 1
    }

    private fun accessor(type: String, size: Int, componentType: Int, bytes: ByteArray): Int {
        val count = size / GlbAccessor.COMPONENTS.getValue(type)
        accessors +=
            """{"bufferView": ${bytes(bytes)}, "componentType": $componentType, "type": "$type", "count": $count}"""
        return accessors.size - 1
    }

    /** The file: [json] holds the root object's other fields (`"nodes": […], "meshes": […]`). */
    fun build(json: String): ByteArray {
        while (data.size() % 4 != 0) data.write(0)
        return pack(
            """
            {"asset": {"version": "2.0"}, "buffers": [{"byteLength": ${data.size()}}],
            "bufferViews": [${views.joinToString()}], "accessors": [${accessors.joinToString()}], $json}
            """.trimIndent(),
            data.toByteArray(),
        )
    }

    companion object {
        private const val FLOAT = 5126
        private const val UNSIGNED_SHORT = 5123

        fun pack(json: String, data: ByteArray = ByteArray(0), version: Int = 2): ByteArray {
            val text = json.toByteArray().let { it + ByteArray((4 - it.size % 4) % 4) { ' '.code.toByte() } }
            return little(28 + text.size + data.size) {
                put("glTF".toByteArray()).putInt(version).putInt(capacity())
                putInt(text.size).put("JSON".toByteArray()).put(text)
                putInt(data.size).put("BIN\u0000".toByteArray()).put(data)
            }
        }

        /** One triangle in the plane z = 0, its front towards +z. */
        fun triangle(): ByteArray = TestGlb().run {
            val positions = floats("VEC3", 0, 0, 0, 2, 0, 0, 0, 4, 0)
            build(""""nodes": [{"mesh": 0}], "meshes": [{"primitives": [{"attributes": {"POSITION": $positions}}]}]""")
        }

        fun png(width: Int, height: Int, type: Int = BufferedImage.TYPE_INT_ARGB, argb: (Int, Int) -> Int): ByteArray {
            val image = BufferedImage(width, height, type)
            for (y in 0 until height) for (x in 0 until width) image.setRGB(x, y, argb(x, y))
            return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
        }

        private fun little(size: Int, write: ByteBuffer.() -> Unit): ByteArray =
            ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).apply(write).array()
    }
}
