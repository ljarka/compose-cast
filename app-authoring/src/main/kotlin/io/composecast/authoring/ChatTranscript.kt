package io.composecast.authoring

import android.graphics.BitmapFactory
import androidx.a2ui.model.processor.A2uiSurfaceModel
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.a2ui.A2uiSurface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.composecast.android.ComposeCastClient
import io.composecast.android.ComposeCastScreen
import io.composecast.android.ComposeCastView
import io.composecast.android.ScreenDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** How long a copy button shows its "Copied" feedback before resetting. */
private const val COPIED_FEEDBACK_MS = 1_500L

/** Height of a screen preview in the conversation; "Open" shows it on the whole screen. */
private val PREVIEW_HEIGHT = 360.dp

/** Scroll offset past any item's height: the list stops at its end. */
private const val SCROLL_TO_END = 100_000

/** What the full-screen preview shows: one turn's version, or the screen as it is now. */
internal sealed interface PreviewTarget {
    data class OfTurn(val turnId: Int) : PreviewTarget

    data object Current : PreviewTarget
}

/**
 * The conversation, laid out like a coding-agent chat (owner 2026-12-12, "like opencode"): the
 * user's messages in quiet bubbles on the right; every agent turn full width and without a bubble,
 * as its A2UI surface from the server — text, the screen **as that turn saved it** (`ScreenPreview`,
 * a real Remote Compose document, so the history shows each version), suggestions, Undo/Publish.
 */
@Composable
internal fun ChatTranscript(
    chat: ChatState,
    controller: AuthoringController,
    client: ComposeCastClient,
    onOpenPreview: (PreviewTarget) -> Unit,
    modifier: Modifier,
) {
    val surfaces: Map<String, A2uiSurfaceModel> =
        rememberChatSurfaces(chat, controller::onEvent) { turnId, previewModifier ->
            TurnPreview(chat.screenId, turnId, controller, previewModifier) {
                onOpenPreview(PreviewTarget.OfTurn(turnId))
            }
        }
    val list = rememberLazyListState()
    val pending = controller.pending
    val items = chat.turns.size + 1 + (if (pending != null) 1 else 0) + (if (controller.busy) 1 else 0)
    // To the very end. Again when the A2UI surfaces arrive: they are processed after the first
    // frame, and the item grows.
    LaunchedEffect(chat, surfaces.keys, pending, controller.busy) {
        list.animateScrollToItem(items - 1, SCROLL_TO_END)
    }
    LazyColumn(
        state = list,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "start") { ChatStart(chat, client) { onOpenPreview(PreviewTarget.Current) } }
        items(chat.turns, key = { it.id }) { turn ->
            when (turn.role) {
                "user" -> UserMessage(turn, chat.screenId, controller)
                "event" -> EventNote(turn.text)
                else -> AgentTurnMessage(turn, surfaces["turn-${turn.id}"])
            }
        }
        if (pending != null) item(key = "pending") { PendingUserMessage(pending) }
        if (controller.busy) item(key = "working") { Working() }
    }
}

/** Before the first message: what to do, and the screen as it is now (opened from the list). */
@Composable
private fun ChatStart(chat: ChatState, client: ComposeCastClient, onOpen: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (chat.turns.isEmpty()) {
            Text(
                "Describe the screen you want, e.g. “a list of upcoming events with a date and a photo”. " +
                    "The AI saves drafts; nothing goes live until you tap Publish.",
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        val previewId = chat.previewId
        when {
            chat.turns.any { it.hasPreview } -> Unit // the history shows every version
            previewId != null -> PreviewFrame("Now · ${statusText(chat.status)}", onOpen) {
                ComposeCastView(
                    client = client,
                    screenId = previewId,
                    modifier = Modifier.fillMaxWidth().height(PREVIEW_HEIGHT),
                    loading = { Loading() },
                )
            }
            chat.previewError != null -> Text(chat.previewError, color = MaterialTheme.colorScheme.error)
        }
    }
}

/** State of loading one turn's Remote Compose preview document. */
internal sealed interface TurnDocumentState {
    data object Loading : TurnDocumentState

    data class Ready(val document: ScreenDocument) : TurnDocumentState

    data object Failed : TurnDocumentState
}

/** Loads [turnId]'s RC document on [Dispatchers.Default], retrying whenever [attempt] increments. */
@Composable
internal fun rememberTurnDocument(
    screenId: String,
    turnId: Int,
    title: String,
    attempt: Int,
    controller: AuthoringController,
): TurnDocumentState {
    val state by produceState<TurnDocumentState>(TurnDocumentState.Loading, screenId, turnId, attempt) {
        value = TurnDocumentState.Loading
        val bytes = controller.document(screenId, turnId)
        value = if (bytes == null) {
            TurnDocumentState.Failed
        } else {
            runCatching {
                withContext(Dispatchers.Default) {
                    ScreenDocument.fromBytes("$screenId#$turnId", title, bytes, imageBaseUrl = controller.serverUrl)
                }
            }.fold(
                onSuccess = { TurnDocumentState.Ready(it) },
                onFailure = { TurnDocumentState.Failed },
            )
        }
    }
    return state
}

/** A turn's screen: its RC document, fetched once and played natively (never a picture). */
@Composable
private fun TurnPreview(
    screenId: String,
    turnId: Int,
    controller: AuthoringController,
    modifier: Modifier,
    onOpen: () -> Unit,
) {
    var attempt by remember(screenId, turnId) { mutableIntStateOf(0) }
    val state = rememberTurnDocument(screenId, turnId, title = "", attempt = attempt, controller = controller)
    PreviewFrame("Screen after this message", onOpen, modifier.padding(vertical = 4.dp)) {
        when (state) {
            TurnDocumentState.Loading ->
                Box(Modifier.fillMaxWidth().height(PREVIEW_HEIGHT), contentAlignment = Alignment.Center) { Loading() }
            is TurnDocumentState.Ready ->
                ComposeCastScreen(state.document, Modifier.fillMaxWidth().height(PREVIEW_HEIGHT))
            TurnDocumentState.Failed -> PreviewFailed(
                Modifier.fillMaxWidth().height(PREVIEW_HEIGHT),
                onRetry = { attempt++ },
            )
        }
    }
}

@Composable
internal fun PreviewFailed(modifier: Modifier, onRetry: () -> Unit) = Column(
    modifier,
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.Center,
) {
    Text("Could not load preview", style = MaterialTheme.typography.bodyMedium)
    TextButton(onClick = onRetry) { Text("Retry") }
}

/** A rounded, outlined frame around a screen, like an inline image in a chat, with "Open". */
@Composable
internal fun PreviewFrame(
    label: String,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Column(modifier.fillMaxWidth().testTag("authoring:preview")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onOpen) { Text("Open") }
        }
        Surface(
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)),
        ) { content() }
    }
}

@Composable
private fun AgentTurnMessage(turn: Turn, surface: A2uiSurfaceModel?) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        surface?.let { A2uiSurface(it, Modifier.fillMaxWidth()) }
            ?: Text(turn.text, style = MaterialTheme.typography.bodyLarge) // until the surface is ready
        if (turn.text.isNotBlank()) {
            CopyProseButton(turn.text)
        }
    }
}

@Suppress("DEPRECATION")
@Composable
private fun CopyProseButton(text: String) {
    val clipboard = LocalClipboardManager.current
    var copied by remember(text) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(COPIED_FEEDBACK_MS)
            copied = false
        }
    }
    TextButton(
        onClick = {
            clipboard.setText(AnnotatedString(text))
            copied = true
        },
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
        modifier = Modifier.testTag("authoring:copy-agent"),
    ) {
        Icon(
            painterResource(R.drawable.ic_copy),
            contentDescription = null,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(if (copied) "Copied" else "Copy", style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun UserMessage(turn: Turn, screenId: String, controller: AuthoringController) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        if (turn.hasImage) SentImage(screenId, turn.id, controller)
        if (turn.text.isNotBlank()) UserBubble(turn.text, copyable = true)
    }
}

/** Optimistic bubble shown while a message is in flight so the image and text look sent immediately. */
@Composable
private fun PendingUserMessage(message: PendingMessage) {
    Column(Modifier.fillMaxWidth().testTag("authoring:pending-message"), horizontalAlignment = Alignment.End) {
        message.image?.let { image ->
            val bitmap = remember(image) {
                BitmapFactory.decodeByteArray(image.bytes, 0, image.bytes.size)?.asImageBitmap()
            }
            SentImageFrame(bitmap)
        }
        if (message.text.isNotEmpty()) UserBubble(message.text, copyable = true)
    }
}

@Suppress("DEPRECATION")
@Composable
private fun UserBubble(text: String, copyable: Boolean = false) {
    val clipboard = LocalClipboardManager.current
    var copied by remember(text) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(COPIED_FEEDBACK_MS)
            copied = false
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        if (copyable) {
            IconButton(
                onClick = {
                    clipboard.setText(AnnotatedString(text))
                    copied = true
                },
                modifier = Modifier.size(36.dp).testTag("authoring:copy-user"),
            ) {
                Icon(
                    painterResource(R.drawable.ic_copy),
                    contentDescription = if (copied) "Copied" else "Copy message",
                    tint = if (copied) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.weight(1f, fill = false).widthIn(max = 280.dp),
        ) {
            Text(
                text,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
    }
}

/** T-083: the inspiration image sent with a message, above its bubble. */
@Composable
private fun SentImage(screenId: String, turnId: Int, controller: AuthoringController) {
    val bitmap by produceState<ImageBitmap?>(null, screenId, turnId) {
        val bytes = controller.image(screenId, turnId) ?: return@produceState
        value = withContext(Dispatchers.Default) {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }
    }
    SentImageFrame(bitmap)
}

@Composable
private fun SentImageFrame(bitmap: ImageBitmap?) {
    val shape = RoundedCornerShape(16.dp)
    val modifier = Modifier.padding(bottom = 6.dp).clip(shape).testTag("authoring:sent-image")
    bitmap?.let {
        Image(
            it,
            contentDescription = "Inspiration image",
            contentScale = ContentScale.Fit,
            modifier = modifier.widthIn(max = 220.dp).heightIn(max = 260.dp),
        )
    } ?: Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = shape, modifier = modifier.size(96.dp)) {}
}

@Composable
private fun EventNote(text: String) = Text(
    text,
    style = MaterialTheme.typography.labelMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    textAlign = TextAlign.Center,
    modifier = Modifier.fillMaxWidth(),
)

@Composable
private fun Working() = Row(verticalAlignment = Alignment.CenterVertically) {
    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
    Text(
        "  Working on the screen…",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun Loading() = CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
