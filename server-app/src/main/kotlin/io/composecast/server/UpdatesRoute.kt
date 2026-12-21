package io.composecast.server

import io.ktor.server.application.ApplicationCall
import io.ktor.server.routing.Route
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.consumeEach
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch

/**
 * `ws(s)://…[/{slug}]/updates` (T-097, ADR 0065): what the address shows, as `AppUpdate` JSON text,
 * once after connecting and again after every publish or live link change. An address that serves
 * nothing (any more) closes the socket with `CANNOT_ACCEPT`. Clients send nothing.
 */
internal fun Route.appUpdates(screens: LiveScreens, resolveName: (ApplicationCall) -> String?) {
    webSocket("/updates") {
        // Per connection: the root follows the default app.
        val updates = screens.changes
            .map { resolveName(call)?.let(screens::update) }
            .distinctUntilChanged()
            .flowOn(Dispatchers.IO)
        coroutineScope {
            val sender = launch {
                updates.takeWhile { it != null }.collect { send(Frame.Text(it!!.encode())) }
                close(CloseReason(CloseReason.Codes.CANNOT_ACCEPT, "unknown app"))
            }
            // Ends when the client leaves; its frames are ignored.
            incoming.consumeEach { }
            sender.cancel()
        }
    }
}
