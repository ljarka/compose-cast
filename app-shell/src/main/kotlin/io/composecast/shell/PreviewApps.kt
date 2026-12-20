package io.composecast.shell

import io.composecast.protocol.PublicApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.URI

/** Preview-only server & app switching controls (null in branded apps; T-093, ADR 0062). */
internal data class PreviewAppControls(
    val serverRootUrl: String,
    val appSlug: String?,
    val apps: List<PublicApp>,
    val onSelectApp: (String) -> Unit,
    val onChangeServer: () -> Unit,
)

/** Fetches `GET <rootUrl>/apps` for the Preview app; returns null on 404 (older server) or failure. */
internal fun interface AppsProbe {
    suspend fun fetch(rootUrl: String): List<PublicApp>?
}

/**
 * The Preview app's resolved connection to a server (T-093, ADR 0062):
 * [serverRootUrl] is the server root (shared auth/session for `app-authoring` and `/apps`),
 * [appSlug] is the active app (null on an older single-app server without `/apps`), and
 * [clientUrl] is what `ComposeCastClient` connects to (`$serverRootUrl/$appSlug` or `$serverRootUrl`).
 */
internal data class ResolvedConnection(
    val serverRootUrl: String,
    val appSlug: String?,
    val apps: List<PublicApp>,
    val emptyServer: Boolean = false,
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
        probe: AppsProbe = HttpAppsProbe,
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
                if (apps.any { it.slug == slug }) {
                    return ResolvedConnection(parent, appSlug = slug, apps = apps)
                }
            }
        }
        // 3. Older server without /apps (or temporarily unreachable): use the URL as-is.
        return ResolvedConnection(clean, appSlug = null, apps = emptyList())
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
internal object HttpAppsProbe : AppsProbe {
    private const val TIMEOUT_MS = 10_000
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun fetch(rootUrl: String): List<PublicApp>? = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URI("${rootUrl.trimEnd('/')}/apps").toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("Accept", "application/json")
            }
            try {
                if (conn.responseCode != HttpURLConnection.HTTP_OK) return@runCatching null
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                json.decodeFromString(ListSerializer(PublicApp.serializer()), body)
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }
}
