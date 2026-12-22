package io.composecast.shell

import io.composecast.protocol.Headers
import io.composecast.protocol.PublicApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder

/** Preview-only server & app switching controls (null in branded apps; T-093, ADR 0062). */
internal data class PreviewAppControls(
    val serverRootUrl: String,
    val appSlug: String?,
    val apps: List<PublicApp>,
    val onSelectApp: (String) -> Unit,
    val onAppCreated: (slug: String, apps: List<PublicApp>) -> Unit = { _, _ -> },
    val onChangeServer: () -> Unit,
    /** The app shown now, when the server said so (`/updates`). */
    val shownApp: String? = null,
) {
    /** The app the chat edits: behind a live link the app it shows, never the link itself. */
    val editedApp: String?
        get() = shownApp ?: apps.firstOrNull { it.slug == appSlug }?.aliasOf ?: appSlug
}

/** The server is locked and the password is missing or wrong (T-101, ADR 0069). */
internal class ServerPasswordRequiredException : Exception("Server password required")

/**
 * Fetches `GET <rootUrl>/apps` for the Preview app; returns null on 404 (older server) or failure.
 * Throws [ServerPasswordRequiredException] on 401.
 */
internal fun interface AppsProbe {
    suspend fun fetch(rootUrl: String): List<PublicApp>?
}

/**
 * The Preview app's resolved connection to a server (T-093, ADR 0062):
 * [serverRootUrl] is the server root (shared auth/session for `app-authoring` and `/apps`),
 * [appSlug] is the active app (null on an older single-app server without `/apps`), and
 * [clientUrl] is what `ComposeCastClient` connects to (`$serverRootUrl/$appSlug` or `$serverRootUrl`).
 * [verified] = `GET /apps` answered; false = an older server or one not reachable right now, so
 * the host retries in the background (an unreachable server can still answer later).
 */
internal data class ResolvedConnection(
    val serverRootUrl: String,
    val appSlug: String?,
    val apps: List<PublicApp>,
    val emptyServer: Boolean = false,
    val verified: Boolean = true,
) {
    val clientUrl: String
        get() = if (appSlug != null) "${serverRootUrl.trimEnd('/')}/$appSlug" else serverRootUrl.trimEnd('/')
}

/**
 * Splits a linked or typed Preview URL into `(serverRootUrl, appSlug)` by probing `GET /apps`
 * (T-093, ADR 0062). Branded apps never call this: they connect directly to their fixed URL.
 */
internal object PreviewAppResolver {
    suspend fun resolve(
        url: String,
        rememberedSlug: (serverRootUrl: String) -> String?,
        probe: AppsProbe = HttpAppsProbe(),
    ): ResolvedConnection {
        val clean = url.trimEnd('/')
        // 1. Try the given URL as the server root.
        probe.fetch(clean)?.let { apps ->
            if (apps.isEmpty()) {
                return ResolvedConnection(clean, appSlug = null, apps = emptyList(), emptyServer = true)
            }
            val chosen = pickApp(apps, rememberedSlug(clean))
            return ResolvedConnection(clean, appSlug = chosen, apps = apps)
        }
        // 2. If the URL has a path segment (e.g. https://host/allegro), try its parent as server root.
        splitLastSegment(clean)?.let { (parent, slug) ->
            probe.fetch(parent)?.let { apps ->
                when {
                    apps.any { it.slug == slug } -> return ResolvedConnection(parent, appSlug = slug, apps = apps)
                    // The linked app is gone (deleted): the server's remembered or default app instead.
                    apps.isNotEmpty() -> return ResolvedConnection(parent, pickApp(apps, rememberedSlug(parent)), apps)
                }
            }
        }
        // 3. Older server without /apps, or not reachable right now: the URL as-is, or the app last
        // chosen on this server (only remembered for servers with /apps), never silently the default.
        return ResolvedConnection(clean, appSlug = rememberedSlug(clean), apps = emptyList(), verified = false)
    }

    internal fun pickApp(apps: List<PublicApp>, remembered: String?): String = when {
        apps.size == 1 -> apps.single().slug
        remembered != null && apps.any { it.slug == remembered } -> remembered
        else -> apps.firstOrNull { it.default }?.slug ?: apps.first().slug
    }

    internal fun splitLastSegment(url: String): Pair<String, String>? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        val path = uri.rawPath.orEmpty().trimEnd('/')
        val slash = path.lastIndexOf('/')
        if (slash < 0) return null
        val segment = path.substring(slash + 1)
        if (segment.isEmpty()) return null
        val parentPath = path.substring(0, slash)
        val authority = uri.rawAuthority ?: return null
        val parent = "${uri.scheme}://$authority$parentPath"
        return parent to segment
    }
}

/** Default [AppsProbe] backed by [HttpURLConnection] (no extra dependency in `app-shell`). */
internal class HttpAppsProbe(private val password: String? = null) : AppsProbe {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun fetch(rootUrl: String): List<PublicApp>? = withContext(Dispatchers.IO) {
        val result = runCatching {
            val conn = (URI("${rootUrl.trimEnd('/')}/apps").toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("Accept", "application/json")
                passwordHeaders(password).forEach { (name, value) -> setRequestProperty(name, value) }
            }
            try {
                if (conn.responseCode == HttpURLConnection.HTTP_UNAUTHORIZED) throw ServerPasswordRequiredException()
                if (conn.responseCode != HttpURLConnection.HTTP_OK) return@runCatching null
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                json.decodeFromString(ListSerializer(PublicApp.serializer()), body)
            } finally {
                conn.disconnect()
            }
        }
        result.exceptionOrNull()?.let { if (it is ServerPasswordRequiredException) throw it }
        result.getOrNull()
    }

    private companion object {
        const val TIMEOUT_MS = 10_000
    }
}

/** The header that opens a locked server; none without a password. */
internal fun passwordHeaders(password: String?): Map<String, String> =
    if (password == null) emptyMap() else mapOf(Headers.PASSWORD to URLEncoder.encode(password, "UTF-8"))
