package io.composecast.server.sdk.glb

import kotlinx.serialization.json.JsonObject
import kotlin.math.sqrt

/**
 * Reads a `.glb` file into the triangles the player draws (T-105, ADR 0070): the file's scene in its
 * default pose, with every node transform and skin already applied. Animations, morph targets, vertex
 * colors, lines, points, lights and cameras are left out.
 */
internal class GlbReader private constructor(private val file: GlbFile, maxTriangles: Int) {
    private val materials = GlbMaterials(file)
    private val parts = GlbParts(maxTriangles)

    /** World transform by node; null for nodes outside the scene, which are not shown. */
    private val worlds = arrayOfNulls<DoubleArray>(file.list("nodes").size)
    private val poses = HashMap<Int, List<DoubleArray>>()

    /** The transform of one vertex: its node's, or the blend of its joints. */
    private fun interface Placement {
        fun of(vertex: Int): DoubleArray
    }

    private fun read(): GlbModel {
        placeNodes()
        file.list("nodes").forEachIndexed { index, node ->
            val world = worlds[index] ?: return@forEachIndexed
            val mesh = node.int("mesh") ?: return@forEachIndexed
            file.item("meshes", mesh).objects("primitives").forEach { readPrimitive(it, node.int("skin"), world) }
        }
        return parts.build()
    }

    private fun placeNodes() {
        val nodes = file.list("nodes")
        val roots = file.sceneNodes() ?: (nodes.indices - nodes.flatMap { it.ints("children") }.toSet())
        val waiting = ArrayDeque(roots.map { it to Transforms.IDENTITY })
        while (waiting.isNotEmpty()) {
            val (index, parent) = waiting.removeFirst()
            val node = file.item("nodes", index)
            require(worlds[index] == null) { "nodes[$index] is placed twice" }
            val world = Transforms.multiply(parent, Transforms.ofNode(node))
            worlds[index] = world
            node.ints("children").forEach { waiting += it to world }
        }
    }

    private fun readPrimitive(primitive: JsonObject, skin: Int?, world: DoubleArray) {
        val attributes = primitive.obj("attributes") ?: return
        val positions = file.accessor(attributes.int("POSITION") ?: return, "VEC3")
        val corners = corners(primitive, positions.count) ?: return
        if (corners.triangles == 0) return
        fun attribute(name: String, type: String): GlbAccessor? = attributes.int(name)?.let { index ->
            file.accessor(index, type).also { require(it.count >= positions.count) { "$name has too few elements" } }
        }
        val surface = materials[primitive.int("material")]
        val normals = attribute("NORMAL", "VEC3")
        val uv = if (surface.material.texture == null) null else attribute("TEXCOORD_${surface.texCoord}", "VEC2")
        val placement = skin?.let { skinned(it, ::attribute) } ?: Placement { world }

        val vertices = HashMap<Int, FloatArray>()
        fun vertex(index: Int): FloatArray = vertices.getOrPut(index) {
            require(index in 0 until positions.count) { "a triangle uses vertex $index of ${positions.count}" }
            FloatArray(GlbParts.VERTEX_SIZE).also { vertex ->
                val matrix = placement.of(index)
                Transforms.point(matrix, positions, index, vertex)
                if (normals != null) Transforms.normal(matrix, normals, index, vertex)
                if (uv != null) texturePoint(uv, index, surface.transform, vertex)
            }
        }

        val part = parts.start(surface.material, hasNormals = normals != null, hasUv = uv != null, corners.triangles)
        // A mirroring transform turns triangles inside out: swap two corners to keep their front.
        val mirrored = Transforms.mirrors(placement.of(corners.vertex(0, 0).coerceIn(0, positions.count - 1)))
        for (triangle in 0 until corners.triangles) {
            val a = corners.vertex(triangle, 0)
            val b = corners.vertex(triangle, if (mirrored) 2 else 1)
            val c = corners.vertex(triangle, if (mirrored) 1 else 2)
            part.triangle(a, vertex(a), b, vertex(b), c, vertex(c))
        }
    }

    private fun texturePoint(uv: GlbAccessor, index: Int, transform: FloatArray?, vertex: FloatArray) {
        val u = uv.float(index, 0)
        val v = uv.float(index, 1)
        vertex[GlbParts.U] = transform?.let { it[0] * u + it[1] * v + it[2] } ?: u
        vertex[GlbParts.V] = transform?.let { it[3] * u + it[4] * v + it[5] } ?: v
    }

    /** The triangles of a primitive as vertex indices, computed on demand. */
    private class Corners(val triangles: Int, val vertex: (triangle: Int, corner: Int) -> Int)

    private fun corners(primitive: JsonObject, vertexCount: Int): Corners? {
        val indices = primitive.int("indices")?.let { file.accessor(it, "SCALAR") }
        val count = indices?.count ?: vertexCount
        fun at(i: Int) = indices?.int(i) ?: i
        return when (primitive.int("mode") ?: TRIANGLES) {
            TRIANGLES -> Corners(count / 3) { triangle, corner -> at(triangle * 3 + corner) }
            // Every other triangle of a strip runs backwards.
            TRIANGLE_STRIP -> Corners(maxOf(count - 2, 0)) { triangle, corner ->
                at(triangle + if (triangle % 2 == 0 || corner == 0) corner else 3 - corner)
            }
            TRIANGLE_FAN -> Corners(maxOf(count - 2, 0)) { triangle, corner ->
                at(if (corner == 0) 0 else triangle + corner)
            }
            else -> null
        }
    }

    /** glTF ignores the node's own transform for a skinned mesh: its joints place every vertex. */
    private fun skinned(skin: Int, attribute: (String, String) -> GlbAccessor?): Placement? {
        val joints = attribute("JOINTS_0", "VEC4") ?: return null
        val weights = attribute("WEIGHTS_0", "VEC4") ?: return null
        val pose = poses.getOrPut(skin) { pose(file.item("skins", skin)) }
        return Placement { vertex ->
            val blend = DoubleArray(16)
            var total = 0f
            for (i in 0 until 4) {
                val weight = weights.float(vertex, i)
                if (weight <= 0f) continue
                val joint = requireNotNull(pose.getOrNull(joints.int(vertex, i))) { "skins[$skin] has too few joints" }
                for (k in blend.indices) blend[k] += weight * joint[k]
                total += weight
            }
            if (total > 0f) blend.also { for (k in it.indices) it[k] /= total.toDouble() } else Transforms.IDENTITY
        }
    }

    private fun pose(skin: JsonObject): List<DoubleArray> {
        val inverse = skin.int("inverseBindMatrices")?.let { file.accessor(it, "MAT4") }
        val joints = skin.ints("joints")
        require(inverse == null || inverse.count >= joints.size) { "a skin has too few inverse bind matrices" }
        return joints.mapIndexed { i, joint ->
            val world = worlds.getOrNull(joint) ?: Transforms.IDENTITY
            if (inverse == null) return@mapIndexed world
            Transforms.multiply(world, DoubleArray(16) { inverse.float(i, it).toDouble() })
        }
    }

    companion object {
        private const val TRIANGLES = 4
        private const val TRIANGLE_STRIP = 5
        private const val TRIANGLE_FAN = 6

        /**
         * The player draws on the CPU, in every frame that turns or scrolls the model (measured in
         * docs/remote-compose.md, "3D scenes"): up to [SMOOTH_TRIANGLES] fit a frame, above
         * [MAX_TRIANGLES] a model is not shown.
         */
        const val SMOOTH_TRIANGLES = 20_000
        const val MAX_TRIANGLES = 50_000

        /** @throws IllegalArgumentException when the file cannot be shown, saying why. */
        fun read(bytes: ByteArray, maxTriangles: Int = MAX_TRIANGLES): GlbModel =
            GlbReader(GlbFile.parse(bytes), maxTriangles).read()
    }
}

/** 4 × 4 transforms as column-major arrays of 16, the way glTF stores them. */
private object Transforms {
    val IDENTITY = DoubleArray(16) { if (it % 5 == 0) 1.0 else 0.0 }

    fun multiply(a: DoubleArray, b: DoubleArray) = DoubleArray(16) { i ->
        val row = i % 4
        val column = i - row
        a[row] * b[column] + a[4 + row] * b[column + 1] + a[8 + row] * b[column + 2] + a[12 + row] * b[column + 3]
    }

    /** A node's `matrix`, or its translation × rotation (a quaternion) × scale. */
    fun ofNode(node: JsonObject): DoubleArray {
        node.numbers("matrix").takeIf { it.size == 16 }?.let { return it.toDoubleArray() }
        val (tx, ty, tz) = node.numbers("translation").takeIf { it.size == 3 } ?: listOf(0.0, 0.0, 0.0)
        val rotation = node.numbers("rotation").takeIf { it.size == 4 } ?: listOf(0.0, 0.0, 0.0, 1.0)
        val (x, y, z) = rotation
        val w = rotation[3]
        val (sx, sy, sz) = node.numbers("scale").takeIf { it.size == 3 } ?: listOf(1.0, 1.0, 1.0)
        return doubleArrayOf(
            (1 - 2 * (y * y + z * z)) * sx, 2 * (x * y + w * z) * sx, 2 * (x * z - w * y) * sx, 0.0,
            2 * (x * y - w * z) * sy, (1 - 2 * (x * x + z * z)) * sy, 2 * (y * z + w * x) * sy, 0.0,
            2 * (x * z + w * y) * sz, 2 * (y * z - w * x) * sz, (1 - 2 * (x * x + y * y)) * sz, 0.0,
            tx, ty, tz, 1.0,
        )
    }

    fun point(m: DoubleArray, positions: GlbAccessor, index: Int, vertex: FloatArray) {
        val x = positions.float(index, 0)
        val y = positions.float(index, 1)
        val z = positions.float(index, 2)
        for (i in 0 until 3) {
            val value = (m[i] * x + m[4 + i] * y + m[8 + i] * z + m[12 + i]).toFloat()
            require(value.isFinite()) { "a vertex position is not a number" }
            vertex[i] = value
        }
    }

    /** Normals follow the inverse transpose, so they stay perpendicular under uneven scaling. */
    fun normal(m: DoubleArray, normals: GlbAccessor, index: Int, vertex: FloatArray) {
        val x = normals.float(index, 0)
        val y = normals.float(index, 1)
        val z = normals.float(index, 2)
        val sign = if (mirrors(m)) -1 else 1
        val normal = DoubleArray(3) { i ->
            sign * (cofactor(m, i, 0) * x + cofactor(m, i, 1) * y + cofactor(m, i, 2) * z)
        }
        val length = sqrt(normal.sumOf { it * it })
        for (i in 0 until 3) {
            vertex[GlbParts.NORMAL + i] = if (length > 0) (normal[i] / length).toFloat() else UP[i]
        }
    }

    fun mirrors(m: DoubleArray): Boolean = (0 until 3).sumOf { m[it] * cofactor(m, it, 0) } < 0

    /** The cofactor of the element in [row] and [column] of the upper 3 × 3 part. */
    private fun cofactor(m: DoubleArray, row: Int, column: Int): Double {
        val (r1, r2) = (row + 1) % 3 to (row + 2) % 3
        val (c1, c2) = (column + 1) % 3 * 4 to (column + 2) % 3 * 4
        return m[c1 + r1] * m[c2 + r2] - m[c2 + r1] * m[c1 + r2]
    }

    private val UP = floatArrayOf(0f, 1f, 0f)
}
