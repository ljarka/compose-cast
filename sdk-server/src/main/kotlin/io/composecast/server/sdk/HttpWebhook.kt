package io.composecast.server.sdk

import java.net.InetAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * Posts JSON to a team's own backend (T-099, ADR 0067) and returns the response body. Throws on any
 * failure; the message must not contain the URL or headers (they may carry secrets).
 */
public fun interface Webhook {
    public fun post(url: String, headers: Map<String, String>, json: String): String
}

/**
 * Default [Webhook]: 2xx only, at most [MAX_BYTES] of response. Like [HttpDataLoader] it refuses
 * loopback and private hosts unless [allowPrivateHosts]; redirects are not followed.
 */
public class HttpWebhook internal constructor(
    private val allowPrivateHosts: Boolean,
    private val resolve: (String) -> List<InetAddress>,
) : Webhook {
    public constructor(allowPrivateHosts: Boolean = false) :
        this(allowPrivateHosts, { host -> InetAddress.getAllByName(host).toList() })

    override fun post(url: String, headers: Map<String, String>, json: String): String {
        val uri = URI.create(url)
        checkTargetHost(uri, "webhook", allowPrivateHosts, resolve) { !HttpImageLoader.isPrivateAddress(it) }
        val builder = HttpRequest.newBuilder(uri)
            .timeout(TIMEOUT)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(json))
        headers.forEach { (name, value) -> builder.header(name, value) }
        val response = client.send(builder.build(), HttpResponse.BodyHandlers.ofInputStream())
        response.body().use { body ->
            check(response.statusCode() in 200..299) { "HTTP ${response.statusCode()}" }
            val bytes = body.readNBytes(MAX_BYTES + 1)
            check(bytes.size <= MAX_BYTES) { "response larger than ${MAX_BYTES / 1024} KB" }
            return String(bytes, Charsets.UTF_8)
        }
    }

    public companion object {
        public const val MAX_BYTES: Int = 64 * 1024
        private val TIMEOUT = Duration.ofSeconds(5)
        private val client: HttpClient = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(TIMEOUT)
            .build()
    }
}

/** Refuses a non-http(s) [uri] and, unless [allowPrivateHosts], loopback/private/link-local hosts (T-026). */
internal fun checkTargetHost(
    uri: URI,
    what: String,
    allowPrivateHosts: Boolean,
    resolve: (String) -> List<InetAddress>,
    isAllowed: (InetAddress) -> Boolean,
) {
    require(uri.scheme == "http" || uri.scheme == "https") { "only http/https $what URLs are allowed" }
    val host = requireNotNull(uri.host) { "$what URL has no host" }
    if (allowPrivateHosts) return
    require(resolve(host.removeSurrounding("[", "]")).all(isAllowed)) { "private or local $what host is not allowed" }
}
