package io.composecast.authoring

import androidx.a2ui.compose.runtime.A2uiComponentProperties
import androidx.a2ui.compose.runtime.A2uiComponentScope
import androidx.a2ui.compose.runtime.A2uiMessageParser
import androidx.a2ui.compose.runtime.A2uiMessageProcessor
import androidx.a2ui.compose.runtime.A2uiProperty
import androidx.a2ui.compose.ui.A2uiCatalog
import androidx.a2ui.compose.ui.A2uiComponent
import androidx.a2ui.compose.ui.catalog.A2uiBasicCatalogV1
import androidx.a2ui.model.processor.A2uiSurfaceModel
import androidx.a2ui.model.processor.processInput
import androidx.a2ui.model.protocol.A2uiClientEventMessage
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.a2ui.catalog.MaterialA2uiBasicCatalogV1Defaults
import androidx.compose.material3.a2ui.catalog.materialA2uiBasicCatalogV1
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** The compose-cast chat catalog's id; the server's `ChatA2ui.CHAT_CATALOG` (`docs/mobile-api.md`). */
internal const val CHAT_CATALOG = "urn:composecast:a2ui:chat:v1"

/**
 * `ScreenPreview` (T-079): where an agent turn's screen goes. A2UI only places it; the screen itself is
 * the turn's Remote Compose document, played natively by [render] (never a picture, never A2UI).
 */
private class ScreenPreviewComponent(private val render: State<@Composable (turnId: Int, Modifier) -> Unit>) :
    A2uiComponent {
    override val name = "ScreenPreview"
    override val description = "The screen as this turn saved it, played as a Remote Compose document."
    override val properties = listOf(TURN)

    @Composable
    override fun A2uiComponentScope.Content(properties: A2uiComponentProperties, modifier: Modifier) {
        val turn = properties[TURN]?.toIntOrNull() ?: return
        render.value(turn, modifier)
    }

    companion object {
        val TURN = A2uiProperty.string("turn", required = true, description = "The chat turn's id")
    }
}

/**
 * The chat catalog: the Material basic catalog (Text, Row, Column, Card, Button, …) plus
 * `ScreenPreview`. Media components render nothing: the server never sends them.
 */
@Composable
private fun rememberChatCatalog(renderPreview: @Composable (turnId: Int, Modifier) -> Unit): A2uiCatalog {
    val context = LocalContext.current
    val render = rememberUpdatedState(renderPreview)
    return remember {
        val basic = materialA2uiBasicCatalogV1(
            image = MaterialA2uiBasicCatalogV1Defaults.image { _, _, _, modifier, _ -> Box(modifier) },
            video = MaterialA2uiBasicCatalogV1Defaults.video { _, modifier, _ -> Box(modifier) },
            audioPlayer = MaterialA2uiBasicCatalogV1Defaults.audioPlayer { _, _, modifier, _ -> Box(modifier) },
            functions = A2uiBasicCatalogV1.Functions(context),
        )
        A2uiCatalog(
            catalogId = CHAT_CATALOG,
            components = basic.components + ScreenPreviewComponent(render),
            functions = basic.functions,
            themeSchema = basic.themeSchema,
        )
    }
}

/**
 * The A2UI surfaces of a conversation's agent turns (T-079, ADR 0047/0048), by surface id (`turn-<id>`).
 *
 * One long-lived [A2uiMessageProcessor] per open screen: new turns receive `createSurface` (+ optional
 * `updateDataModel`) + `updateComponents`; turns whose controls changed (e.g. suggestions or
 * Undo/Publish removed after the next turn) receive only `updateComponents` so existing surfaces
 * update in place without tearing down `ScreenPreview`. Facts: `docs/a2ui.md`.
 */
@Composable
internal fun rememberChatSurfaces(
    state: ChatState,
    onEvent: (ChatEvent) -> Unit,
    renderPreview: @Composable (turnId: Int, Modifier) -> Unit,
): Map<String, A2uiSurfaceModel> {
    val catalog = rememberChatCatalog(renderPreview)
    val processor = remember(state.screenId) { A2uiMessageProcessor(catalogs = listOf(catalog)) }
    val created = remember(processor) { mutableSetOf<String>() }
    val lastPayloads = remember(processor) { mutableMapOf<String, List<JsonObject>>() }
    val currentOnEvent by rememberUpdatedState(onEvent)
    LaunchedEffect(processor) {
        launch { processor.collectMessages() }
        launch {
            processor.outboundEvents.collect { message ->
                val event = message as? A2uiClientEventMessage ?: return@collect
                ChatEvent.of(event.type, event.context)?.let(currentOnEvent)
            }
        }
    }
    LaunchedEffect(processor, state) {
        // Parse errors become A2uiClientErrorMessages on outboundEvents, never exceptions.
        val parser = A2uiMessageParser()
        val activeIds = mutableSetOf<String>()
        state.turns.forEach { turn ->
            if (turn.a2ui.isEmpty()) return@forEach
            val surfaceId = "turn-${turn.id}"
            activeIds += surfaceId
            if (lastPayloads[surfaceId] == turn.a2ui) return@forEach
            val isNew = created.add(surfaceId)
            turn.a2ui.forEach { message ->
                if (isNew || ("createSurface" !in message && "updateDataModel" !in message)) {
                    processor.processInput(parser, message.toString())
                }
            }
            lastPayloads[surfaceId] = turn.a2ui
        }
        (created - activeIds).forEach { surfaceId ->
            processor.processInput(parser, deleteSurfaceJson(surfaceId))
            created -= surfaceId
            lastPayloads -= surfaceId
        }
    }
    val surfaces by processor.activeSurfaces.collectAsState()
    return surfaces.associateBy { it.id }
}

private fun deleteSurfaceJson(surfaceId: String): String = buildJsonObject {
    put("version", "v0.9")
    putJsonObject("deleteSurface") { put("surfaceId", surfaceId) }
}.toString()
