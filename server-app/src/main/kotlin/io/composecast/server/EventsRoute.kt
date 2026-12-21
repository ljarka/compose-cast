package io.composecast.server

import io.composecast.protocol.Action
import io.composecast.protocol.AppEvent
import io.composecast.protocol.AppEventReply
import io.composecast.protocol.ErrorResponse
import io.composecast.server.sdk.HttpWebhook
import io.composecast.server.sdk.Webhook
import io.composecast.server.store.SettingsStore
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.respond
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.io.readByteArray
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.slf4j.LoggerFactory
import java.util.concurrent.Semaphore

/** Where an app's events go: [url] with [headers] (secrets already substituted). */
class EventTarget(val url: String, val headers: Map<String, String> = emptyMap()) {
    companion object {
        private val SECRET = Regex("""\{\{\s*secret\.([A-Z0-9_]+)\s*\}\}""")

        /** The webhook set in the app's Settings, or null when there is none. */
        fun of(settings: SettingsStore, env: (String) -> String? = System::getenv): EventTarget? {
            val url = settings[SettingsStore.EVENT_WEBHOOK_URL]?.takeIf { it.isNotBlank() } ?: return null
            val header = settings[SettingsStore.EVENT_WEBHOOK_HEADER].orEmpty()
            val name = header.substringBefore(':').trim()
            val value = SECRET.replace(header.substringAfter(':', "").trim()) { match ->
                Regex.escapeReplacement(env("COMPOSECAST_SECRET_${match.groupValues[1]}").orEmpty())
            }
            return EventTarget(url, if (name.isEmpty()) emptyMap() else mapOf(name to value))
        }
    }
}

/**
 * Forwards app events to webhooks (T-099, ADR 0067). Limits: [PER_CLIENT] events a second (with
 * bursts) from one installation, [MAX_IN_FLIGHT] requests to webhooks at once on the whole server.
 */
class EventForwarder(
    private val webhook: Webhook = HttpWebhook(),
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    private class Bucket(var tokens: Double, var at: Long)

    private val buckets = object : LinkedHashMap<String, Bucket>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bucket>) = size > MAX_CLIENTS
    }
    private val inFlight = Semaphore(MAX_IN_FLIGHT)

    private fun allowed(client: String): Boolean = synchronized(buckets) {
        val now = nowMs()
        val bucket = buckets.getOrPut(client) { Bucket(BURST, now) }
        bucket.tokens = minOf(BURST, bucket.tokens + (now - bucket.at) / 1000.0 * PER_CLIENT)
        bucket.at = now
        if (bucket.tokens < 1) return false
        bucket.tokens--
        true
    }

    /** Reads the event from [call], posts it for app [slug] and answers. */
    internal suspend fun handle(call: ApplicationCall, slug: String, target: EventTarget?) {
        if (target == null) {
            return call.respond(HttpStatusCode.NotFound, ErrorResponse("no_webhook", "This app has no event webhook"))
        }
        val body = call.receiveChannel().readRemaining(AppEvent.MAX_BYTES + 1L).readByteArray()
        if (body.size > AppEvent.MAX_BYTES) {
            return call.respond(HttpStatusCode.PayloadTooLarge, ErrorResponse("too_large", "The event is over 8 KB"))
        }
        val event = runCatching { json.decodeFromString(AppEvent.serializer(), body.decodeToString()) }.getOrNull()
        val problem = if (event == null) "not an event" else event.problem()
        if (event == null || problem != null) {
            return call.respond(HttpStatusCode.BadRequest, ErrorResponse("invalid_event", problem.orEmpty()))
        }
        if (!allowed("$slug/${event.clientId.orEmpty()}") || !inFlight.tryAcquire()) {
            return call.respond(HttpStatusCode.TooManyRequests, ErrorResponse("too_many", "Too many events"))
        }
        val reply = try {
            withContext(Dispatchers.IO) { webhook.post(target.url, target.headers, payload(slug, event)) }
        } catch (e: Exception) {
            log.warn("Event '{}' of '{}' not delivered: {}", event.name, slug, e.message ?: e::class.simpleName)
            return call.respond(
                HttpStatusCode.BadGateway,
                ErrorResponse("webhook_failed", "The event was not delivered"),
            )
        } finally {
            inFlight.release()
        }
        call.respond(AppEventReply(replyAction(reply)))
    }

    private fun payload(slug: String, event: AppEvent): String {
        val fields = json.encodeToJsonElement(AppEvent.serializer(), event).jsonObject
        return JsonObject(mapOf("app" to JsonPrimitive(slug)) + fields).toString()
    }

    /** The webhook's `action`, or null for an empty, unreadable or not allowed one. */
    private fun replyAction(body: String): Action? {
        if (body.isBlank()) return null
        val action = runCatching { json.decodeFromString(AppEventReply.serializer(), body) }
            .onFailure { log.warn("Ignoring a webhook reply that is not {\"action\": …}") }
            .getOrNull()?.action
        return action?.takeIf { it is Action.Navigate || it is Action.Reload || it is Action.OpenUrl }
    }

    companion object {
        private val log = LoggerFactory.getLogger(EventForwarder::class.java)
        private val json = Json { ignoreUnknownKeys = true }
        const val PER_CLIENT = 10.0
        const val BURST = 30.0
        const val MAX_IN_FLIGHT = 64
        private const val MAX_CLIENTS = 10_000
    }
}
