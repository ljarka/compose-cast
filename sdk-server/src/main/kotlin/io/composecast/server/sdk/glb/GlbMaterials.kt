package io.composecast.server.sdk.glb

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** A glTF material: how its triangles look, and where they take their texture coordinates from. */
internal class GlbSurface(
    val material: GlbMaterial,
    val texCoord: Int = 0,
    /** `KHR_texture_transform` as u' = a·u + b·v + c, v' = d·u + e·v + f; null = as they are. */
    val transform: FloatArray? = null,
)

/**
 * The materials of a `.glb`, reduced to what the player can show: the base color and its texture,
 * opaque, cut out or blended, lit or not, with a highlight from a uniform roughness. Metal, normal,
 * emissive and occlusion maps have no counterpart there.
 */
internal class GlbMaterials(private val file: GlbFile) {
    private val surfaces = HashMap<Int, GlbSurface>()
    private val images = HashMap<Triple<Int, GlbAlpha, Float>, GlbImage>()
    private val textures = HashMap<Triple<GlbImage, GlbWrap, GlbWrap>, GlbTexture>()

    /** The material [index], or glTF's default (white, matte) for a mesh without one. */
    operator fun get(index: Int?): GlbSurface =
        if (index == null) DEFAULT else surfaces.getOrPut(index) { read(file.item("materials", index)) }

    private fun read(json: JsonObject): GlbSurface {
        val pbr = json.obj("pbrMetallicRoughness") ?: NOTHING
        val factor = pbr.numbers("baseColorFactor").takeIf { it.size == 4 } ?: WHITE
        val info = pbr.obj("baseColorTexture")
        val alpha = when (json.string("alphaMode")) {
            "MASK" -> GlbAlpha.Mask
            "BLEND" -> GlbAlpha.Blend
            else -> GlbAlpha.Opaque
        }
        val opacity = factor[3].coerceIn(0.0, 1.0)
        // A masked pixel is visible when factor × texture alpha reaches the cutoff.
        val cutoff = ((json.number("alphaCutoff") ?: 0.5) / maxOf(opacity, MIN_OPACITY)).toFloat()
        val image = info?.int("index")?.let { image(it, alpha, if (alpha == GlbAlpha.Mask) cutoff else 0f) }
        // Many exporters mark everything BLEND; what is fully opaque keeps its depth and is never drawn through.
        val transparent = alpha == GlbAlpha.Blend && (opacity < 1.0 || image?.seeThrough == true)
        val roughness = pbr.number("roughnessFactor") ?: 1.0
        val glossy = "metallicRoughnessTexture" !in pbr && roughness < 1.0
        val material = GlbMaterial(
            color = color(factor, if (transparent) opacity else 1.0),
            texture = image?.let { texture(it, checkNotNull(info?.int("index"))) },
            transparent = transparent,
            doubleSided = json["doubleSided"] == JsonPrimitive(true),
            unlit = json.obj("extensions")?.contains("KHR_materials_unlit") == true,
            specular = if (glossy) (MAX_SPECULAR * (1 - roughness).pow(2)).toFloat() else 0f,
            // The Blinn-Phong exponent of a roughness: 2 / α² − 2 with α = roughness².
            shininess = if (glossy) (2 / roughness.pow(4) - 2).coerceIn(1.0, MAX_SHININESS).toFloat() else 1f,
        )
        val moved = info?.obj("extensions")?.obj("KHR_texture_transform")
        return GlbSurface(material, moved?.int("texCoord") ?: info?.int("texCoord") ?: 0, moved?.let(::transform))
    }

    private fun image(texture: Int, alpha: GlbAlpha, cutoff: Float): GlbImage {
        val source = requireNotNull(file.item("textures", texture).int("source")) {
            "textures[$texture] has no PNG or JPEG image"
        }
        return images.getOrPut(Triple(source, alpha, cutoff)) {
            require(images.size < MAX_IMAGES) { "the model uses more than $MAX_IMAGES textures" }
            GlbTextures.prepare(file.image(source), alpha, cutoff, "images[$source]")
        }
    }

    private fun texture(image: GlbImage, texture: Int): GlbTexture {
        val sampler = file.item("textures", texture).int("sampler")?.let { file.item("samplers", it) } ?: NOTHING
        val wrapU = wrap(sampler.int("wrapS"))
        val wrapV = wrap(sampler.int("wrapT"))
        return textures.getOrPut(Triple(image, wrapU, wrapV)) {
            GlbTexture(image.bytes, image.width, image.height, wrapU, wrapV)
        }
    }

    private fun wrap(code: Int?): GlbWrap = when (code) {
        CLAMP_TO_EDGE -> GlbWrap.Clamp
        MIRRORED_REPEAT -> GlbWrap.Mirror
        else -> GlbWrap.Repeat
    }

    /**
     * Scale, then rotate, then move. The rotation turns the way the extension's own example and three.js
     * do; the matrix printed in its text turns the other way.
     */
    private fun transform(json: JsonObject): FloatArray {
        val offset = json.numbers("offset").takeIf { it.size == 2 } ?: listOf(0.0, 0.0)
        val scale = json.numbers("scale").takeIf { it.size == 2 } ?: listOf(1.0, 1.0)
        val rotation = json.number("rotation") ?: 0.0
        return doubleArrayOf(
            cos(rotation) * scale[0],
            sin(rotation) * scale[1],
            offset[0],
            -sin(rotation) * scale[0],
            cos(rotation) * scale[1],
            offset[1],
        ).map(Double::toFloat).toFloatArray()
    }

    /** glTF factors are linear; the player multiplies sRGB values. */
    private fun color(factor: List<Double>, opacity: Double): Int {
        val (r, g, b) = factor.take(3).map { (srgb(it.coerceIn(0.0, 1.0)) * CHANNEL_MAX).roundToInt() }
        return ((opacity * CHANNEL_MAX).roundToInt() shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun srgb(linear: Double): Double =
        if (linear <= 0.0031308) linear * 12.92 else 1.055 * linear.pow(1 / 2.4) - 0.055

    private companion object {
        const val CLAMP_TO_EDGE = 33071
        const val MIRRORED_REPEAT = 33648
        const val CHANNEL_MAX = 255

        /** All bitmaps of a document share 18 MB: this many would already be tiny. */
        const val MAX_IMAGES = 32
        const val MIN_OPACITY = 1e-3
        const val MAX_SPECULAR = 0.8
        const val MAX_SHININESS = 256.0
        val WHITE = listOf(1.0, 1.0, 1.0, 1.0)
        val NOTHING = JsonObject(emptyMap())
        val DEFAULT = GlbSurface(GlbMaterial())
    }
}
