package io.composecast.server.sdk.glb

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64

/**
 * A binary glTF 2.0 file (`.glb`): its JSON and the binary data the JSON points into (T-105).
 *
 * The file may come from anywhere (a url bound to a request parameter), so every offset is checked
 * against the real data and nothing is allocated from a count the file merely claims. A file that
 * cannot be shown throws [IllegalArgumentException] with a message for the screen's author.
 */
internal class GlbFile private constructor(private val json: JsonObject, private val chunk: ByteBuffer?) {
    private val lists = HashMap<String, List<JsonObject>>()
    private val buffers = HashMap<Int, ByteBuffer>()

    /** The objects of a top-level array (`nodes`, `meshes`, …); empty when the file has none. */
    fun list(name: String): List<JsonObject> = lists.getOrPut(name) { json.objects(name) }

    fun item(name: String, index: Int): JsonObject =
        requireNotNull(list(name).getOrNull(index)) { "$name[$index] does not exist" }

    /** The nodes of the scene to show, or null when the file names none. */
    fun sceneNodes(): List<Int>? = list("scenes").getOrNull(json.int("scene") ?: 0)?.ints("nodes")

    /** The accessor [index], whose elements must be of [type] (`SCALAR`, `VEC3`, …). */
    fun accessor(index: Int, type: String): GlbAccessor {
        val accessor = item("accessors", index)
        require("sparse" !in accessor) { "accessors[$index]: sparse accessors are not supported" }
        require(accessor.string("type") == type) {
            "accessors[$index]: expected $type, was ${accessor.string("type")}"
        }
        val view = requireNotNull(accessor.int("bufferView")) { "accessors[$index] has no data" }
        val componentType = accessor.int("componentType")
        val size = requireNotNull(GlbAccessor.SIZES[componentType]) {
            "accessors[$index]: unknown componentType $componentType"
        }
        val elementSize = size * GlbAccessor.COMPONENTS.getValue(type)
        val stride = item("bufferViews", view).int("byteStride") ?: elementSize
        val offset = accessor.int("byteOffset") ?: 0
        val count = accessor.int("count") ?: 0
        val data = bufferView(view)
        require(
            count > 0 && offset >= 0 && stride > 0 &&
                offset + stride.toLong() * (count - 1) + elementSize <= data.limit(),
        ) { "accessors[$index] points outside the file's data" }
        val normalized = accessor["normalized"] == JsonPrimitive(true)
        return GlbAccessor(data, offset, stride, checkNotNull(componentType), normalized, count)
    }

    /** The encoded bytes (PNG, JPEG, …) of `images[index]`. */
    fun image(index: Int): ByteArray {
        val image = item("images", index)
        val data = image.int("bufferView")?.let(::bufferView) ?: dataUri(image.string("uri"), "images[$index]")
        return ByteArray(data.limit()).also { data.duplicate().get(it) }
    }

    private fun bufferView(index: Int): ByteBuffer {
        val view = item("bufferViews", index)
        val buffer = buffer(view.int("buffer") ?: 0)
        val offset = view.int("byteOffset") ?: 0
        val length = view.int("byteLength") ?: 0
        require(offset >= 0 && length >= 0 && offset.toLong() + length <= buffer.limit()) {
            "bufferViews[$index] points outside the file's data"
        }
        return buffer.part(offset, length)
    }

    private fun buffer(index: Int): ByteBuffer = buffers.getOrPut(index) {
        val uri = item("buffers", index).string("uri")
        if (uri == null && index == 0 && chunk != null) chunk else dataUri(uri, "buffers[$index]")
    }

    private fun dataUri(uri: String?, what: String): ByteBuffer {
        val data = uri?.takeIf { it.startsWith("data:") }?.substringAfter(";base64,", "")
        require(!data.isNullOrEmpty()) {
            "$what is not in the file" + (uri?.let { " ('${it.take(MAX_URI_CHARS)}')" } ?: "") +
                ": export one .glb with everything inside"
        }
        return ByteBuffer.wrap(Base64.getMimeDecoder().decode(data)).order(ByteOrder.LITTLE_ENDIAN)
    }

    companion object {
        private const val MAGIC = 0x46546C67
        private const val CHUNK_JSON = 0x4E4F534A
        private const val CHUNK_BIN = 0x004E4942
        private const val HEADER_BYTES = 12
        private const val CHUNK_HEADER_BYTES = 8
        private const val MAX_URI_CHARS = 60

        /** Extensions that change how the file must be read and that this reader knows. */
        private val SUPPORTED = setOf("KHR_mesh_quantization", "KHR_texture_transform")
        private val COMPRESSED_MESHES =
            setOf("KHR_draco_mesh_compression", "EXT_meshopt_compression", "KHR_meshopt_compression")
        private val OTHER_TEXTURES = setOf("KHR_texture_basisu", "EXT_texture_webp", "EXT_texture_avif")

        fun parse(bytes: ByteArray): GlbFile {
            val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            require(bytes.size >= HEADER_BYTES && data.getInt(0) == MAGIC) { "not a .glb file (binary glTF 2.0)" }
            val version = data.getInt(4)
            require(version == 2) { "glTF version $version is not supported, only 2" }
            var json: JsonObject? = null
            var chunk: ByteBuffer? = null
            var at = HEADER_BYTES
            while (at + CHUNK_HEADER_BYTES <= bytes.size) {
                val length = data.getInt(at)
                val start = at + CHUNK_HEADER_BYTES
                require(length >= 0 && length <= bytes.size - start) { "the .glb file is cut off" }
                when (data.getInt(at + Int.SIZE_BYTES)) {
                    CHUNK_JSON -> json = Json.parseToJsonElement(bytes.text(start, length)) as? JsonObject
                    CHUNK_BIN -> chunk = data.part(start, length)
                }
                at = start + length
            }
            checkExtensions(requireNotNull(json) { "the .glb file has no JSON part" })
            return GlbFile(json, chunk)
        }

        /** Material extensions only change the look, so a file that requires one is still shown. */
        private fun checkExtensions(json: JsonObject) {
            val required = (json["extensionsRequired"] as? JsonArray).orEmpty()
                .mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            val unknown = required.firstOrNull { it !in SUPPORTED && !it.startsWith("KHR_materials_") } ?: return
            throw IllegalArgumentException(
                "the .glb file needs $unknown, which is not supported" + when (unknown) {
                    in COMPRESSED_MESHES -> ": export it without mesh compression"
                    in OTHER_TEXTURES -> ": export it with PNG or JPEG textures"
                    else -> ""
                },
            )
        }

        /** The JSON chunk is padded with spaces (some exporters use zeros). */
        private fun ByteArray.text(start: Int, length: Int) =
            String(this, start, length, Charsets.UTF_8).trimEnd(' ', '\u0000')

        private fun ByteBuffer.part(offset: Int, length: Int): ByteBuffer =
            duplicate().position(offset).limit(offset + length).slice().order(ByteOrder.LITTLE_ENDIAN)
    }
}

/** Vertex data or indices, read element by element: the work follows what is drawn, not the file's counts. */
internal class GlbAccessor(
    private val data: ByteBuffer,
    private val offset: Int,
    private val stride: Int,
    private val componentType: Int,
    private val normalized: Boolean,
    val count: Int,
) {
    private val size = SIZES.getValue(componentType)

    fun float(element: Int, component: Int): Float {
        val at = offset + element * stride + component * size
        return when (componentType) {
            BYTE -> data.get(at).toFloat().let { if (normalized) maxOf(it / Byte.MAX_VALUE, -1f) else it }
            SHORT -> data.getShort(at).toFloat().let { if (normalized) maxOf(it / Short.MAX_VALUE, -1f) else it }
            UNSIGNED_BYTE -> int(element, component).let { if (normalized) it / UBYTE_MAX else it.toFloat() }
            UNSIGNED_SHORT -> int(element, component).let { if (normalized) it / USHORT_MAX else it.toFloat() }
            FLOAT -> data.getFloat(at)
            else -> int(element, component).toFloat()
        }
    }

    /** An unsigned value (index, joint); one above [Int.MAX_VALUE] is negative, so range checks reject it. */
    fun int(element: Int, component: Int = 0): Int {
        val at = offset + element * stride + component * size
        return when (size) {
            Byte.SIZE_BYTES -> data.get(at).toUByte().toInt()
            Short.SIZE_BYTES -> data.getShort(at).toUShort().toInt()
            else -> data.getInt(at)
        }
    }

    companion object {
        private const val BYTE = 5120
        private const val UNSIGNED_BYTE = 5121
        private const val SHORT = 5122
        private const val UNSIGNED_SHORT = 5123
        private const val UNSIGNED_INT = 5125
        private const val FLOAT = 5126
        private const val UBYTE_MAX = 255f
        private const val USHORT_MAX = 65535f

        /** Bytes per component, by glTF `componentType`. */
        val SIZES: Map<Int?, Int> =
            mapOf(BYTE to 1, UNSIGNED_BYTE to 1, SHORT to 2, UNSIGNED_SHORT to 2, UNSIGNED_INT to 4, FLOAT to 4)

        /** Components per element, by glTF accessor `type`. */
        val COMPONENTS: Map<String, Int> = mapOf("SCALAR" to 1, "VEC2" to 2, "VEC3" to 3, "VEC4" to 4, "MAT4" to 16)
    }
}

// JSON access that treats a missing or mistyped field as absent; numbers may be written as 5 or 5.0.

internal fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

internal fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

internal fun JsonObject.number(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull

internal fun JsonObject.int(key: String): Int? = number(key)?.toInt()

internal fun JsonObject.objects(key: String): List<JsonObject> =
    (this[key] as? JsonArray).orEmpty().map { it as? JsonObject ?: JsonObject(emptyMap()) }

internal fun JsonObject.numbers(key: String): List<Double> =
    (this[key] as? JsonArray).orEmpty().map { (it as? JsonPrimitive)?.doubleOrNull ?: 0.0 }

internal fun JsonObject.ints(key: String): List<Int> = numbers(key).map(Double::toInt)
