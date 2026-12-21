package io.composecast.shell

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.composecast.android.ComposeCastClient
import io.composecast.android.ComposeCastHttpException
import io.composecast.android.ComposeCastNavigator
import io.composecast.android.ComposeCastTabs
import io.composecast.protocol.Action
import io.composecast.protocol.AppEvent
import io.composecast.protocol.AppUpdate
import io.composecast.protocol.PublicApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.UUID

/* Live links and publishes while the app is open (T-097, ADR 0065); app events (T-099, ADR 0067). */

/** Latest message of the server's `/updates`, received only while the app is started. */
@Composable
internal fun rememberAppUpdate(client: ComposeCastClient): AppUpdate? {
    var update by rememberSaveable(stateSaver = AppUpdateSaver) { mutableStateOf<AppUpdate?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(client, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { client.updates().collect { update = it } }
    }
    return update
}

private val AppUpdateSaver = Saver<AppUpdate?, String>(
    save = { it?.encode() },
    restore = { AppUpdate.decode(it) },
)

/**
 * What the app was started for: a new value = start over with an empty back stack. The first message
 * after starting is not a change ([shown] null = nothing received yet).
 */
internal data class ShownTarget(val shown: AppUpdate? = null, val generation: Int = 0) {
    fun next(update: AppUpdate?): ShownTarget = when {
        update == null || update == shown -> this
        shown == null || shown.sameTarget(update) -> copy(shown = update)
        else -> ShownTarget(update, generation + 1)
    }
}

/** Saved, so that a link changed while the app was in the background or killed still starts it over. */
internal val ShownTargetSaver = Saver<ShownTarget, List<Any>>(
    save = { listOf(it.generation, it.shown?.encode().orEmpty()) },
    restore = { (generation, shown) -> ShownTarget(AppUpdate.decode(shown as String), generation as Int) },
)

/** Runs [onPublished] when [revision] changes; not for the first one, which the app has just loaded. */
@Composable
internal fun PublishedEffect(revision: Long?, onPublished: suspend () -> Unit) {
    var seen by remember { mutableStateOf<Long?>(null) }
    val current by rememberUpdatedState(onPublished)
    LaunchedEffect(revision) {
        val previous = seen
        seen = revision ?: return@LaunchedEffect
        if (previous != null && previous != revision) current()
    }
}

/**
 * Opens a live link's first [screen] in an app with a bottom navigation: its tab when it is one, else
 * on top of the first tab. Without tabs the link's screen is the home screen (`/brand`).
 */
@Composable
internal fun StartScreenEffect(screen: String?, tabs: ComposeCastTabs) {
    var opened by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(screen, tabs.loaded, tabs.items.isNotEmpty()) {
        if (screen == null || opened || tabs.items.isEmpty()) return@LaunchedEffect
        opened = true
        val tab = tabs.items.firstOrNull { it.screen == screen }
        when {
            tab == null -> tabs.navigator.navigate(screen)
            tab.id != tabs.selectedId -> tabs.select(tab.id)
        }
    }
}

/** A random id of this installation, sent with events ("one vote per phone"); no device or account data. */
@Composable
internal fun rememberClientId(): String {
    val context = LocalContext.current
    return remember {
        val prefs = context.getSharedPreferences("composecast-client", Context.MODE_PRIVATE)
        prefs.getString("id", null)
            ?: UUID.randomUUID().toString().also { prefs.edit().putString("id", it).apply() }
    }
}

/**
 * Sends a screen's events to the server and passes the action it answers with to [onReply], unless
 * the user moved on meanwhile: a late answer must not navigate another screen.
 */
@Composable
internal fun rememberEventSender(
    client: ComposeCastClient,
    navigator: ComposeCastNavigator,
    message: (String) -> Unit,
    onReply: (Action) -> Unit,
): (Action.Event, Any?) -> Unit {
    val scope = rememberCoroutineScope()
    val clientId = rememberClientId()
    return { event, value ->
        val shown = navigator.current
        scope.launch {
            val reply = sendEvent(client, appEvent(event, value, shown?.screen, clientId), message)
            if (reply != null && navigator.current == shown) onReply(reply)
        }
    }
}

internal fun appEvent(event: Action.Event, value: Any?, screen: String?, clientId: String) = AppEvent(
    name = event.name,
    args = event.args,
    value = value?.toString(),
    screen = screen,
    clientId = clientId,
)

/** Sends [event]; the action the server answers with, or null. An app without a webhook drops it. */
internal suspend fun sendEvent(client: ComposeCastClient, event: AppEvent, message: (String) -> Unit): Action? = try {
    client.sendEvent(event)
} catch (e: CancellationException) {
    throw e
} catch (
    @Suppress("TooGenericExceptionCaught") e: Exception, // offline, 429, 502: tell the user
) {
    Log.w("ComposeCast", "Event '${event.name}' not sent: ${e.message}")
    if ((e as? ComposeCastHttpException)?.status != HTTP_NOT_FOUND) message("Not sent. Try again.")
    null
}

private const val HTTP_NOT_FOUND = 404

/** The second line of an app in Settings; a live link names what it shows. */
internal fun appSubtitle(app: PublicApp): String = when {
    app.aliasOf != null -> "live link · now ${app.aliasOf}"
    app.default -> "${app.slug} · default"
    else -> app.slug
}
