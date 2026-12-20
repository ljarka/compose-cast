package io.composecast.shell

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import io.composecast.android.ComposeCastClient

/**
 * An optional feature a library adds to the shell (T-079): an icon in the top app bar that opens
 * the extension's own full-screen [Content]. The Preview app's authoring chat (`app-authoring`) is
 * one; the `io.composecast.app` plugin adds that library only when `app.preview=true`, so branded
 * apps have no extension. The shell knows no extension by name: it finds one through the manifest.
 *
 * An implementation declares itself in its library manifest
 * (`<meta-data android:name="io.composecast.shell.EXTENSION" android:value="<class name>"/>`),
 * has a public no-arg constructor and keeps it from R8 (consumer rules).
 */
interface ShellExtension {
    /** The top app bar icon (24 dp vector). */
    @get:DrawableRes
    val icon: Int

    /** The icon's content description. */
    val label: String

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
