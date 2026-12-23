package io.composecast.server.sdk.glb

/**
 * A 3D model ready to draw (T-105, ADR 0070): triangles grouped by material, centered on the
 * vertical axis and scaled so that the larger of [radius] and [halfHeight] is 1.
 */
internal class GlbModel(
    /** Opaque parts first: the player blends the transparent ones over what is already drawn. */
    val parts: List<GlbPart>,
    /** The largest distance of a vertex from the vertical axis: the model stays inside when it turns. */
    val radius: Float,
    val halfHeight: Float,
) {
    val triangles: Int get() = parts.sumOf { it.indices.size / 3 }
}

/** The triangles of one [material]. Without [normals] every triangle is shaded flat. */
internal class GlbPart(
    val material: GlbMaterial,
    val indices: IntArray,
    val positions: FloatArray,
    val normals: FloatArray?,
    /** For the player: 0..1 with v = 0 at the bottom row of the texture (glTF counts from the top). */
    val uv: FloatArray?,
)

/** What the player can show of a glTF material. Equal materials are drawn together. */
internal data class GlbMaterial(
    /** sRGB ARGB; multiplies the [texture]. */
    val color: Int = 0xFFFFFFFF.toInt(),
    val texture: GlbTexture? = null,
    val transparent: Boolean = false,
    val doubleSided: Boolean = false,
    val unlit: Boolean = false,
    /** Strength and exponent of the highlight; strength 0 = matte. */
    val specular: Float = 0f,
    val shininess: Float = 1f,
)

/** An encoded image (PNG or JPEG) of [width] × [height] pixels and how it repeats outside 0..1. */
internal class GlbTexture(
    val bytes: ByteArray,
    val width: Int,
    val height: Int,
    val wrapU: GlbWrap,
    val wrapV: GlbWrap,
)

internal enum class GlbWrap { Repeat, Mirror, Clamp }
