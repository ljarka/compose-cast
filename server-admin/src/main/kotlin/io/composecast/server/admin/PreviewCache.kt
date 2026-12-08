package io.composecast.server.admin

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.util.AttributeKey
import java.security.MessageDigest

/**
 * ETag of a preview image: the compiled document (screen, data, brand, custom components), the theme
 * and the image [variant]. The same tag means the same pixels, so a list page reloaded without a
 * change gets 304s and never asks the renderer (owner 2026-12-08).
 */
internal fun previewEtag(document: ByteArray, dark: Boolean, variant: String): String {
    val digest = MessageDigest.getInstance("SHA-256")
    digest.update(document)
    digest.update("|${if (dark) "dark" else "light"}|$variant".toByteArray())
    return "\"" + digest.digest().take(16).joinToString("") { "%02x".format(it) } + "\""
}

private val PreviewEtagKey = AttributeKey<String>("composecast.previewEtag")

/**
 * Answers 304 when the browser already holds the image tagged [etag] (true = answered, stop);
 * otherwise remembers the tag for [respondPreviewPng]. An error placeholder never gets the tag, so
 * the browser never keeps an error.
 */
internal suspend fun ApplicationCall.notModified(etag: String): Boolean {
    val known = request.headers[HttpHeaders.IfNoneMatch]?.split(',')?.map { it.trim() }.orEmpty()
    if (etag !in known) {
        attributes.put(PreviewEtagKey, etag)
        return false
    }
    previewCacheHeaders(etag)
    respond(HttpStatusCode.NotModified)
    return true
}

/** Sends a rendered preview with its ETag (when [notModified] gave one): the browser keeps it and revalidates. */
internal suspend fun ApplicationCall.respondPreviewPng(png: ByteArray) {
    attributes.getOrNull(PreviewEtagKey)?.let { previewCacheHeaders(it) }
    respondBytes(png, ContentType.Image.PNG)
}

private fun ApplicationCall.previewCacheHeaders(etag: String) {
    response.header(HttpHeaders.ETag, etag)
    response.header(HttpHeaders.CacheControl, "private, no-cache")
}
