package io.composecast.shell

/*
 * The native chrome around the screens (T-086, ADR 0061, ADR 0064): the screen's top app bar
 * (100% controlled by the server/admin panel: navigation icon, title and toolbar actions), the
 * server's bottom navigation, and the status bar icons.
 */

import android.app.Activity
import android.util.Log
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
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
 * The screen's top app bar (T-086, ADR 0061, ADR 0064): navigation icon, title and toolbar actions
 * driven entirely by the server/admin panel (Preview controls live in [PreviewNotification]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FrameTopBar(
    title: String,
    chrome: ScreenChrome,
    navigator: ComposeCastNavigator,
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

/**
 * The shown screen's chrome: remembered per screen id so switching tabs between toolbar and
 * hidden-toolbar screens updates on the tap frame instead of keeping the previous tab's toolbar
 * while loading (and snapping/resizing after the screen arrives).
 */
@Composable
internal fun rememberShownChrome(screenId: String?, ready: ScreenDocument?): ScreenChrome {
    val byScreen = remember { mutableMapOf<String, ScreenChrome>() }
    var last by remember { mutableStateOf(ScreenChrome.DEFAULT) }
    if (ready != null) {
        byScreen[ready.id] = ready.chrome
        last = ready.chrome
    }
    return shownChrome(screenId, ready?.chrome, byScreen, last)
}

/** The shown screen's title, remembered per screen id alongside [rememberShownChrome]. */
@Composable
internal fun rememberShownTitle(screenId: String?, ready: ScreenDocument?, isError: Boolean, appName: String): String {
    val byScreen = remember { mutableMapOf<String, String>() }
    var last by rememberSaveable { mutableStateOf("") }
    if (ready != null) {
        byScreen[ready.id] = ready.title
        last = ready.title
    }
    return frameTitle(
        readyTitle = ready?.title ?: screenId?.let(byScreen::get),
        isError = isError,
        lastTitle = last,
        appName = appName,
        currentScreen = screenId,
    )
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

/**
 * Translucent floating fallback menu shown only in the Preview app when notification permission is
 * denied/disabled (ADR 0064), keeping the server-controlled toolbar completely untouched.
 */
@Composable
internal fun PreviewFallbackMenu(
    onRefresh: () -> Unit,
    extension: ShellExtension?,
    onOpenExtension: () -> Unit,
    onOpenSettings: () -> Unit,
    onEnableNotifications: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        Surface(
            onClick = { open = true },
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = FALLBACK_SURFACE_ALPHA),
            contentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = FALLBACK_CONTENT_ALPHA),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = FALLBACK_BORDER_ALPHA)),
            shadowElevation = 2.dp,
            modifier = Modifier.size(44.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                ChromeIcon("more_vert", "Preview controls")
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("Refresh") },
                leadingIcon = { Icon(painterResource(R.drawable.ic_refresh), contentDescription = null) },
                onClick = {
                    open = false
                    onRefresh()
                },
            )
            if (extension != null) {
                DropdownMenuItem(
                    text = { Text(extension.label) },
                    leadingIcon = { Icon(painterResource(extension.icon), contentDescription = null) },
                    onClick = {
                        open = false
                        onOpenExtension()
                    },
                )
            }
            DropdownMenuItem(
                text = { Text("Settings") },
                leadingIcon = { Icon(painterResource(R.drawable.ic_settings), contentDescription = null) },
                onClick = {
                    open = false
                    onOpenSettings()
                },
            )
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text("Enable notification") },
                leadingIcon = { ChromeIcon("notifications", "") },
                onClick = {
                    open = false
                    onEnableNotifications()
                },
            )
        }
    }
}

private const val FALLBACK_SURFACE_ALPHA = 0.72f
private const val FALLBACK_CONTENT_ALPHA = 0.85f
private const val FALLBACK_BORDER_ALPHA = 0.55f
