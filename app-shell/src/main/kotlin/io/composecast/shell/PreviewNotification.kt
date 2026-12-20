package io.composecast.shell

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * Parses intents from the Preview sticky notification and wires its foreground lifecycle in
 * `app-shell` (ADR 0064). Actual notification posting lives in `app-authoring` (which declares
 * `POST_NOTIFICATIONS` and is included only when `app.preview=true`), so branded apps never contain
 * notification posting bytecode or permissions.
 */
internal object PreviewNotification {
    fun parseAction(intent: Intent?): PreviewControlAction? =
        intent?.takeIf { it.action == PreviewControls.ACTION_CONTROL }
            ?.let { PreviewControlAction.parse(it.getStringExtra(PreviewControls.EXTRA_ACTION)) }

    fun settingsIntent(context: Context): Intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    }
}

/**
 * Keeps the Preview app's sticky controls notification posted **only while in the foreground**
 * (`ON_START`–`ON_STOP`): requests `POST_NOTIFICATIONS` once on Android 13+, re-posts on resume
 * (restoring after a swipe on Android 14+), cancels on `ON_STOP` / disconnect, and reports
 * [onBlocked] when notifications are denied (or no extension is loaded) so the translucent UI
 * fallback can take over.
 */
@Composable
internal fun PreviewNotificationEffect(
    controls: PreviewAppControls,
    extension: ShellExtension?,
    onBlocked: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val subtitle = previewNotificationText(controls.serverRootUrl, controls.appSlug, controls.apps)
    var requested by rememberSaveable { mutableStateOf(false) }
    val post = {
        val shown = extension?.showControlsNotification(context, subtitle) == true
        onBlocked(!shown)
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) post() else onBlocked(true)
    }
    LaunchedEffect(subtitle, extension) {
        if (extension == null) {
            onBlocked(true)
        } else if (extension.hasNotificationPermission(context)) {
            post()
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !requested) {
            requested = true
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            onBlocked(true)
        }
    }
    DisposableEffect(lifecycleOwner, subtitle, extension) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> {
                    if (extension?.hasNotificationPermission(context) == true) {
                        post()
                    } else if (requested || extension == null) {
                        onBlocked(true)
                    }
                }
                Lifecycle.Event.ON_STOP -> extension?.cancelControlsNotification(context)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            extension?.cancelControlsNotification(context)
        }
    }
}
