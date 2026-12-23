package io.composecast.server.sdk.glb

import java.awt.RenderingHints
import java.awt.color.ColorSpace
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import kotlin.math.max
import kotlin.math.roundToInt

/** How a material uses the alpha of its texture. */
internal enum class GlbAlpha { Opaque, Mask, Blend }

/** An image prepared for the player; [seeThrough]: some of its pixels are not fully opaque. */
internal class GlbImage(val bytes: ByteArray, val width: Int, val height: Int, val seeThrough: Boolean)

/**
 * Images of a `.glb` as the player needs them: at most [MAX_SIZE] px, without alpha for opaque
 * materials (the player would cut holes) and with all-or-nothing alpha for masked ones. An image
 * that is already right keeps its original bytes.
 */
internal object GlbTextures {
    /** Enough for a phone's width; the player samples the nearest pixel, so more only flickers. */
    const val MAX_SIZE = 1024
    private const val MAX_SOURCE_PIXELS = 4096L * 4096
    private const val KEEP_PNG_BYTES = 256 * 1024
    private const val JPEG_QUALITY = 0.9f
    private const val OPAQUE = 0xFF

    /** [cutoff] (0..1): texture alpha from which a masked pixel is visible. */
    fun prepare(bytes: ByteArray, alpha: GlbAlpha, cutoff: Float, what: String): GlbImage {
        val source = decode(bytes, what)
        val hasAlpha = source.colorModel.hasAlpha()
        val prepared = when {
            !hasAlpha -> resize(source)
            alpha == GlbAlpha.Opaque -> resize(mapAlpha(source, BufferedImage.TYPE_INT_RGB) { OPAQUE })
            alpha == GlbAlpha.Mask -> mapAlpha(resize(source), BufferedImage.TYPE_INT_ARGB) {
                if (it >= cutoff * OPAQUE) OPAQUE else 0
            }
            else -> resize(source)
        }
        return GlbImage(
            if (prepared === source) bytes else encode(prepared),
            prepared.width,
            prepared.height,
            seeThrough = prepared.colorModel.hasAlpha() && prepared.pixels().any { it ushr 24 != OPAQUE },
        )
    }

    private fun decode(bytes: ByteArray, what: String): BufferedImage {
        ImageIO.createImageInputStream(ByteArrayInputStream(bytes)).use { input ->
            val reader = ImageIO.getImageReaders(input).asSequence().firstOrNull()
            requireNotNull(reader) { "$what: unsupported image format, only PNG and JPEG" }
            try {
                reader.input = input
                val width = reader.getWidth(0)
                val height = reader.getHeight(0)
                // Checked before decoding: a small file can claim a huge picture.
                require(width.toLong() * height <= MAX_SOURCE_PIXELS) {
                    "$what is $width × $height px, larger than 4096 × 4096"
                }
                return reader.read(0).withoutGray()
            } finally {
                reader.dispose()
            }
        }
    }

    /** Java takes gray for linear light and would brighten a gray picture with alpha: copy its samples. */
    private fun BufferedImage.withoutGray(): BufferedImage {
        if (colorModel.colorSpace.type != ColorSpace.TYPE_GRAY || raster.numBands < 2) return this
        val shift = sampleModel.getSampleSize(0) - Byte.SIZE_BITS
        val gray = raster.getSamples(0, 0, width, height, 0, null as IntArray?)
        val alpha = raster.getSamples(0, 0, width, height, 1, null as IntArray?)
        val pixels = IntArray(gray.size) { (alpha[it] shr shift shl 24) or ((gray[it] shr shift) * 0x010101) }
        return BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB).also {
            it.setRGB(0, 0, width, height, pixels, 0, width)
        }
    }

    /** Halves the picture until the last step, so every source pixel counts. */
    private fun resize(source: BufferedImage): BufferedImage {
        var image = source
        while (max(image.width, image.height) > MAX_SIZE) {
            val scale = max(0.5, MAX_SIZE.toDouble() / max(image.width, image.height))
            val width = max(1, (image.width * scale).roundToInt())
            val height = max(1, (image.height * scale).roundToInt())
            val type = if (image.colorModel.hasAlpha()) BufferedImage.TYPE_INT_ARGB else BufferedImage.TYPE_INT_RGB
            val target = BufferedImage(width, height, type)
            val graphics = target.createGraphics()
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            graphics.drawImage(image, 0, 0, width, height, null)
            graphics.dispose()
            image = target
        }
        return image
    }

    private fun mapAlpha(source: BufferedImage, type: Int, change: (Int) -> Int): BufferedImage {
        val pixels = source.pixels()
        for (i in pixels.indices) {
            pixels[i] = (pixels[i] and 0x00FFFFFF) or (change(pixels[i] ushr 24) shl 24)
        }
        return BufferedImage(source.width, source.height, type).also {
            it.setRGB(0, 0, source.width, source.height, pixels, 0, source.width)
        }
    }

    private fun BufferedImage.pixels(): IntArray = getRGB(0, 0, width, height, null, 0, width)

    /** PNG for alpha and for small files (flat color palettes stay exact), else the smaller of PNG and JPEG. */
    private fun encode(image: BufferedImage): ByteArray {
        val png = ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
        if (image.colorModel.hasAlpha() || png.size <= KEEP_PNG_BYTES) return png
        val jpeg = ByteArrayOutputStream()
        val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
        ImageIO.createImageOutputStream(jpeg).use { output ->
            writer.output = output
            val param = writer.defaultWriteParam
            param.compressionMode = ImageWriteParam.MODE_EXPLICIT
            param.compressionQuality = JPEG_QUALITY
            writer.write(null, IIOImage(image, null, null), param)
        }
        writer.dispose()
        return if (jpeg.size() < png.size) jpeg.toByteArray() else png
    }
}
