package io.composecast.shell

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Bundle
import android.util.Log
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
import io.composecast.android.ComposeCastConfig
import io.composecast.android.ComposeCastError
import io.composecast.android.ComposeCastFlow
import io.composecast.android.ComposeCastUiState
import io.composecast.android.rememberComposeCastNavigator
import io.composecast.protocol.Action
import io.composecast.protocol.PreviewIds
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ComposeCastApp(
    client: ComposeCastClient,
    serverUrl: String,
    unreachableHint: String,
    onChangeServer: (() -> Unit)?,
    openRequest: OpenRequest?,
    onOpenUrl: (String) -> Boolean,
    extension: ShellExtension? = null,
) {
    // The back stack, its saving, system Back, fetching, live screens and action defaults live in
    // sdk-android's public API (T-060, ADR 0035); the shell adds the frame around it.
    val navigator = rememberComposeCastNavigator(startScreen = null)
    var homeScreen by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val syncHome: (Boolean) -> Unit = { reloadIfSame ->
        scope.launch { homeScreen = syncHomeScreen(client, navigator, homeScreen, reloadIfSame) }
    }
    LaunchedEffect(Unit) { syncHome(false) }
    OnResumeEffect { if (navigator.current != null) syncHome(false) }

    // A linked screen (draft preview) opens on top; rememberSaveable: not again after a rotation.
    var handledRequest by rememberSaveable { mutableIntStateOf(-1) }
    LaunchedEffect(openRequest, homeScreen) {
        val request = openRequest
        if (request == null || !shouldOpen(request, handledRequest, homeScreen)) return@LaunchedEffect
        handledRequest = request.seq
        navigator.navigate(request.screen)
    }
    val snackbar = remember { SnackbarHostState() }

    var showExtension by rememberSaveable { mutableStateOf(false) }
    if (showExtension && extension != null) {
        extension.Content(serverUrl, client) { showExtension = false.also { syncHome(false) } }
        return
    }

    var showSettings by rememberSaveable { mutableStateOf(false) }
    if (showSettings && onChangeServer != null) {
        PreviewSettingsScreen(
            serverUrl = serverUrl,
            onBack = { showSettings = false },
            onChangeServer = onChangeServer,
        )
        return
    }
    var state by remember { mutableStateOf<ComposeCastUiState>(ComposeCastUiState.Loading) }
    val ready = (state as? ComposeCastUiState.Ready)?.screen
    var lastTitle by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(ready) { ready?.title?.let { lastTitle = it } }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = frameTopAppBarColors(),
                title = {
                    Text(
                        frameTitle(
                            readyTitle = ready?.title,
                            isError = state is ComposeCastUiState.Error,
                            lastTitle = lastTitle,
                            appName = stringResource(R.string.app_name),
                            currentScreen = navigator.current?.screen,
                        ),
                    )
                },
                actions = {
                    FrameActions(
                        // Live screens update themselves (T-047): no refresh button.
                        onRefresh = if (ready?.liveEveryMs == null) ({ syncHome(true) }) else null,
                        extension = extension,
                        onOpenExtension = { showExtension = true },
                        onOpenSettings = if (onChangeServer != null) ({ showSettings = true }) else null,
                    )
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        ComposeCastFlow(
            client = client,
            navigator = navigator,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            onAction = { action ->
                when (action) {
                    Action.Reload -> syncHome(true).let { true }
                    is Action.Track -> true // analytics hook
                    is Action.Custom -> true.also {
                        scope.launch { snackbar.showSnackbar("Custom: ${action.payload}") }
                    }
                    else -> false // Navigate, OpenUrl: the flow's defaults; Toggle/Show/Hide run on the device
                }
            },
            onOpenUrl = { url ->
                if (!onOpenUrl(url)) scope.launch { snackbar.showSnackbar("No app can open $url") }
            },
            onStateChanged = { state = it },
            loading = { CircularProgressIndicator() },
            error = { error, _ ->
                ErrorState(errorText(error, navigator.current?.screen, serverUrl, unreachableHint)) { syncHome(true) }
            },
        )
    }
}

/** Runs [onResume] whenever the host lifecycle enters `ON_RESUME`. */
@Composable
private fun OnResumeEffect(onResume: () -> Unit) {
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
    navigator: io.composecast.android.ComposeCastNavigator,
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

private suspend fun fetchHome(client: ComposeCastClient): String? = runCatching {
    client.getBrand().homeScreen?.takeIf { it.isNotBlank() } ?: "main"
}.onFailure { e ->
    Log.w("ComposeCast", "Failed to fetch /brand for home screen", e)
}.getOrNull()

/** The top app bar's icons: Refresh, the Preview app's extension (T-079), Settings; null = not shown. */
@Composable
private fun FrameActions(
    onRefresh: (() -> Unit)?,
    extension: ShellExtension?,
    onOpenExtension: () -> Unit,
    onOpenSettings: (() -> Unit)?,
) {
    if (onRefresh != null) {
        IconButton(onClick = onRefresh) {
            Icon(painterResource(R.drawable.ic_refresh), contentDescription = "Refresh")
        }
    }
    if (extension != null) {
        IconButton(onClick = onOpenExtension) {
            Icon(painterResource(extension.icon), contentDescription = extension.label)
        }
    }
    if (onOpenSettings != null) {
        IconButton(onClick = onOpenSettings) {
            Icon(painterResource(R.drawable.ic_settings), contentDescription = "Settings")
        }
    }
}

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
private fun PreviewSettingsScreen(serverUrl: String, onBack: () -> Unit, onChangeServer: () -> Unit) {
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
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Connected server", style = MaterialTheme.typography.labelLarge)
            Text(serverUrl, style = MaterialTheme.typography.bodyLarge)
            Button(onClick = onChangeServer) { Text("Change server") }
        }
    }
}
