package io.composecast.server.sdk.glb

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sqrt

/** Collects the triangles of a model by material, then centers and scales the whole. */
internal class GlbParts(private val maxTriangles: Int) {
    private data class Key(val material: GlbMaterial, val hasNormals: Boolean, val hasUv: Boolean)

    private val builders = LinkedHashMap<Key, Builder>()
    private var triangles = 0

    /** The part to add a primitive's [count] triangles to. */
    fun start(material: GlbMaterial, hasNormals: Boolean, hasUv: Boolean, count: Int): Builder {
        reserve(count)
        // Without texture coordinates only the color can be shown.
        val shown = if (hasUv) material else material.copy(texture = null)
        val builder = builders.getOrPut(Key(shown, hasNormals, hasUv)) { Builder(shown, hasNormals, hasUv) }
        require(builders.size <= MAX_PARTS) { "the model uses more than $MAX_PARTS materials" }
        return builder.also(Builder::startPrimitive)
    }

    private fun reserve(count: Int) {
        require(count <= maxTriangles - triangles) {
            "the model has more than $maxTriangles triangles, a texture that repeats on one counted each time; " +
                "simplify it (e.g. Blender's Decimate modifier)"
        }
        triangles += count
    }

    fun build(): GlbModel {
        val filled = builders.values.filterNot { it.indices.isEmpty() }
        require(filled.isNotEmpty()) { "the .glb file has no triangles to show" }
        val low = FloatArray(3) { axis -> filled.minOf { it.positions.extreme(axis, ::minOf) } }
        val high = FloatArray(3) { axis -> filled.maxOf { it.positions.extreme(axis, ::maxOf) } }
        val center = FloatArray(3) { (low[it] + high[it]) / 2 }
        val radius = filled.maxOf { it.positions.radius(center) }
        val halfHeight = (high[1] - low[1]) / 2
        val size = maxOf(radius, halfHeight)
        require(size > 0f && size.isFinite()) { "the model has no size" }
        return GlbModel(
            filled.map { it.part(center, 1 / size) }.sortedBy { it.material.transparent },
            radius / size,
            halfHeight / size,
        )
    }

    private fun Floats.extreme(axis: Int, pick: (Float, Float) -> Float): Float {
        var result = this[axis]
        for (i in axis until size step 3) result = pick(result, this[i])
        return result
    }

    private fun Floats.radius(center: FloatArray): Float {
        var result = 0f
        for (i in 0 until size step 3) result = maxOf(result, hypot(this[i] - center[0], this[i + 2] - center[2]))
        return result
    }

    /** The triangles of one material. */
    inner class Builder(private val material: GlbMaterial, private val hasNormals: Boolean, hasUv: Boolean) {
        val positions = Floats()
        val indices = Ints()
        private val normals = Floats()
        private val uv = Floats()
        private val texture = material.texture.takeIf { hasUv }

        /** Index in this part by source vertex and texture tile, so triangles of a primitive share vertices. */
        private val written = HashMap<Long, Int>()

        fun startPrimitive() = written.clear()

        /** Adds a triangle; [ia], [ib], [ic] tell its vertices apart within the primitive. */
        fun triangle(ia: Int, a: FloatArray, ib: Int, b: FloatArray, ic: Int, c: FloatArray) {
            val across = tiles(U, texture?.wrapU, a, b, c)
            val down = tiles(V, texture?.wrapV, a, b, c)
            if (across.first == across.last && down.first == down.last) {
                indices += shared(ia, a, across.first, down.first)
                indices += shared(ib, b, across.first, down.first)
                indices += shared(ic, c, across.first, down.first)
            } else {
                split(listOf(a, b, c), across, down)
            }
        }

        /**
         * The texture tiles a triangle touches along [axis]. The player does not repeat textures (it
         * clamps outside 0..1), so each tile's piece is moved into 0..1.
         */
        private fun tiles(axis: Int, wrap: GlbWrap?, a: FloatArray, b: FloatArray, c: FloatArray): IntRange {
            if (wrap == null || wrap == GlbWrap.Clamp) return 0..0
            val first = floor(minOf(a[axis], b[axis], c[axis]) + SEAM).toInt()
            val last = ceil(maxOf(a[axis], b[axis], c[axis]) - SEAM).toInt() - 1
            return first..maxOf(first, last)
        }

        /** Cuts a triangle along the borders of the texture tiles it spans. */
        private fun split(triangle: List<FloatArray>, across: IntRange, down: IntRange) {
            val pieces = (across.last.toLong() - across.first + 1) * (down.last.toLong() - down.first + 1)
            require(pieces <= maxTriangles) { "a texture repeats $pieces times on one triangle" }
            // Smaller than this only touches the next tile.
            val sliver = area(triangle[0], triangle[1], triangle[2]) * SLIVER
            for (tileU in across) {
                val strip = triangle.inTile(U, texture?.wrapU, tileU)
                for (tileV in down) {
                    val piece = strip.inTile(V, texture?.wrapV, tileV)
                    val seconds = (1 until piece.size - 1).filter { area(piece[0], piece[it], piece[it + 1]) > sliver }
                    if (seconds.isEmpty()) continue
                    reserve(seconds.size)
                    val corners = piece.map { write(it, tileU, tileV) }
                    for (i in seconds) {
                        indices += corners[0]
                        indices += corners[i]
                        indices += corners[i + 1]
                    }
                }
            }
        }

        /** Twice the area of a triangle. */
        private fun area(a: FloatArray, b: FloatArray, c: FloatArray): Float {
            val (x1, y1, z1) = Triple(b[0] - a[0], b[1] - a[1], b[2] - a[2])
            val (x2, y2, z2) = Triple(c[0] - a[0], c[1] - a[1], c[2] - a[2])
            val (x, y, z) = Triple(y1 * z2 - z1 * y2, z1 * x2 - x1 * z2, x1 * y2 - y1 * x2)
            return sqrt(x * x + y * y + z * z)
        }

        private fun List<FloatArray>.inTile(axis: Int, wrap: GlbWrap?, tile: Int): List<FloatArray> =
            if (wrap == GlbWrap.Clamp) this else cut(axis, tile.toFloat(), 1).cut(axis, tile + 1f, -1)

        /** The part of a convex polygon where `side × (coordinate − border)` is not negative. */
        private fun List<FloatArray>.cut(axis: Int, border: Float, side: Int): List<FloatArray> {
            val result = ArrayList<FloatArray>(size + 1)
            for (i in this.indices) {
                val from = this[i]
                val to = this[(i + 1) % size]
                val fromDistance = side * (from[axis] - border)
                val toDistance = side * (to[axis] - border)
                if (fromDistance >= 0) result += from
                if ((fromDistance >= 0) != (toDistance >= 0)) {
                    val part = fromDistance / (fromDistance - toDistance)
                    result += FloatArray(VERTEX_SIZE) { from[it] + (to[it] - from[it]) * part }
                }
            }
            return result
        }

        private fun shared(source: Int, vertex: FloatArray, tileU: Int, tileV: Int): Int {
            val key = (source.toLong() shl 32) or
                ((tileU.toLong() and TILE_MASK) shl 16) or (tileV.toLong() and TILE_MASK)
            return written.getOrPut(key) { write(vertex, tileU, tileV) }
        }

        private fun write(vertex: FloatArray, tileU: Int, tileV: Int): Int {
            for (i in 0 until 3) positions += vertex[i]
            if (hasNormals) {
                // Cutting a triangle mixes normals, which shortens them.
                val (x, y, z) = Triple(vertex[NORMAL], vertex[NORMAL + 1], vertex[NORMAL + 2])
                val length = sqrt(x * x + y * y + z * z).takeIf { it > 0f } ?: 1f
                normals += x / length
                normals += y / length
                normals += z / length
            }
            texture?.let {
                uv += inTile(vertex[U], tileU, it.wrapU)
                uv += 1 - inTile(vertex[V], tileV, it.wrapV)
            }
            return positions.size / 3 - 1
        }

        private fun inTile(value: Float, tile: Int, wrap: GlbWrap): Float {
            val inside = value - tile
            return if (wrap == GlbWrap.Mirror && tile % 2 != 0) 1 - inside else inside
        }

        fun part(center: FloatArray, scale: Float) = GlbPart(
            material,
            indices.toArray(),
            positions.toArray().also { all -> for (i in all.indices) all[i] = (all[i] - center[i % 3]) * scale },
            if (hasNormals) normals.toArray() else null,
            if (texture != null) uv.toArray() else null,
        )
    }

    companion object {
        /** A vertex while reading: position, normal, texture coordinates. */
        const val VERTEX_SIZE = 8
        const val NORMAL = 3
        const val U = 6
        const val V = 7

        /** Every part is a few operations per frame; the player stops at 20 000. */
        private const val MAX_PARTS = 256

        /** Texture coordinates this close to a tile's border belong to the tile (rounding in exporters). */
        private const val SEAM = 1e-4f
        private const val SLIVER = 1e-6f
        private const val TILE_MASK = 0xFFFFL
    }
}

/** A growing `FloatArray`. */
internal class Floats {
    private var values = FloatArray(INITIAL_SIZE)
    var size = 0
        private set

    operator fun get(index: Int): Float = values[index]

    operator fun plusAssign(value: Float) {
        if (size == values.size) values = values.copyOf(size * 2)
        values[size++] = value
    }

    fun toArray(): FloatArray = values.copyOf(size)
}

/** A growing `IntArray`. */
internal class Ints {
    private var values = IntArray(INITIAL_SIZE)
    var size = 0
        private set

    fun isEmpty(): Boolean = size == 0

    operator fun plusAssign(value: Int) {
        if (size == values.size) values = values.copyOf(size * 2)
        values[size++] = value
    }

    fun toArray(): IntArray = values.copyOf(size)
}

private const val INITIAL_SIZE = 256
