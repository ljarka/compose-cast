package io.composecast.shell

import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.composecast.android.ComposeCastClient
import io.composecast.android.ComposeCastFlow
import io.composecast.android.ComposeCastNavigator
import io.composecast.android.ComposeCastTabs
import io.composecast.android.ComposeCastUiState
import io.composecast.android.perform
import io.composecast.android.rememberComposeCastNavigator
import io.composecast.android.rememberComposeCastTabs
import io.composecast.protocol.Action
import io.composecast.protocol.AppUpdate
import kotlinx.coroutines.launch

/**
 * Colors of the native frame around the server documents (top app bar, loading/error states) from
 * `app.frame.*`. Content colors are the server's brand, rendered into the documents.
 */
internal fun frameColorScheme(primary: Color, background: Color, darkTheme: Boolean): ColorScheme = if (darkTheme) {
    val darkBg = Color(0xFF141218)
    // A dark brand primary (e.g. Preview's #243447) would be invisible on dark surfaces (TextButton,
    // badges, focused borders): lift dark primaries toward white so they stay legible in dark mode.
    val darkPrimary = if (primary.luminance() < 0.25f) lerp(primary, Color.White, 0.65f) else primary
    darkColorScheme(
        primary = darkPrimary,
        onPrimary = contentColorFor(darkPrimary),
        background = darkBg,
        onBackground = Color(0xFFE6E0E9),
        surface = Color(0xFF211F26),
        onSurface = Color(0xFFE6E0E9),
    )
} else {
    lightColorScheme(
        primary = primary,
        onPrimary = contentColorFor(primary),
        background = background,
        onBackground = contentColorFor(background),
        surface = background,
        onSurface = contentColorFor(background),
    )
}

/** Black or white, whichever reads better on [color]. */
private fun contentColorFor(color: Color): Color = if (color.luminance() > 0.5f) Color.Black else Color.White

/**
 * Top app bar colors: brand `primary` in light mode, dark `surface` in dark mode so a dark-mode
 * lifted `primary` never paints a bright toolbar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun frameTopAppBarColors() = if (isSystemInDarkTheme()) {
    TopAppBarDefaults.topAppBarColors(
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
        actionIconContentColor = MaterialTheme.colorScheme.onSurface,
    )
} else {
    TopAppBarDefaults.topAppBarColors(
        containerColor = MaterialTheme.colorScheme.primary,
        titleContentColor = MaterialTheme.colorScheme.onPrimary,
        navigationIconContentColor = MaterialTheme.colorScheme.onPrimary,
        actionIconContentColor = MaterialTheme.colorScheme.onPrimary,
    )
}

private enum class PreviewOverlay { None, Extension, Settings }

/** Sticky Preview notification state passed from [ComposeCastActivity] into [ComposeCastApp]. */
internal data class PreviewNotificationState(
    val controlRequest: PreviewControlRequest? = null,
    val onConsumeControl: () -> Unit = {},
    val blocked: Boolean = false,
    val onOpenSettings: () -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ComposeCastApp(
    client: ComposeCastClient,
    serverUrl: String,
    unreachableHint: String,
    previewControls: PreviewAppControls?,
    openRequest: OpenRequest?,
    onOpenUrl: (String) -> Boolean,
    extension: ShellExtension? = null,
    notification: PreviewNotificationState = PreviewNotificationState(),
    update: AppUpdate? = null,
) {
    // The back stack, its saving, system Back, fetching, live screens and action defaults live in
    // sdk-android's public API (T-060, ADR 0035); the shell adds the frame around it.
    // Without a bottom navigation the app is one back stack starting at the home screen (/brand);
    // with one (T-086, ADR 0061) every tab has its own back stack, from the SDK's tabs.
    val single = rememberComposeCastNavigator(startScreen = null)
    val tabs = rememberComposeCastTabs(client)
    val tabbed = tabs.items.isNotEmpty()
    val navigator = if (tabbed) tabs.navigator else single
    var homeScreen by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val syncHome: (Boolean) -> Unit = { reloadIfSame ->
        scope.launch {
            if (tabs.loaded) refreshNavigation(client, tabs)
            val withTabs = tabs.items.isNotEmpty()
            homeScreen = syncHomeScreen(client, single, homeScreen, reloadIfSame && !withTabs)
            if (reloadIfSame && withTabs) tabs.navigator.reload()
        }
    }
    LaunchedEffect(Unit) { syncHome(false) }
    OnResumeEffect { if (single.current != null) syncHome(false) }
    PublishedEffect(update?.revision) { homeScreen = syncPublished(client, tabs, single, homeScreen) }
    OpenRequestEffect(openRequest, update?.screen, homeScreen, tabs, single)
    val snackbar = remember { SnackbarHostState() }

    var overlay by rememberSaveable { mutableStateOf(PreviewOverlay.None) }
    PreviewControlEffect(notification, extension != null, previewControls != null, onOverlay = { overlay = it }) {
        syncHome(true)
    }
    if (showPreviewOverlay(overlay, previewControls, extension, serverUrl, client) { sync ->
            overlay = PreviewOverlay.None
            if (sync) syncHome(false)
        }
    ) {
        return
    }
    var state by remember { mutableStateOf<ComposeCastUiState>(ComposeCastUiState.Loading) }
    val currentScreen = navigator.current?.screen
    val ready = (state as? ComposeCastUiState.Ready)?.screen?.takeIf { it.id == currentScreen }
    val chrome = rememberShownChrome(currentScreen, ready)
    val title = rememberShownTitle(
        screenId = currentScreen,
        ready = ready,
        isError = state is ComposeCastUiState.Error,
        appName = stringResource(R.string.app_name),
    )
    ChromeStatusBar(chrome)

    // Back at a tab's first screen goes to the first tab before leaving the app.
    BackHandler(enabled = tabbed && !navigator.canGoBack && tabs.selectedId != tabs.items.first().id) {
        tabs.backToFirstTab()
    }

    val message: (String) -> Unit = { text -> scope.launch { snackbar.showSnackbar(text) } }
    val handleAction: (Action) -> Boolean = { action -> shellAction(action, onReload = { syncHome(true) }, message) }
    val openUrl: (String) -> Unit = { url -> if (!onOpenUrl(url)) message("No app can open $url") }
    val perform: (Action) -> Unit = { action -> if (!handleAction(action)) navigator.perform(action, openUrl) }
    val sendEvent = rememberEventSender(client, navigator, message, onReply = perform)
    Scaffold(
        topBar = {
            if (!chrome.toolbar.hidden) {
                FrameTopBar(
                    title = title,
                    chrome = chrome,
                    navigator = navigator,
                    onToolbarAction = { if (it is Action.Event) sendEvent(it, null) else perform(it) },
                )
            }
        },
        bottomBar = { if (tabbed && chrome.bottomBar) FrameNavigationBar(tabs) },
        floatingActionButton = {
            if (previewControls != null && notification.blocked) {
                PreviewFallbackMenu(
                    onRefresh = { syncHome(true) },
                    extension = extension,
                    onOpenExtension = { overlay = PreviewOverlay.Extension },
                    onOpenSettings = { overlay = PreviewOverlay.Settings },
                    onEnableNotifications = notification.onOpenSettings,
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        FrameBody(
            loaded = tabs.loaded,
            flowKey = if (tabbed) tabs.selectedId else null,
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            ComposeCastFlow(
                client = client,
                navigator = navigator,
                modifier = Modifier.fillMaxSize(),
                onAction = handleAction,
                onOpenUrl = openUrl,
                onStateChanged = { state = it },
                onActionValue = { action, value -> if (action is Action.Event) sendEvent(action, value) },
                loading = { CircularProgressIndicator() },
                error = { error, _ ->
                    ErrorState(errorText(error, navigator.current?.screen, serverUrl, unreachableHint)) {
                        syncHome(true)
                    }
                },
            )
        }
    }
}

@Composable
private fun showPreviewOverlay(
    overlay: PreviewOverlay,
    previewControls: PreviewAppControls?,
    extension: ShellExtension?,
    serverUrl: String,
    client: ComposeCastClient,
    onClose: (syncHome: Boolean) -> Unit,
): Boolean = when {
    overlay == PreviewOverlay.Extension && extension != null -> {
        val root = previewControls?.serverRootUrl ?: serverUrl
        extension.Content(root, previewControls?.editedApp, client) { onClose(true) }
        true
    }
    overlay == PreviewOverlay.Settings && previewControls != null -> {
        PreviewSettingsScreen(preview = previewControls, extension = extension, onBack = { onClose(false) })
        true
    }
    else -> false
}

/**
 * Handles Preview notification actions before the full-screen early returns so Refresh / AI /
 * Settings can switch directly even while another Preview screen is open (ADR 0064).
 */
@Composable
private fun PreviewControlEffect(
    notification: PreviewNotificationState,
    hasExtension: Boolean,
    hasSettings: Boolean,
    onOverlay: (PreviewOverlay) -> Unit,
    onRefresh: () -> Unit,
) {
    LaunchedEffect(notification.controlRequest) {
        val request = notification.controlRequest ?: return@LaunchedEffect
        notification.onConsumeControl()
        when (request.action) {
            PreviewControlAction.Refresh -> {
                onOverlay(PreviewOverlay.None)
                onRefresh()
            }
            PreviewControlAction.Extension -> if (hasExtension) onOverlay(PreviewOverlay.Extension)
            PreviewControlAction.Settings -> if (hasSettings) onOverlay(PreviewOverlay.Settings)
        }
    }
}

/**
 * The screen area: a spinner until `GET /navigation` decided between one back stack and tabs (quick;
 * an error = no bar), so the first screen does not flash before the tabs; then [flow], one per
 * [flowKey] (each tab its own flow and back stack).
 */
@Composable
private fun FrameBody(loaded: Boolean, flowKey: String?, modifier: Modifier, flow: @Composable () -> Unit) {
    Box(modifier, contentAlignment = Alignment.Center) {
        if (!loaded) {
            CircularProgressIndicator()
        } else {
            key(flowKey) { flow() }
        }
    }
}

/**
 * The shell's handling of a screen's or a toolbar's action: Reload re-reads the home screen, Custom
 * shows a snackbar, Track is the analytics hook, an Event goes to the server ([sendEvent]).
 * False = the flow's defaults (Navigate, OpenUrl);
 * Toggle/Show/Hide run on the device and never get here.
 */
private fun shellAction(action: Action, onReload: () -> Unit, message: (String) -> Unit): Boolean = when (action) {
    Action.Reload -> true.also { onReload() }
    is Action.Track -> true
    is Action.Custom -> true.also { message("Custom: ${action.payload}") }
    else -> false
}

/**
 * Opens a linked screen (draft preview) on top, once the home screen and the tabs are known, in the
 * selected tab; rememberSaveable: not again after a rotation. [linkScreen] = a live link's first screen.
 */
@Composable
private fun OpenRequestEffect(
    openRequest: OpenRequest?,
    linkScreen: String?,
    homeScreen: String?,
    tabs: ComposeCastTabs,
    single: ComposeCastNavigator,
) {
    StartScreenEffect(linkScreen, tabs)
    var handledRequest by rememberSaveable { mutableIntStateOf(-1) }
    LaunchedEffect(openRequest, homeScreen, tabs.loaded) {
        val request = openRequest
        if (!tabs.loaded || request == null || !shouldOpen(request, handledRequest, homeScreen)) return@LaunchedEffect
        handledRequest = request.seq
        (if (tabs.items.isNotEmpty()) tabs.navigator else single).navigate(request.screen)
    }
}

/** Runs [onResume] whenever the host lifecycle enters `ON_RESUME`. */
@Composable
internal fun OnResumeEffect(onResume: () -> Unit) {
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) onResume()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}

/**
 * Re-checks `/brand` when starting, returning from background/chat, or refreshing at the home
 * screen. A failed `/brand` keeps the current home screen instead of falling back to `"main"`.
 */
private suspend fun syncHomeScreen(
    client: ComposeCastClient,
    navigator: ComposeCastNavigator,
    homeScreen: String?,
    reloadIfSame: Boolean,
): String? {
    val current = navigator.current
    if (current == null) {
        val start = fetchHome(client) ?: "main"
        navigator.replaceRoot(start)
        return start
    }
    if (reloadChecksHome(navigator.backStack.size, current.screen, homeScreen)) {
        val fetched = fetchHome(client)
        if (fetched != null && fetched != current.screen) {
            navigator.replaceRoot(fetched)
            return fetched
        }
    }
    if (reloadIfSame) navigator.reload()
    return homeScreen
}

/** Reads the navigation and the home screen again and updates the shown screen in place. */
private suspend fun syncPublished(
    client: ComposeCastClient,
    tabs: ComposeCastTabs,
    single: ComposeCastNavigator,
    homeScreen: String?,
): String? {
    if (tabs.loaded) refreshNavigation(client, tabs)
    val home = syncHomeScreen(client, single, homeScreen, reloadIfSame = false)
    (if (tabs.items.isNotEmpty()) tabs.navigator else single).refresh()
    return home
}

private suspend fun fetchHome(client: ComposeCastClient): String? = runCatching {
    client.getBrand().homeScreen?.takeIf { it.isNotBlank() } ?: "main"
}.onFailure { e ->
    Log.w("ComposeCast", "Failed to fetch /brand for home screen", e)
}.getOrNull()

/** The error state: what went wrong and Retry (the same reload as Refresh). */
@Composable
private fun ErrorState(text: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(text = text, textAlign = TextAlign.Center)
        Button(onClick = onRetry) { Text("Retry") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PreviewSettingsScreen(preview: PreviewAppControls, extension: ShellExtension?, onBack: () -> Unit) {
    var creatingApp by rememberSaveable { mutableStateOf(false) }
    if (creatingApp && extension != null) {
        extension.CreateAppContent(
            serverRootUrl = preview.serverRootUrl,
            onCreated = { slug, apps ->
                creatingApp = false
                preview.onAppCreated(slug, apps)
                onBack()
            },
            onClose = { creatingApp = false },
        )
        return
    }
    BackHandler(onBack = onBack)
    Scaffold(
        topBar = {
            TopAppBar(
                colors = frameTopAppBarColors(),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back")
                    }
                },
                title = { Text("Settings") },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState()),
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Connected server", style = MaterialTheme.typography.labelLarge)
                Text(preview.serverRootUrl, style = MaterialTheme.typography.bodyLarge)
                Button(onClick = preview.onChangeServer) { Text("Change server") }
            }
            if (preview.apps.isNotEmpty() || extension != null) {
                HorizontalDivider()
                Text(
                    "App",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 8.dp),
                )
                if (extension != null) {
                    ListItem(
                        headlineContent = { Text("Create app") },
                        supportingContent = { Text("Add a new app on this server") },
                        leadingContent = { ChromeIcon("add", "Create app") },
                        modifier = Modifier.clickable { creatingApp = true },
                    )
                }
                preview.apps.forEach { app ->
                    val selected = app.slug == preview.appSlug
                    ListItem(
                        headlineContent = { Text(app.name) },
                        supportingContent = { Text(appSubtitle(app)) },
                        trailingContent = {
                            RadioButton(
                                selected = selected,
                                onClick = {
                                    if (!selected) preview.onSelectApp(app.slug)
                                    onBack()
                                },
                            )
                        },
                        modifier = Modifier.clickable {
                            if (!selected) preview.onSelectApp(app.slug)
                            onBack()
                        },
                    )
                }
            }
        }
    }
}
