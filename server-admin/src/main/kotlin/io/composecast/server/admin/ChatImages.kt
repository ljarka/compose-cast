package io.composecast.server.admin

import io.composecast.server.store.ScreenChatStore
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respondBytes
import java.util.Base64

// T-083: inspiration images in the phone chat (ADR 0052). The phone sends a photo with a message;
// the server keeps it with that message, shows it back in the conversation and sends it to the model.

/** What the model reads when the user sent only an image. */
internal const val IMAGE_ONLY_MESSAGE = "Design this screen inspired by the attached image."

/** What an older image's message says instead of the image: only the newest image goes to the model. */
internal const val EARLIER_IMAGE_NOTE = "[The user attached an inspiration image to this message earlier.]"

/** Why an image was refused, for the `invalid_image` error. */
internal const val INVALID_IMAGE = "The image must be a PNG, JPEG or WebP of at most 5 MB."

/**
 * The image of a chat request: null when none was sent; [Result.failure] when it is not base64 of a
 * PNG, JPEG or WebP of at most 5 MB whose bytes match [mime] (the server serves them back as that type).
 */
internal fun chatImage(base64: String?, mime: String?): Result<ScreenChatStore.Image>? {
    if (base64.isNullOrBlank()) return null
    val type = mime?.trim()?.lowercase()
    val bytes = if (base64.length <= ComponentAiClient.MAX_IMAGE_BASE64_CHARS) {
        runCatching { Base64.getMimeDecoder().decode(base64) }.getOrNull()
    } else {
        null
    }
    return if (type != null && bytes != null && sniffedType(bytes) == type) {
        Result.success(ScreenChatStore.Image(type, bytes))
    } else {
        Result.failure(IllegalArgumentException(INVALID_IMAGE))
    }
}

@Suppress("MagicNumber") // file signatures
private fun sniffedType(bytes: ByteArray): String? {
    fun at(offset: Int, vararg expected: Int) =
        bytes.size >= offset + expected.size && expected.indices.all { bytes[offset + it] == expected[it].toByte() }
    return when {
        at(0, 0x89, 0x50, 0x4E, 0x47) -> "image/png"
        at(0, 0xFF, 0xD8, 0xFF) -> "image/jpeg"
        at(0, 0x52, 0x49, 0x46, 0x46) && at(8, 0x57, 0x45, 0x42, 0x50) -> "image/webp"
        else -> null
    }
}

internal fun ScreenChatStore.Image.base64(): String = Base64.getEncoder().encodeToString(bytes)

/** `GET …/turns/{turn}/image`: the inspiration image the user sent with turn `{turn}`. */
internal suspend fun ApplicationCall.turnImage(deps: MobileAppApi) {
    val turnId = (this as io.ktor.server.routing.RoutingCall).pathParameters["turn"]?.toIntOrNull()
    val image = turnId?.let { deps.chat.image(screenId, adminUser.id, it) }
        ?: return error(HttpStatusCode.NotFound, "not_found", "This message has no image.")
    respondBytes(image.bytes, ContentType.parse(image.mime))
}
