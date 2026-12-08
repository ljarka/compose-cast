package io.composecast.server.admin

import io.composecast.protocol.ScreenDefinition
import io.composecast.protocol.ScreenJson
import io.composecast.server.store.ScreenStore
import io.composecast.server.store.SettingsStore
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.freemarker.respondTemplate
import io.ktor.server.plugins.origin
import io.ktor.server.request.host
import io.ktor.server.request.port
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingCall
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import java.net.URLEncoder

/** Runs a publish; its failure becomes a message for the editor (null = success). */
internal inline fun publishOrProblem(publish: () -> Unit): String? = try {
    publish()
    null
} catch (e: PublishException) {
    "Not published, nothing changed: ${e.message}"
}

/** [all] in the admin's saved order (ids, one per line); the rest (new screens) after, by id. */
internal fun ordered(all: List<ScreenStore.StoredScreen>, order: String?): List<ScreenStore.StoredScreen> {
    val position = order.orEmpty().lines().filter { it.isNotBlank() }.withIndex().associate { (i, id) -> id to i }
    return all.sortedWith(compareBy({ position[it.id] ?: Int.MAX_VALUE }, { it.id }))
}

/** `published` (no pending edit), `draft` (published + pending edit), `unpublished` (only a draft). */
internal fun screenStatus(screen: ScreenStore.StoredScreen) = when {
    screen.liveJson == null -> "unpublished"
    screen.draftJson != null -> "draft"
    else -> "published"
}

internal fun historyRows(screens: ScreenStore, id: String) = screens.history(id).map {
    mapOf(
        "revision" to it.id,
        *timeFields("publishedAt", it.publishedAt).toTypedArray(),
        "publishedBy" to it.publishedBy,
    )
}

/** The `{id}` path segment (not `parameters`, which also holds the query). */
internal val ApplicationCall.screenId: String get() = (this as RoutingCall).pathParameters["id"].orEmpty()
