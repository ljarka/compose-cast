package io.composecast.server.admin

import io.composecast.protocol.ScreenDefinition
import io.composecast.server.sdk.DataLoader
import io.composecast.server.sdk.ImageLoader
import io.composecast.server.sdk.RenderContext
import io.composecast.server.sdk.composeCast
import io.composecast.server.store.ScreenStore
import io.composecast.templates.AppTemplate
import io.composecast.templates.AppTemplates
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.header
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.util.AttributeKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.slf4j.LoggerFactory
import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.time.Duration
import java.util.Base64
import javax.imageio.ImageIO

internal fun templateImagePlaceholder(surfaceHex: String?, accentHex: String?): ByteArray {
    val w = 640
    val h = 400
    val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
    val g = img.createGraphics()
    try {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        val base = parseColorOr(surfaceHex, Color(0xEE, 0xF1, 0xF6))
        val accent = parseColorOr(accentHex, Color(0x64, 0x74, 0x8B))
        val topLeft = blend(base, accent, 0.14f)
        val bottomRight = blend(base, accent, 0.30f)
        g.paint = java.awt.GradientPaint(0f, 0f, topLeft, w.toFloat(), h.toFloat(), bottomRight)
        g.fillRect(0, 0, w, h)
        // Subtle soft ambient blobs in the background.
        g.color = Color(accent.red, accent.green, accent.blue, 26)
        g.fillOval(w - 260, -90, 340, 340)
        g.color = Color(accent.red, accent.green, accent.blue, 18)
        g.fillOval(-110, h - 220, 300, 300)
        // Crisp minimalist landscape/image glyph in the center.
        val cx = w / 2
        val cy = h / 2
        g.color = Color(accent.red, accent.green, accent.blue, 96)
        g.stroke = java.awt.BasicStroke(5f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND)
        g.drawRoundRect(cx - 56, cy - 42, 112, 84, 18, 18)
        g.fillOval(cx - 34, cy - 22, 16, 16)
        g.drawPolyline(
            intArrayOf(cx - 42, cx - 10, cx + 10, cx + 26, cx + 44),
            intArrayOf(cy + 26, cy - 2, cy + 14, cy + 2, cy + 26),
            5,
        )
    } finally {
        g.dispose()
    }
    return ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
}

private fun blend(a: Color, b: Color, ratio: Float): Color {
    val inv = 1f - ratio
    return Color(
        (a.red * inv + b.red * ratio).toInt().coerceIn(0, 255),
        (a.green * inv + b.green * ratio).toInt().coerceIn(0, 255),
        (a.blue * inv + b.blue * ratio).toInt().coerceIn(0, 255),
    )
}

private fun parseColorOr(hex: String?, fallback: Color): Color {
    val clean = hex?.trim()?.removePrefix("#") ?: return fallback
    val rgb = when (clean.length) {
        6 -> clean
        8 -> clean.substring(2)
        else -> return fallback
    }
    return rgb.toIntOrNull(16)?.let { Color(it) } ?: fallback
}

/** Width of the Screens list thumbnails in pixels (shown at 90 CSS px: sharp on 2x displays). */
internal const val THUMB_WIDTH = 180

/**
 * [png] scaled to [width] px (aspect kept), halving first so the small image stays smooth
 * (one bilinear step from 1078 px would skip pixels).
 */
internal fun thumbnail(png: ByteArray, width: Int): ByteArray {
    var image: BufferedImage = requireNotNull(ImageIO.read(ByteArrayInputStream(png))) { "not an image" }
    val height = (image.height.toLong() * width / image.width).toInt().coerceAtLeast(1)
    while (image.width / 2 >= width) image = scaled(image, image.width / 2, image.height / 2)
    image = scaled(image, width, height)
    return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
}

/**
 * A component's phone PNG cut to the component (the screen background below it removed, judged by
 * the bottom left pixel, plus a small margin), then scaled to [width] px: for the Components list.
 */
internal fun componentThumbnail(png: ByteArray, width: Int = COMPONENT_THUMB_WIDTH): ByteArray {
    val image = requireNotNull(ImageIO.read(ByteArrayInputStream(png))) { "not an image" }
    val background = image.getRGB(0, image.height - 1)
    var last = image.height - 1
    while (last > 0 && (0 until image.width).all { x -> image.getRGB(x, last) == background }) last--
    val height = (last + 1 + image.height / 100).coerceIn(1, image.height)
    val cut = image.getSubimage(0, 0, image.width, height)
    return thumbnail(ByteArrayOutputStream().also { ImageIO.write(cut, "png", it) }.toByteArray(), width)
}

/** Width of the Components list thumbnails in pixels (shown at 180 CSS px). */
internal const val COMPONENT_THUMB_WIDTH = 360

private fun scaled(source: BufferedImage, width: Int, height: Int): BufferedImage {
    val target = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
    val g = target.createGraphics()
    try {
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        g.drawImage(source, 0, 0, width, height, null)
    } finally {
        g.dispose()
    }
    return target
}

/** A phone-sized SVG with [title] and [detail]; text is XML-escaped and scripts are blocked (CSP). */
internal fun placeholderSvg(title: String, detail: String, dark: Boolean = false): String {
    val bg = if (dark) "#141218" else "#f4f4f6"
    val fg = if (dark) "#e6e0e9" else "#1d1d1f"
    val muted = if (dark) "#9a9aa2" else "#6b6b76"
    val font = """text-anchor="middle" font-family="system-ui, sans-serif""""
    val lines = detail.chunkedWords(34).take(8).mapIndexed { i, line ->
        """<text x="205" y="${470 + i * 26}" $font font-size="18" fill="$muted">${line.xml()}</text>"""
    }
    return """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 411 914" width="411" height="914">""" +
        """<rect width="411" height="914" fill="$bg"/>""" +
        """<text x="205" y="430" $font font-size="22" font-weight="600" fill="$fg">${title.xml()}</text>""" +
        lines.joinToString("") + "</svg>"
}

private fun String.xml() = replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

/** Greedy word wrap to lines of at most [width] characters (long words are cut). */
private fun String.chunkedWords(width: Int): List<String> {
    val lines = mutableListOf<String>()
    var line = ""
    for (word in split(Regex("\\s+")).filter { it.isNotEmpty() }.flatMap { it.chunked(width) }) {
        line = when {
            line.isEmpty() -> word
            line.length + 1 + word.length <= width -> "$line $word"
            else -> {
                lines += line
                word
            }
        }
    }
    if (line.isNotEmpty()) lines += line
    return lines
}
