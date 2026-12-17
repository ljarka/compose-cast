package io.composecast.authoring

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/** An inspiration image to send with a message (T-083): the bytes the server gets, and their type. */
internal class ChatImage(val bytes: ByteArray, val mime: String)

/** The longest side of a sent image: enough for a vision model, small enough for a phone upload. */
internal const val MAX_IMAGE_SIDE = 1280

private const val JPEG_QUALITY = 85

/** How much a [width] × [height] image shrinks so that its longest side is at most [MAX_IMAGE_SIDE]. */
internal fun downscale(width: Int, height: Int): Float {
    val longest = max(width, height)
    return if (longest <= MAX_IMAGE_SIDE || longest <= 0) 1f else MAX_IMAGE_SIDE.toFloat() / longest
}

/**
 * Reads the picked image [uri], shrinks it to [MAX_IMAGE_SIDE] and encodes it again: JPEG, or PNG
 * when it has transparency (JPEG would turn it black). Off the main thread.
 */
internal fun loadChatImage(resolver: ContentResolver, uri: Uri): ChatImage {
    val bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        // ImageDecoder also applies the photo's EXIF rotation.
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            val scale = downscale(info.size.width, info.size.height)
            if (scale < 1f) {
                decoder.setTargetSize(
                    (info.size.width * scale).roundToInt().coerceAtLeast(1),
                    (info.size.height * scale).roundToInt().coerceAtLeast(1),
                )
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    } else {
        decodeSampled(resolver, uri)
    }
    val out = ByteArrayOutputStream()
    val png = bitmap.hasAlpha()
    bitmap.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
    return ChatImage(out.toByteArray(), if (png) "image/png" else "image/jpeg")
}

private fun decodeSampled(resolver: ContentResolver, uri: Uri): Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_IMAGE_SIDE) sample *= 2
    val decoded = resolver.openInputStream(uri).use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    } ?: error("Not an image")
    val scale = downscale(decoded.width, decoded.height)
    if (scale >= 1f) return decoded
    return Bitmap.createScaledBitmap(
        decoded,
        (decoded.width * scale).roundToInt().coerceAtLeast(1),
        (decoded.height * scale).roundToInt().coerceAtLeast(1),
        true,
    )
}
