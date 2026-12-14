package io.composecast.shell

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.composecast.android.ComposeCastClient
import io.composecast.android.ComposeCastConfig
import io.composecast.android.ComposeCastError
import io.composecast.android.ComposeCastFlow
import io.composecast.android.ComposeCastUiState
import io.composecast.android.rememberComposeCastNavigator
import io.composecast.protocol.Action
import io.composecast.protocol.PreviewIds
import kotlinx.coroutines.launch

/**
 * The whole app of a compose-cast Android app: fetches the server's screens and plays them, with a
 * back stack, loading/error states and action routing. Configured only through resources that the
 * `io.composecast.app` Gradle plugin sets from `compose-cast.properties` (T-011, T-024):
 * `composecast_server_url`, `composecast_frame_primary`, `composecast_frame_background`, `app_name`,
 * `composecast_preview` (the Preview app: server chosen at runtime, [PreviewLink]).
 */
class ComposeCastActivity : ComponentActivity() {

    private val framePrimary by lazy { Color(getColor(R.color.composecast_frame_primary)) }
    private val frameBackground by lazy { Color(getColor(R.color.composecast_frame_background)) }
    private val preview by lazy { resources.getBoolean(R.bool.composecast_preview) }
    private val previewStore by lazy { PreviewServerStore(this) }

    /** T-079: only the Preview app gets an extension (the authoring chat); branded apps never look. */
    private val extension by lazy { if (preview) ShellExtensions.load(this) else null }

    /** The server: `app.serverUrl`, or in the Preview app the linked/typed one (null = not chosen yet). */
    private var serverUrl by mutableStateOf<String?>(null)
    private var lastServerUrl by mutableStateOf<String?>(null)

    /** Preview app (T-045 B2): a linked screen to open on top (a draft preview);
     * [OpenRequest.seq] makes each link count. */
    private var openRequest by mutableStateOf<OpenRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val launch = ShellLaunch.of(
            preview = preview,
            link = if (preview) PreviewLink.parse(intent.viewData()) else null,
            restored = savedInstanceState != null,
            storedServer = if (preview) previewStore.serverUrl else null,
            configuredServer = getString(R.string.composecast_server_url),
        )
        launch.rememberServer?.let { previewStore.serverUrl = it }
        openRequest = launch.openRequest
        serverUrl = launch.serverUrl
        lastServerUrl = serverUrl
        // Status bar sits on the top app bar: dark surface in dark mode, framePrimary in light mode.
        val nightMode =
            (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val statusBar = if (!nightMode && framePrimary.luminance() > 0.5f) {
            SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        } else {
            SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        }
        enableEdgeToEdge(statusBarStyle = statusBar)
        setContent {
            val darkTheme = isSystemInDarkTheme()
            MaterialTheme(colorScheme = frameColorScheme(framePrimary, frameBackground, darkTheme)) {
                val url = serverUrl
                if (url == null) {
                    ConnectScreen(initialAddress = lastServerUrl.orEmpty(), onConnect = ::connect)
                } else {
                    // A new server starts over: new client, empty back stack.
                    key(url) {
                        val isDebuggable = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
                        val client = remember {
                            ComposeCastClient(ComposeCastConfig(serverUrl = url, logEnabled = isDebuggable))
                        }
                        DisposableEffect(client) { onDispose { client.close() } }
                        ComposeCastApp(
                            client = client,
                            serverUrl = url,
                            unreachableHint = unreachableHint(preview),
                            onChangeServer = if (preview) ({ connect(null) }) else null,
                            extension = extension,
                            openRequest = openRequest,
                            onOpenUrl = { link ->
                                // false = no app can open it (would otherwise crash with ActivityNotFoundException).
                                try {
                                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)))
                                    true
                                } catch (_: ActivityNotFoundException) {
                                    false
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    /** A connect link while running (the activity is `singleTop`): switch to that server (and screen). */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!preview) return
        val link = PreviewLink.parse(intent.viewData()) ?: return
        connect(link.serverUrl)
        link.screen?.let { openRequest = OpenRequest.next(openRequest, it) }
    }

    /** Preview app: remember [url] (null = forget it and show the connect screen). */
    private fun connect(url: String?) {
        if (url != null) lastServerUrl = url
        previewStore.serverUrl = url
        serverUrl = url
    }

    private fun Intent?.viewData(): String? = this?.takeIf { it.action == Intent.ACTION_VIEW }?.dataString
}
