package io.composecast.shell

/*
 * The native chrome around the screens (T-086, ADR 0061): the screen's top app bar (navigation
 * icon, title, the screen's actions, then the shell's controls), the server's bottom navigation, the
 * Preview app's floating controls for screens without a toolbar, and the status bar icons.
 */

import android.app.Activity
import android.util.Log
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.core.view.WindowCompat
import io.composecast.android.ComposeCastClient
import io.composecast.android.ComposeCastIcons
import io.composecast.android.ComposeCastNavigator
import io.composecast.android.ComposeCastTabs
import io.composecast.android.ScreenDocument
import io.composecast.protocol.Action
import io.composecast.protocol.ScreenChrome
import kotlinx.coroutines.CancellationException

/**
 * The screen's top app bar (T-086, ADR 0061): its navigation icon, title and actions, then the
 * shell's own controls (as icons, or in an overflow menu next to the screen's actions).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FrameTopBar(
    title: String,
    chrome: ScreenChrome,
    navigator: ComposeCastNavigator,
    frame: FrameControls,
    onToolbarAction: (Action) -> Unit,
) {
    TopAppBar(
        colors = frameTopAppBarColors(),
        navigationIcon = {
            navigationIconName(navigator.canGoBack, chrome.toolbar.navigation)?.let { name ->
                IconButton(onClick = { navigator.pop() }) {
                    ChromeIcon(name, if (name == "close") "Close" else "Back")
                }
            }
        },
        title = { Text(title, maxLines = 1) },
        actions = {
            chrome.toolbar.actions.forEach { item ->
                IconButton(onClick = { onToolbarAction(item.action) }) { ChromeIcon(item.icon, item.label) }
            }
            if (frameActionsInOverflow(chrome.toolbar.actions.size)) {
                FrameMenu(frame) { ChromeIcon("more_vert", "More") }
            } else {
                FrameActions(frame)
            }
        },
    )
}

/** Reloads `/navigation` (Refresh, back from the background): a changed bar shows at once; errors keep it. */
internal suspend fun refreshNavigation(client: ComposeCastClient, tabs: ComposeCastTabs) {
    runCatching { client.getNavigation() }
        .onSuccess { tabs.update(it) }
        .onFailure { e -> if (e is CancellationException) throw e else Log.w("ComposeCast", "No navigation", e) }
}

/** The server's bottom navigation (T-086): one item per tab; the selected tab again = its first screen. */
@Composable
internal fun FrameNavigationBar(tabs: ComposeCastTabs) {
    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
        tabs.items.forEach { item ->
            NavigationBarItem(
                selected = item.id == tabs.selectedId,
                onClick = { tabs.select(item.id) },
                icon = { ComposeCastIcons.vector(item.icon)?.let { Icon(it, contentDescription = null) } },
                label = { Text(item.label, maxLines = 1) },
                colors = NavigationBarItemDefaults.colors(
                    indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                    selectedIconColor = MaterialTheme.colorScheme.onSurface,
                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                ),
            )
        }
    }
}

/** A catalog icon (ADR 0061); its label as text when this app does not know the name (a newer server). */
@Composable
internal fun ChromeIcon(name: String, label: String) {
    val vector = ComposeCastIcons.vector(name)
    if (vector != null) Icon(vector, contentDescription = label) else Text(label)
}

/** The shown screen's chrome; while the next one loads (or fails) the bars stay as the last screen had them. */
@Composable
internal fun rememberShownChrome(ready: ScreenDocument?): ScreenChrome {
    var last by remember { mutableStateOf(ScreenChrome.DEFAULT) }
    LaunchedEffect(ready) { ready?.let { last = it.chrome } }
    return ready?.chrome ?: last
}

/**
 * Status bar icons dark or light for what is [under] them: the top app bar, or the screen itself when
 * it hides its toolbar (T-086). Leaving (settings, the authoring chat) restores the toolbar's [default].
 */
@Composable
internal fun StatusBarIcons(under: Color, default: Color) {
    val view = LocalView.current
    val window = (view.context as? Activity)?.window ?: return
    val light = under.luminance() > 0.5f
    val lightByDefault = default.luminance() > 0.5f
    DisposableEffect(light, lightByDefault) {
        val controller = WindowCompat.getInsetsController(window, view)
        controller.isAppearanceLightStatusBars = light
        onDispose { controller.isAppearanceLightStatusBars = lightByDefault }
    }
}

/** The shell's own controls: Refresh, the Preview app's extension (T-079), Settings; null = not shown. */
internal class FrameControls(
    val onRefresh: (() -> Unit)?,
    val extension: ShellExtension?,
    val onOpenExtension: () -> Unit,
    val onOpenSettings: (() -> Unit)?,
)

/** The shell's controls as top app bar icons. */
@Composable
internal fun FrameActions(frame: FrameControls) {
    frame.onRefresh?.let { onRefresh ->
        IconButton(onClick = onRefresh) {
            Icon(painterResource(R.drawable.ic_refresh), contentDescription = "Refresh")
        }
    }
    frame.extension?.let { extension ->
        IconButton(onClick = frame.onOpenExtension) {
            Icon(painterResource(extension.icon), contentDescription = extension.label)
        }
    }
    frame.onOpenSettings?.let { onOpenSettings ->
        IconButton(onClick = onOpenSettings) {
            Icon(painterResource(R.drawable.ic_settings), contentDescription = "Settings")
        }
    }
}

/**
 * The shell's controls in a menu behind [icon]: the toolbar's overflow next to the screen's own
 * actions, or (Preview app, screen without a toolbar) a small floating button. Nothing to show = nothing.
 */
@Composable
internal fun FrameMenu(frame: FrameControls, floating: Boolean = false, icon: @Composable () -> Unit) {
    val entries = buildList {
        frame.onRefresh?.let { add("Refresh" to it) }
        frame.extension?.let { add(it.label to frame.onOpenExtension) }
        frame.onOpenSettings?.let { add("Settings" to it) }
    }
    if (entries.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    Box {
        if (floating) {
            SmallFloatingActionButton(
                onClick = { open = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) { icon() }
        } else {
            IconButton(onClick = { open = true }) { icon() }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            entries.forEach { (label, onClick) ->
                DropdownMenuItem(text = { Text(label) }, onClick = {
                    open = false
                    onClick()
                })
            }
        }
    }
}

/** [StatusBarIcons] for [chrome]: over the top app bar, or over the screen when it hides its toolbar. */
@Composable
internal fun ChromeStatusBar(chrome: ScreenChrome) {
    val colors = MaterialTheme.colorScheme
    val toolbarColor = if (isSystemInDarkTheme()) colors.surface else colors.primary
    StatusBarIcons(
        under = if (chrome.toolbar.hidden) colors.background else toolbarColor,
        default = toolbarColor,
    )
}
