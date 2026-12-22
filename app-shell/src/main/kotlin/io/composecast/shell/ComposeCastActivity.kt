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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.composecast.android.ComposeCastClient
import io.composecast.android.ComposeCastConfig
import kotlinx.coroutines.delay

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

    /** Preview app (ADR 0064): a control tapped in the sticky notification (cleared once handled). */
    private var controlRequest by mutableStateOf<PreviewControlRequest?>(null)
    private var controlSeq = 0

    /** Counts scanned links: the same server with a new password connects again. */
    private var passwordSeq by mutableIntStateOf(0)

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
        if (preview) rememberPassword(PreviewLink.parse(intent.viewData()))
        openRequest = launch.openRequest
        if (preview && savedInstanceState == null) {
            PreviewNotification.parseAction(intent)?.let {
                controlRequest = PreviewControlRequest(it, ++controlSeq)
            }
        }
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
                val isDebuggable = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
                val openExternal: (String) -> Boolean = { link ->
                    // false = no app can open it (would otherwise crash with ActivityNotFoundException).
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)))
                        true
                    } catch (_: ActivityNotFoundException) {
                        false
                    }
                }
                LaunchedEffect(url) {
                    if (preview && url == null) extension?.cancelControlsNotification(this@ComposeCastActivity)
                }
                when {
                    url == null -> ConnectScreen(initialAddress = lastServerUrl.orEmpty(), onConnect = ::connect)
                    preview -> key(passwordSeq) {
                        PreviewServerHost(
                            url = url,
                            store = previewStore,
                            isDebuggable = isDebuggable,
                            extension = extension,
                            openRequest = openRequest,
                            controlRequest = controlRequest,
                            onConsumeControl = { controlRequest = null },
                            onOpenNotificationSettings = {
                                val settings = PreviewNotification.settingsIntent(this@ComposeCastActivity)
                                runCatching { startActivity(settings) }
                            },
                            onChangeServer = { connect(null) },
                            onServerRoot = ::rememberServerRoot,
                            onOpenUrl = openExternal,
                        )
                    }
                    else -> ActiveAppHost(
                        clientUrl = url,
                        isDebuggable = isDebuggable,
                        unreachableHint = unreachableHint(preview = false),
                        previewControls = null,
                        extension = null,
                        openRequest = null,
                        onOpenUrl = openExternal,
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        if (preview && isFinishing) extension?.cancelControlsNotification(this)
        super.onDestroy()
    }

    /** A connect link or Preview notification action while running (the activity is `singleTop`). */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!preview) return
        PreviewNotification.parseAction(intent)?.let { action ->
            controlRequest = PreviewControlRequest(action, ++controlSeq)
            return
        }
        val link = PreviewLink.parse(intent.viewData()) ?: return
        rememberPassword(link)
        connect(link.serverUrl)
        link.screen?.let { openRequest = OpenRequest.next(openRequest, it) }
    }

    /** T-101: a scanned link of a locked server carries its password. */
    private fun rememberPassword(link: PreviewLink.Link?) {
        link?.password?.let { previewStore.setPassword(link.serverUrl, it) }
        passwordSeq++
    }

    /** Preview app: remember [url] (null = forget it and show the connect screen). */
    private fun connect(url: String?) {
        if (url != null) lastServerUrl = url
        previewStore.serverUrl = url
        serverUrl = url
    }

    /**
     * Preview app (T-093 review fix): a `/{slug}/connect` link resolved to its server root. Only the
     * stored address changes (the running client stays): the next start resolves the root, so the
     * app chosen later in Settings, remembered per server, wins over the slug of the old link.
     */
    private fun rememberServerRoot(root: String) {
        if (previewStore.serverUrl == serverUrl) previewStore.serverUrl = root
        lastServerUrl = root
    }

    private fun Intent?.viewData(): String? = this?.takeIf { it.action == Intent.ACTION_VIEW }?.dataString
}

/**
 * Preview app host (T-093): resolves [url] into `(serverRootUrl, appSlug)` via `GET /apps`,
 * remembers the chosen app per server, and switches apps without signing out of `app-authoring`.
 * A linked `https://host/{slug}` is stored as its root ([onServerRoot]); an unverified result (no
 * `/apps` answer yet) is resolved again in the background until the server answers.
 */
@Composable
private fun PreviewServerHost(
    url: String,
    store: PreviewServerStore,
    isDebuggable: Boolean,
    extension: ShellExtension?,
    openRequest: OpenRequest?,
    controlRequest: PreviewControlRequest?,
    onConsumeControl: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onChangeServer: () -> Unit,
    onServerRoot: (String) -> Unit,
    onOpenUrl: (String) -> Boolean,
) {
    var resolved by remember(url) { mutableStateOf<ResolvedConnection?>(null) }
    // Read when connecting; a changed password makes a new client.
    var password by remember(url) { mutableStateOf(store.password(url)) }
    var locked by remember(url) { mutableStateOf(false) }
    var retrySeq by remember { mutableIntStateOf(0) }
    fun accept(next: ResolvedConnection) {
        if (next.verified && next.appSlug != null) store.setAppSlug(next.serverRootUrl, next.appSlug)
        if (next.verified && next.serverRootUrl != url.trimEnd('/')) onServerRoot(next.serverRootUrl)
        resolved = next
    }

    // Null = the server is locked: the password field is shown.
    suspend fun resolve(): ResolvedConnection? = try {
        PreviewAppResolver.resolve(url, store::appSlug, HttpAppsProbe(password))
    } catch (_: ServerPasswordRequiredException) {
        null
    }
    LaunchedEffect(url, retrySeq) {
        val next = resolve()
        locked = next == null
        next?.let(::accept)
    }
    val current = resolved
    // Not verified (offline, or an older server): try again with backoff, keeping what is shown.
    LaunchedEffect(current) {
        if (current == null || current.verified) return@LaunchedEffect
        var wait = RESOLVE_RETRY_START_MS
        repeat(RESOLVE_RETRIES) {
            delay(wait)
            val next = resolve()
            if (next == null) {
                locked = true
                return@LaunchedEffect
            }
            if (next.verified) return@LaunchedEffect accept(next)
            wait = (wait * 2).coerceAtMost(RESOLVE_RETRY_MAX_MS)
        }
    }
    when {
        locked -> ServerPasswordScreen(
            serverUrl = PreviewLink.origin(url) ?: url,
            wrong = password != null,
            onSubmit = {
                store.setPassword(url, it)
                password = it
                locked = false
                resolved = null
                retrySeq++
            },
            onChangeServer = onChangeServer,
        )
        current == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        current.emptyServer -> {
            var creatingApp by remember { mutableStateOf(false) }
            if (creatingApp && extension != null) {
                extension.CreateAppContent(
                    serverRootUrl = current.serverRootUrl,
                    onCreated = { slug, apps ->
                        creatingApp = false
                        store.setAppSlug(current.serverRootUrl, slug)
                        resolved = current.copy(appSlug = slug, apps = apps, emptyServer = false, verified = true)
                    },
                    onClose = { creatingApp = false },
                )
            } else {
                EmptyAppsScreen(
                    serverUrl = current.serverRootUrl,
                    onCreateApp = if (extension != null) ({ creatingApp = true }) else null,
                    onRetry = {
                        resolved = null
                        retrySeq++
                    },
                    onChangeServer = onChangeServer,
                )
            }
        }
        else -> {
            var notificationsBlocked by remember { mutableStateOf(false) }
            val controls = PreviewAppControls(
                serverRootUrl = current.serverRootUrl,
                appSlug = current.appSlug,
                apps = current.apps,
                onSelectApp = { slug ->
                    store.setAppSlug(current.serverRootUrl, slug)
                    resolved = current.copy(appSlug = slug)
                },
                onAppCreated = { slug, apps ->
                    store.setAppSlug(current.serverRootUrl, slug)
                    resolved = current.copy(appSlug = slug, apps = apps, emptyServer = false, verified = true)
                },
                onChangeServer = onChangeServer,
            )
            PreviewNotificationEffect(controls, extension) { notificationsBlocked = it }
            ActiveAppHost(
                clientUrl = current.clientUrl,
                password = password,
                isDebuggable = isDebuggable,
                unreachableHint = unreachableHint(preview = true),
                previewControls = controls,
                extension = extension,
                openRequest = openRequest,
                notification = PreviewNotificationState(
                    controlRequest = controlRequest,
                    onConsumeControl = onConsumeControl,
                    blocked = notificationsBlocked,
                    onOpenSettings = onOpenNotificationSettings,
                ),
                onOpenUrl = onOpenUrl,
            )
        }
    }
}

private const val RESOLVE_RETRIES = 8
private const val RESOLVE_RETRY_START_MS = 2_000L
private const val RESOLVE_RETRY_MAX_MS = 60_000L

@Composable
private fun ActiveAppHost(
    clientUrl: String,
    isDebuggable: Boolean,
    password: String? = null,
    unreachableHint: String,
    previewControls: PreviewAppControls?,
    extension: ShellExtension?,
    openRequest: OpenRequest?,
    notification: PreviewNotificationState = PreviewNotificationState(),
    onOpenUrl: (String) -> Boolean,
) {
    // A new server or chosen app starts over: new client, fresh brand/navigation, empty back stack.
    key(clientUrl, password) {
        val client = remember {
            ComposeCastClient(
                ComposeCastConfig(
                    serverUrl = clientUrl,
                    headers = { passwordHeaders(password) },
                    logEnabled = isDebuggable,
                ),
            )
        }
        DisposableEffect(client) { onDispose { client.close() } }
        val update = rememberAppUpdate(client)
        var target by rememberSaveable(stateSaver = ShownTargetSaver) { mutableStateOf(ShownTarget()) }
        val next = target.next(update)
        if (next != target) target = next
        // A live link now shows another app: start over from its home screen (ADR 0065).
        key(next.generation) {
            ComposeCastApp(
                client = client,
                serverUrl = clientUrl,
                unreachableHint = unreachableHint,
                // The chat edits the app a live link shows, not the link.
                previewControls = previewControls?.let { it.copy(shownApp = next.shown?.app) },
                extension = extension,
                openRequest = openRequest,
                notification = notification,
                onOpenUrl = onOpenUrl,
                update = next.shown,
            )
        }
    }
}

@Composable
private fun EmptyAppsScreen(
    serverUrl: String,
    onCreateApp: (() -> Unit)?,
    onRetry: () -> Unit,
    onChangeServer: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Text("No apps on this server", style = MaterialTheme.typography.titleLarge)
        Text(
            "$serverUrl has no apps yet. Create one here or in the admin panel.",
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
        )
        if (onCreateApp != null) Button(onClick = onCreateApp) { Text("Create app") }
        OutlinedButton(onClick = onRetry) { Text("Retry") }
        OutlinedButton(onClick = onChangeServer) { Text("Change server") }
    }
}
