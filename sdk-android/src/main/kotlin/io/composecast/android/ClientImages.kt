package io.composecast.android

import android.content.Context
import android.util.Log
import androidx.compose.remote.player.view.RemoteComposePlayer
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.decode.BitmapFactoryDecoder
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.size.Scale
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MIN_TARGET_DIM_PX = 1080

/** Resolves a server-relative image path (`/media/…`) against [baseUrl]; absolute URLs pass through. */
internal fun resolveImageUrl(url: String, baseUrl: String?): String = when {
    url.startsWith("http://") || url.startsWith("https://") -> url
    url.startsWith("/") && !baseUrl.isNullOrBlank() -> baseUrl.trimEnd('/') + url
    else -> url
}

/**
 * Loads every `USER:image:<url>` bitmap declared in [screen] asynchronously via Coil, downsampled
 * to fit the device screen width, and injects each into [player] via `setUserLocalBitmap`.
 * Returns immediately with zero Coil work for documents whose images are already embedded.
 */
internal suspend fun loadClientImages(
    context: Context,
    player: RemoteComposePlayer,
    screen: ScreenDocument,
    imageLoader: ImageLoader? = null,
) {
    val targets = screen.clientImages()
    if (targets.isEmpty()) return
    val loader = imageLoader ?: SingletonImageLoader.get(context)
    val maxDimPx = context.resources.displayMetrics.widthPixels.coerceAtLeast(MIN_TARGET_DIM_PX)
    coroutineScope {
        for (img in targets) {
            launch {
                val resolvedUrl = resolveImageUrl(img.url, screen.imageBaseUrl)
                val request = ImageRequest.Builder(context)
                    .data(resolvedUrl)
                    .size(maxDimPx, maxDimPx)
                    .scale(Scale.FIT)
                    .precision(Precision.INEXACT)
                    // Software ARGB_8888 via BitmapFactory works on all Android versions and Robolectric.
                    .allowHardware(false)
                    .decoderFactory(BitmapFactoryDecoder.Factory())
                    .build()
                when (val result = loader.execute(request)) {
                    is SuccessResult -> {
                        val bitmap = result.image.toBitmap()
                        withContext(Dispatchers.Main.immediate) {
                            player.setUserLocalBitmap(img.name, bitmap)
                            player.requestLayout()
                            player.invalidate()
                        }
                    }
                    is ErrorResult -> {
                        Log.w("ComposeCast", "Failed to load image '$resolvedUrl'", result.throwable)
                    }
                }
            }
        }
    }
}
