package io.composecast.android

import android.content.pm.ApplicationInfo
import android.util.Log
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.remote.player.core.RemoteDocument
import androidx.compose.remote.player.view.RemoteComposePlayer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.composecast.protocol.Action
import io.composecast.protocol.InputNames
import kotlinx.coroutines.flow.Flow

/**
 * Renders a [ScreenDocument] with the Remote Compose player.
 *
 * Host actions from the document are decoded with [io.composecast.protocol.ActionCodec] and
 * delivered as typed [Action]s. Unknown or malformed actions (e.g. a newer server) are logged and
 * ignored. `haptic:<kind>` host actions (`modifier.haptic`, T-019) are performed on the player view
 * and not delivered.
 *
 * [live] keeps a live screen current (T-047, ADR 0029): pass [ComposeCastClient.liveScreen] when
 * [ScreenDocument.liveEveryMs] is set. It is collected only while the app is at least started (the
 * socket closes in the background and reopens on return); data updates replace values in place
 * (state, scroll and animations stay), full documents replace the screen.
 *
 * @param screen the document to show (from [ComposeCastClient.getScreen] or [ScreenDocument.fromBytes])
 * @param modifier size and placement; the document lays itself out inside it (usually `fillMaxSize`)
 * @param live updates of a live screen, or null
 * @param darkTheme which colors of themed documents to use (Light/Dark); follows the system by default
 * @param onAction called on the main thread for every host action, e.g. [Action.Navigate] or [Action.OpenUrl]
 * @param hostState host-app-owned values applied to the shown document in place (T-068, ADR 0042)
 * @param onActionValue like [onAction] plus the RC action value (Int/Long/Float/String/FloatArray,
 *   or null) an [Action.Event] can carry from the document's state (T-068)
 */
@Composable
public fun ComposeCastScreen(
    screen: ScreenDocument,
    modifier: Modifier = Modifier,
    live: Flow<ScreenDocument>? = null,
    darkTheme: Boolean = isSystemInDarkTheme(),
    onAction: (Action) -> Unit = {},
    hostState: ComposeCastHostState? = null,
    onActionValue: ((Action, Any?) -> Unit)? = null,
) {
    val context = LocalContext.current
    val currentOnAction by rememberUpdatedState(onAction)
    val currentOnActionValue by rememberUpdatedState(onActionValue)
    val unknownHostNames = remember { mutableSetOf<String>() }
    val rcTheme = if (darkTheme) RemoteComposePlayer.THEME_DARK else RemoteComposePlayer.THEME_LIGHT
    var player by remember { mutableStateOf<RemoteComposePlayer?>(null) }
    var activeScreen by remember(screen) { mutableStateOf(screen) }
    AndroidView(
        modifier = modifier,
        factory = { context ->
            FreshClockPlayer(context).also {
                it.setTheme(rcTheme)
                player = it
            }
        },
        update = { player ->
            player.setTheme(rcTheme)
            // update runs on every recomposition; only (re)load when the document changes.
            if (player.tag !== screen.document) {
                player.tag = screen.document
                player.show(screen.document, { currentOnAction(it) }, currentOnActionValue)
                player.applyHostValues(hostState, unknownHostNames)
                player.setTheme(rcTheme)
            }
        },
    )
    val keyedPlayer = player
    LaunchedEffect(keyedPlayer, activeScreen) {
        val target = keyedPlayer ?: return@LaunchedEffect
        loadClientImages(context, target, activeScreen)
    }
    if (hostState != null) {
        LaunchedEffect(keyedPlayer, screen, hostState) {
            val target = keyedPlayer ?: return@LaunchedEffect
            snapshotFlow { hostState.snapshot() }.collect { target.applyHostValues(hostState, unknownHostNames) }
        }
    }
    if (live != null) {
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        // The key's value, not the state: the effect starts after AndroidView's factory has set
        // `player`, so reading the state would connect once more before the key change restarts it.
        LaunchedEffect(live, keyedPlayer, screen) {
            val target = keyedPlayer ?: return@LaunchedEffect
            var shown = screen.contentHash
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                live.collect { frame ->
                    when {
                        frame.isDataUpdate -> target.updateDocument(frame.document)
                        // The first frame after connecting usually equals what GET returned.
                        frame.contentHash == shown -> Unit
                        else -> {
                            target.show(frame.document, { currentOnAction(it) }, currentOnActionValue)
                            target.applyHostValues(hostState, unknownHostNames)
                            activeScreen = frame
                            shown = frame.contentHash
                        }
                    }
                }
            }
        }
    }
}

/** Plays [document] and routes its host actions to [onAction] (and the RC value to [onActionValue]). */
private fun RemoteComposePlayer.show(
    document: RemoteDocument,
    onAction: (Action) -> Unit,
    onActionValue: ((Action, Any?) -> Unit)? = null,
) {
    setDocument(document)
    (this as? FreshClockPlayer)?.documentChanged()
    this.document.document.clearActionCallbacks()
    val debuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    this.document.document.addActionCallback { name, value ->
        routeHostAction(
            name,
            value,
            perform = { haptic ->
                if (debuggable) Log.d("ComposeCast", "Haptic: ${haptic.wireName}")
                performHapticFeedback(hapticConstant(haptic))
            },
            onAction = { action ->
                if (debuggable) Log.d("ComposeCast", "Action: $name")
                onAction(action)
            },
            onActionValue = onActionValue,
            readInput = { field -> getNamedString(InputNames.variableName(field)) },
        )
    }
}
