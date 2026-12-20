package io.composecast.authoring

import io.composecast.protocol.Headers
import io.composecast.protocol.PublicApp
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.content.TextContent
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.io.Closeable
import java.util.Base64

@Serializable
internal data class AppAccess(
    val slug: String,
    val name: String,
    val default: Boolean = false,
    val role: String = "viewer",
    val canEdit: Boolean = false,
)

/** A successful sign-in (T-079, multi-app T-092): the bearer token for `/admin/api/mobile`. */
@Serializable
internal data class LoginResult(
    val token: String,
    val email: String,
    val role: String,
    val expiresAt: String,
    val apps: List<AppAccess> = emptyList(),
)

@Serializable
internal data class AppTemplateEntry(val id: String, val name: String)

@Serializable
internal data class MeResponse(
    val email: String,
    val role: String,
    val apps: List<AppAccess> = emptyList(),
    val templates: List<AppTemplateEntry> = emptyList(),
)

@Serializable
internal data class CreatedAppResponse(
    val slug: String,
    val name: String,
    val default: Boolean = false,
    val url: String = "",
    val apps: List<PublicApp> = emptyList(),
)

@Serializable
internal data class ScreenEntry(
    val id: String,
    val title: String,
    val status: String,
    val home: Boolean = false,
    val isNew: Boolean = false,
)

@Serializable
internal data class ScreensResponse(
    val screens: List<ScreenEntry>,
    val appSlug: String? = null,
    val appName: String? = null,
    val role: String? = null,
    val canEdit: Boolean = true,
)

/** One message of the conversation; [a2ui] = the A2UI v0.9 messages of its controls (agent turns). */
@Serializable
internal data class Turn(
    val id: Int,
    val role: String,
    val text: String,
    val problems: List<String> = emptyList(),
    val undone: Boolean = false,
    val createdAt: String = "",
    /** The turn saved a screen: [AuthoringApi.document] plays it (the A2UI `ScreenPreview`). */
    val hasPreview: Boolean = false,
    /** T-083: the user sent an inspiration image with this message: [AuthoringApi.image]. */
    val hasImage: Boolean = false,
    val a2ui: List<JsonObject> = emptyList(),
)

/** The whole conversation about one screen, as every chat endpoint answers it (`docs/mobile-api.md`). */
@Serializable
internal data class ChatState(
    val screenId: String,
    val title: String,
    val status: String,
    val previewId: String? = null,
    val previewError: String? = null,
    val turns: List<Turn> = emptyList(),
)

/**
 * The brand's colors (owner 2026-12-18), light and dark: `#RRGGBB` or `#AARRGGBB`; the optional ones
 * null = the default. Field names as `BrandConfig` and `docs/mobile-api.md`.
 */
@Serializable
internal data class BrandColors(
    val primaryColor: String = "",
    val secondaryColor: String = "",
    val backgroundColor: String = "",
    val surfaceColor: String? = null,
    val textColor: String? = null,
    val outlineColor: String? = null,
    val darkPrimaryColor: String? = null,
    val darkSecondaryColor: String? = null,
    val darkBackgroundColor: String? = null,
    val darkSurfaceColor: String? = null,
    val darkTextColor: String? = null,
    val darkOutlineColor: String? = null,
)

/** What screens are drawn with, by light field name (`primaryColor`…): the defaults fill unset colors. */
@Serializable
internal data class EffectiveColors(
    val light: Map<String, String> = emptyMap(),
    val dark: Map<String, String> = emptyMap(),
)

@Serializable
internal data class BrandState(
    val colors: BrandColors,
    val effective: EffectiveColors = EffectiveColors(),
    /** Only admins change the brand; editors see it. */
    val canEdit: Boolean = false,
)

@Serializable
private data class ErrorBody(val error: String = "", val code: String = "")

/** A refused or failed call: [code] as the server names it (`docs/mobile-api.md`), `network` when unreachable. */
internal class AuthoringException(val status: Int, val code: String, message: String, cause: Throwable? = null) :
    Exception(message, cause) {
    val signedOut: Boolean get() = status == UNAUTHORIZED && code == "unauthorized"

    companion object {
        const val UNAUTHORIZED = 401
    }
}

/**
 * The phone authoring API of one server (T-079): JSON over Ktor, `Authorization: Bearer [token]`.
 * No content negotiation plugin: kotlinx-serialization by hand keeps the dependencies small.
 */
internal class AuthoringApi(serverRootUrl: String, engine: HttpClientEngine? = null, val appSlug: String? = null) :
    Closeable {
    private val base = serverRootUrl.trimEnd('/') + "/admin/api/mobile"
    private val appPrefix = appSlug?.takeIf { it.isNotBlank() }?.let { "/apps/$it" }.orEmpty()
    private val http = if (engine != null) HttpClient(engine) { timeouts() } else HttpClient(OkHttp) { timeouts() }

    /** Set after [login] (or from the token store); sent with every call. */
    @Volatile
    var token: String? = null

    suspend fun login(email: String, password: String): LoginResult = call(
        HttpMethod.Post,
        "/login",
        LoginResult.serializer(),
        buildJsonObject {
            put("email", email)
            put("password", password)
        },
    ).also { token = it.token }

    /** Revokes the token on the server; a failure is ignored (the phone forgets it anyway). */
    suspend fun logout() {
        runCatching { call(HttpMethod.Post, "/logout", Unit.serializer(), expectBody = false) }
        token = null
    }

    suspend fun screensResponse(): ScreensResponse =
        call(HttpMethod.Get, "$appPrefix/screens", ScreensResponse.serializer())

    suspend fun createScreen(id: String, title: String): ScreenEntry = call(
        HttpMethod.Post,
        "$appPrefix/screens",
        ScreenEntry.serializer(),
        buildJsonObject {
            put("id", id)
            put("title", title)
        },
    )

    suspend fun chat(screenId: String): ChatState =
        call(HttpMethod.Get, "$appPrefix/screens/$screenId/chat", ChatState.serializer())

    /** One message, with an optional inspiration [image] (T-083). */
    suspend fun send(screenId: String, message: String, image: ChatImage? = null): ChatState = call(
        HttpMethod.Post,
        "$appPrefix/screens/$screenId/chat",
        ChatState.serializer(),
        buildJsonObject {
            put("message", message)
            if (image != null) {
                put("imageBase64", Base64.getEncoder().encodeToString(image.bytes))
                put("imageMime", image.mime)
            }
        },
    )

    suspend fun undo(screenId: String): ChatState =
        call(HttpMethod.Post, "$appPrefix/screens/$screenId/undo", ChatState.serializer())

    suspend fun publish(screenId: String): ChatState =
        call(HttpMethod.Post, "$appPrefix/screens/$screenId/publish", ChatState.serializer())

    /** T-080: approves (Remember) or dismisses a lesson of this chat. */
    suspend fun lesson(screenId: String, lessonId: Int, approve: Boolean): ChatState = call(
        HttpMethod.Post,
        "$appPrefix/screens/$screenId/lessons/$lessonId/${if (approve) "approve" else "dismiss"}",
        ChatState.serializer(),
    )

    suspend fun brand(): BrandState = call(HttpMethod.Get, "$appPrefix/brand", BrandState.serializer())

    /** Saves the colors; the server rebuilds every screen with them. */
    suspend fun saveBrand(colors: BrandColors): BrandState = call(
        HttpMethod.Put,
        "$appPrefix/brand",
        BrandState.serializer(),
        ApiJson.encodeToJsonElement(BrandColors.serializer(), colors).jsonObject,
    )

    suspend fun setHome(screenId: String): List<ScreenEntry> =
        call(HttpMethod.Post, "$appPrefix/screens/$screenId/home", ScreensResponse.serializer()).screens

    suspend fun deleteScreen(screenId: String): List<ScreenEntry> =
        call(HttpMethod.Delete, "$appPrefix/screens/$screenId", ScreensResponse.serializer()).screens

    /** The Remote Compose document of the screen as turn [turnId] saved it (its preview in the chat). */
    suspend fun document(screenId: String, turnId: Int): ByteArray {
        val response = send(
            HttpMethod.Get,
            "$appPrefix/screens/$screenId/turns/$turnId/document",
            body = null,
            extraHeaders = mapOf(Headers.CLIENT_IMAGES to "1"),
        )
        return response.readRawBytes()
    }

    /** T-083: the inspiration image the user sent with turn [turnId]. */
    suspend fun image(screenId: String, turnId: Int): ByteArray =
        send(HttpMethod.Get, "$appPrefix/screens/$screenId/turns/$turnId/image", body = null).readRawBytes()

    override fun close() = http.close()

    internal suspend fun <T> call(
        method: HttpMethod,
        path: String,
        serializer: KSerializer<T>,
        body: JsonObject? = null,
        expectBody: Boolean = true,
    ): T {
        val response = send(method, path, body)
        val text = response.bodyAsText()
        @Suppress("UNCHECKED_CAST")
        if (!expectBody) return Unit as T
        return try {
            ApiJson.decodeFromString(serializer, text)
        } catch (e: Exception) {
            throw AuthoringException(response.status.value, "bad_response", "Unexpected answer from the server.", e)
        }
    }

    /** One request; a failure status or an unreachable server becomes an [AuthoringException]. */
    private suspend fun send(
        method: HttpMethod,
        path: String,
        body: JsonObject?,
        extraHeaders: Map<String, String> = emptyMap(),
    ): HttpResponse {
        val response = try {
            http.request(base + path) {
                this.method = method
                token?.let { header(HttpHeaders.Authorization, "Bearer $it") }
                extraHeaders.forEach { (name, value) -> header(name, value) }
                body?.let { setBody(TextContent(it.toString(), ContentType.Application.Json)) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw AuthoringException(0, "network", "Cannot reach the server: ${e.message ?: e::class.simpleName}", e)
        }
        if (!response.status.isSuccess()) {
            val text = response.bodyAsText()
            val error = runCatching { ApiJson.decodeFromString(ErrorBody.serializer(), text) }.getOrNull()
            throw AuthoringException(
                response.status.value,
                error?.code?.ifEmpty { null } ?: "http_${response.status.value}",
                error?.error?.ifEmpty { null } ?: "The server answered ${response.status.value}.",
            )
        }
        return response
    }

    private fun io.ktor.client.HttpClientConfig<*>.timeouts() {
        install(HttpTimeout) {
            // One AI turn can take a while (a local Ollama model, image generation).
            // Set socketTimeoutMillis too: OkHttp's default read timeout is 10 s otherwise.
            requestTimeoutMillis = AI_TIMEOUT_MS
            socketTimeoutMillis = AI_TIMEOUT_MS
            connectTimeoutMillis = CONNECT_TIMEOUT_MS
        }
    }

    private companion object {
        const val AI_TIMEOUT_MS = 180_000L
        const val CONNECT_TIMEOUT_MS = 15_000L
        val ApiJson = Json { ignoreUnknownKeys = true }
    }
}
