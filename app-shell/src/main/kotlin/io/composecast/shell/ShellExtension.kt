package io.composecast.shell

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import io.composecast.android.ComposeCastClient
import io.composecast.protocol.PublicApp

/** Intent contract between the Preview sticky notification and [ComposeCastActivity] (ADR 0064). */
object PreviewControls {
    const val ACTION_CONTROL = "io.composecast.shell.PREVIEW_CONTROL"
    const val EXTRA_ACTION = "io.composecast.shell.EXTRA_PREVIEW_ACTION"
    const val CONTROL_REFRESH = "refresh"
    const val CONTROL_EXTENSION = "extension"
    const val CONTROL_SETTINGS = "settings"
}

/**
 * An optional feature a library adds to the shell (T-079): an action in the Preview app's sticky
 * notification (ADR 0064) that opens the extension's own full-screen [Content]. The Preview app's
 * authoring chat (`app-authoring`) is one; the `io.composecast.app` plugin adds that library only
 * when `app.preview=true`, so branded apps have no extension and never declare or post
 * notifications. The shell knows no extension by name: it finds one through the manifest.
 *
 * An implementation declares itself in its library manifest
 * (`<meta-data android:name="io.composecast.shell.EXTENSION" android:value="<class name>"/>`),
 * has a public no-arg constructor and keeps it from R8 (consumer rules).
 */
interface ShellExtension {
    /** The extension's icon (24 dp vector). */
    @get:DrawableRes
    val icon: Int

    /** The extension's full label. */
    val label: String

    /** Short label for compact controls (e.g. a notification action button); defaults to [label]. */
    val shortLabel: String get() = label

    /** Whether the app currently has permission to show the Preview controls notification. */
    fun hasNotificationPermission(context: Context): Boolean = false

    /** Shows or updates the sticky Preview controls notification; returns false when blocked. */
    fun showControlsNotification(context: Context, subtitle: String): Boolean = false

    /** Cancels the sticky Preview controls notification. */
    fun cancelControlsNotification(context: Context) = Unit

    /**
     * Full-screen "Create app" flow (Preview app only): signs in if needed, creates an app on
     * [serverRootUrl] via `POST /admin/api/mobile/apps`, and invokes [onCreated] with the new
     * app's slug and updated public app list. No-op in branded apps.
     */
    @Composable
    fun CreateAppContent(
        serverRootUrl: String,
        onCreated: (slug: String, apps: List<PublicApp>) -> Unit,
        onClose: () -> Unit,
    ) = onClose()

    /**
     * The extension's screen, shown instead of the app until [onClose] (it handles system Back).
     * [serverRootUrl] is the server's root URL (for shared server-level auth/session), [appSlug]
     * is the active app slug (null = the server's default app), and [client] plays screens of the
     * active app.
     */
    @Composable
    fun Content(serverRootUrl: String, appSlug: String? = null, client: ComposeCastClient, onClose: () -> Unit)
}

/** Finds the [ShellExtension] declared in the merged manifest. */
internal object ShellExtensions {
    const val META_DATA = "io.composecast.shell.EXTENSION"

    /** The declared extension, or null when none is declared or it cannot be created (logged). */
    fun load(context: Context): ShellExtension? {
        val className = runCatching {
            context.packageManager.getApplicationInfo(context.packageName, PackageManager.GET_META_DATA)
                .metaData?.getString(META_DATA)
        }.getOrNull() ?: return null
        return runCatching {
            Class.forName(className).getDeclaredConstructor().newInstance() as ShellExtension
        }.onFailure { Log.e("ComposeCast", "Cannot create shell extension $className", it) }.getOrNull()
    }
}
