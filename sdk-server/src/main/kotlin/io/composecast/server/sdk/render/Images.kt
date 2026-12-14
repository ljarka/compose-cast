package io.composecast.server.sdk.render

import androidx.compose.remote.creation.dsl.RcContentScale
import androidx.compose.remote.creation.dsl.RcImage
import androidx.compose.remote.creation.dsl.RcScope
import androidx.compose.remote.creation.dsl.height
import androidx.compose.remote.creation.dsl.min
import androidx.compose.remote.creation.dsl.remoteNamedPlatformBitmap
import io.composecast.protocol.Component
import io.composecast.protocol.Dimension
import io.composecast.protocol.ScreenDefinition
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

// Images and icons are fetched on the server and embedded, named `image:<url>`; a failed or
// rejected fetch renders the alt text (ADR 0003).

/**
 * Remote Compose player's default `Limits.MAX_BITMAP_MEMORY` is 20 MB (`sum(width * height * 4)`
 * across all `BitmapData` ops in one document); exceeding it disables the player with
 * `"Bitmap memory …MB!"` (`RemoteComposeView.setDocument`, alpha25). Scaling images down when a
 * document would exceed 18 MB keeps every screen under the player's cap while leaving normal
 * screens byte-identical.
 */
internal const val MAX_DOCUMENT_BITMAP_BYTES: Long = 18L * 1024 * 1024

/**
 * Resolves all unique image URLs referenced by [screen] and downscales them uniformly if their
 * combined uncompressed RGBA footprint would exceed [maxBytes]. Returns the per-render image
 * lookup so repeated URLs still share one [EncodedImage] instance (deduplicated by RC writer).
 */
internal fun prepareDocumentImages(
    screen: ScreenDefinition,
    maxBytes: Long = MAX_DOCUMENT_BITMAP_BYTES,
    fetch: (String) -> EncodedImage?,
): (String) -> EncodedImage? {
    val urls = collectImageUrls(screen.components)
    if (urls.isEmpty()) return fetch
    val resolved = linkedMapOf<String, EncodedImage>()
    for (url in urls) {
        fetch(url)?.let { resolved[url] = it }
    }
    if (resolved.isEmpty()) return fetch
    val totalBytes = resolved.values.sumOf { it.bitmapMemoryBytes }
    if (totalBytes <= maxBytes) return { url -> resolved[url] ?: fetch(url) }

    val scale = sqrt(maxBytes.toDouble() / totalBytes.toDouble())
    val scaled = resolved.mapValues { (_, img) -> downscale(img, scale) }
    return { url -> scaled[url] ?: fetch(url) }
}

/**
 * Pre-allocated client-loaded RC images for one render pass (ADR 0049). Allocated in `scope.global { }`
 * (behavior 18) so `NamedVariable` lives at document level.
 * - [allocateNamed]: 1×1 transparent PNG placeholders named `USER:image:<url>` (AndroidX + Coil).
 * - [allocateUrl]: 1×1 `ENCODING_URL` bitmaps with absolute URLs (`rc-players` + Coil/Darwin on iOS).
 */
internal class ClientImageRefs private constructor(private val refs: Map<String, RcImage>) {
    operator fun get(url: String): RcImage? = refs[url]

    companion object {
        val EMPTY = ClientImageRefs(emptyMap())

        fun allocateNamed(scope: RcScope, screen: ScreenDefinition): ClientImageRefs {
            val urls = collectImageUrls(screen.components)
            if (urls.isEmpty()) return EMPTY
            val refs = linkedMapOf<String, RcImage>()
            scope.global {
                for (url in urls) {
                    refs[url] = remoteNamedPlatformBitmap(
                        "USER:$IMAGE_NAME_PREFIX$url",
                        EncodedImage(PLACEHOLDER_PNG, 1, 1),
                    )
                }
            }
            return ClientImageRefs(refs)
        }

        fun allocateUrl(scope: RcScope, screen: ScreenDefinition, baseUrl: String?): ClientImageRefs {
            val urls = collectImageUrls(screen.components)
            if (urls.isEmpty()) return EMPTY
            val refs = linkedMapOf<String, RcImage>()
            scope.global {
                for (url in urls) {
                    val resolved = resolveUrl(url, baseUrl)
                    refs[url] = remoteNamedBitmapUrl("$IMAGE_NAME_PREFIX$url", resolved)
                }
            }
            return ClientImageRefs(refs)
        }

        private fun resolveUrl(url: String, baseUrl: String?): String = when {
            url.startsWith("http://") || url.startsWith("https://") -> url
            url.startsWith("/") && !baseUrl.isNullOrBlank() -> baseUrl.trimEnd('/') + url
            else -> url
        }
    }
}

private val PLACEHOLDER_PNG: ByteArray = ByteArrayOutputStream().also { out ->
    ImageIO.write(BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB), "png", out)
}.toByteArray()

private const val DEFAULT_CLIENT_WRAP_WIDTH_DP = 160
private const val DEFAULT_CLIENT_IMAGE_HEIGHT_RATIO = 9f / 16f

private fun collectImageUrls(components: List<Component>): Set<String> {
    val urls = linkedSetOf<String>()
    fun walk(list: List<Component>) {
        for (c in list) {
            when (c) {
                is Component.Image -> urls += c.url
                is Component.Icon -> urls += c.url
                is Component.Button -> c.icon?.let { urls += it }
                else -> Unit
            }
            c.childLists().forEach { (_, children) -> walk(children) }
        }
    }
    walk(components)
    return urls
}

private fun downscale(image: EncodedImage, scale: Double): EncodedImage {
    val newWidth = max(1, floor(image.width * scale).toInt())
    val newHeight = max(1, floor(image.height * scale).toInt())
    if (newWidth >= image.width && newHeight >= image.height) return image
    val decoded = ImageIO.read(ByteArrayInputStream(image.bytes)) ?: return image
    val hasAlpha = decoded.colorModel.hasAlpha()
    val target = BufferedImage(
        newWidth,
        newHeight,
        if (hasAlpha) BufferedImage.TYPE_INT_ARGB else BufferedImage.TYPE_INT_RGB,
    )
    val g = target.createGraphics()
    try {
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        g.drawImage(decoded, 0, 0, newWidth, newHeight, null)
    } finally {
        g.dispose()
    }
    val out = ByteArrayOutputStream()
    val format = if (hasAlpha) "png" else "jpg"
    if (!ImageIO.write(target, format, out)) return image
    return EncodedImage(out.toByteArray(), newWidth, newHeight)
}

internal fun RcScope.renderImage(env: RenderEnv, node: Component.Image, slot: Slot) {
    val clientRef = env.clientImageRefs[node.url]
    val image = if (clientRef != null) null else env.image(node.url)
    if (clientRef == null && image == null) {
        Text(
            node.alt.ifBlank { node.url },
            modifier = boxModel(env, node.modifier, slot),
            color = env.theme.placeholder,
            fontSize = sp(12),
        )
        return
    }
    val aspectRatio = node.aspectRatio
    val widthMod = node.modifier.width
    val heightMod = node.modifier.height
    val modifier = when {
        heightMod != null -> {
            val defaultWidth = if (widthMod == null && aspectRatio != null && heightMod is Dimension.Dp) {
                Dimension.Dp((heightMod.value * aspectRatio).roundToInt())
            } else {
                defaultWidth(slot)
            }
            boxModel(env, node.modifier, slot, defaultWidth = defaultWidth)
        }
        aspectRatio != null -> when {
            widthMod is Dimension.Dp -> boxModel(
                env,
                node.modifier,
                slot,
                defaultHeight = Dimension.Dp((widthMod.value / aspectRatio).roundToInt()),
            )
            widthMod == Dimension.Wrap ||
                (widthMod == null && slot.axis == Axis.Horizontal && node.modifier.weight == null) -> {
                val baseWidth = image?.width ?: DEFAULT_CLIENT_WRAP_WIDTH_DP
                boxModel(
                    env,
                    node.modifier,
                    slot,
                    defaultHeight = Dimension.Dp((baseWidth / aspectRatio).roundToInt()),
                )
            }
            else -> {
                val contentWidthDp = windowWidth() / density() - env.screenPaddingX
                boxModel(env, node.modifier, slot).height(written(contentWidthDp / aspectRatio))
            }
        }
        else -> {
            val contentWidthDp = windowWidth() / density() - env.screenPaddingX
            if (image == null) {
                boxModel(env, node.modifier, slot)
                    .height(written(contentWidthDp * DEFAULT_CLIENT_IMAGE_HEIGHT_RATIO))
            } else {
                val ratio = image.height.toFloat() / image.width
                boxModel(env, node.modifier, slot)
                    .height(written(min(contentWidthDp * ratio, image.height.toFloat())))
            }
        }
    }
    val rcImage = clientRef ?: remoteNamedPlatformBitmap("$IMAGE_NAME_PREFIX${node.url}", image!!)
    Image(
        rcImage,
        modifier = modifier,
        contentDescription = node.modifier.imageDescription(node.alt),
        contentScale = node.contentScale?.toRc() ?: RcContentScale.Fit,
        alpha = imageAlpha(node.alpha),
    )
}

internal fun RcScope.renderIcon(env: RenderEnv, node: Component.Icon, slot: Slot) {
    val clientRef = env.clientImageRefs[node.url]
    val image = if (clientRef != null) null else env.image(node.url)
    val sizeDp = Dimension.Dp(node.size)
    val modifier = boxModel(env, node.modifier, slot, defaultWidth = sizeDp, defaultHeight = sizeDp)
    val rcImage = clientRef ?: image?.let { remoteNamedPlatformBitmap("$IMAGE_NAME_PREFIX${node.url}", it) }
    if (rcImage != null) {
        Image(
            rcImage,
            modifier = modifier,
            contentDescription = node.modifier.imageDescription(node.alt),
            contentScale = RcContentScale.Fit,
            alpha = imageAlpha(null),
        )
    } else {
        Text(node.alt.ifBlank { node.url }, modifier = modifier, color = env.theme.placeholder, fontSize = sp(12))
    }
}

/**
 * The alpha written for an image. RC `ImageLayout` draws an image with alpha exactly 1 using the
 * *current* paint, which is whatever an earlier canvas left (a custom component that last filled
 * `#00000000` made every later image invisible); any other alpha resets the paint first
 * (docs/remote-compose.md, "Behaviors that bit us" 22). [OPAQUE_IMAGE_ALPHA] still becomes 255
 * (`Utils.toARGB` rounds), so the image is fully opaque. Icons go through here too (`Icon` = alpha 1).
 */
internal fun imageAlpha(alpha: Float?): Float = minOf(alpha ?: 1f, OPAQUE_IMAGE_ALPHA)

internal const val OPAQUE_IMAGE_ALPHA = 0.999f
