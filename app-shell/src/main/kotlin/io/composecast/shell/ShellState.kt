package io.composecast.shell

import io.composecast.android.ComposeCastError
import io.composecast.protocol.PreviewIds
import io.composecast.protocol.PublicApp
import io.composecast.protocol.ScreenChrome
import io.composecast.protocol.ToolbarNavigation

/**
 * The shell's decisions without Android or Compose (T-056): which server and screen a launch or a
 * link opens, when Refresh re-reads the home screen, the top bar title and the error text. The
 * activity and [ComposeCastApp] only apply them; `ShellStateTest` covers them on the JVM.
 */

/** Open [screen] on top of the back stack; a new [seq] = a new request (the same draft scanned twice). */
internal data class OpenRequest(val screen: String, val seq: Int) {
    companion object {
        /** A link to [screen] arriving after [previous]: counts even when it names the same screen. */
        fun next(previous: OpenRequest?, screen: String) = OpenRequest(screen, (previous?.seq ?: 0) + 1)
    }
}

/**
 * Where the app starts: [serverUrl] (null = the Preview app shows the connect screen) and, from a
 * Preview link, a screen to open on top. [rememberServer] = the link's server, to store for next time.
 */
internal data class ShellLaunch(val serverUrl: String?, val openRequest: OpenRequest?, val rememberServer: String?) {
    companion object {
        /**
         * [restored] = the activity is recreated (rotation): the intent is the same link again and its
         * screen is already on the saved back stack, so it is not opened twice.
         */
        fun of(
            preview: Boolean,
            link: PreviewLink.Link?,
            restored: Boolean,
            storedServer: String?,
            configuredServer: String,
        ): ShellLaunch {
            if (!preview) return ShellLaunch(configuredServer, openRequest = null, rememberServer = null)
            val open = link?.screen?.takeUnless { restored }?.let { OpenRequest(it, 0) }
            return ShellLaunch(link?.serverUrl ?: storedServer, open, rememberServer = link?.serverUrl)
        }
    }
}

/** Shown under "Cannot reach …": where the server address comes from in this kind of app. */
internal fun unreachableHint(preview: Boolean) = if (preview) {
    "Check the server address (Change server)."
} else {
    "Check app.serverUrl in compose-cast.properties."
}

/**
 * Refresh / Retry / `reload:` at the only screen, which is the home screen: the server may have a
 * new home (published in the admin), so `/brand` is read again before reloading.
 */
internal fun reloadChecksHome(backStackSize: Int, currentScreen: String?, homeScreen: String?): Boolean =
    backStackSize == 1 && currentScreen != null && currentScreen == homeScreen

/** A linked screen opens once the home is known, and once per [OpenRequest.seq] (not again after a rotation). */
internal fun shouldOpen(request: OpenRequest?, handledSeq: Int, homeScreen: String?): Boolean =
    homeScreen != null && request != null && request.seq != handledSeq

/**
 * The top app bar title (T-043): the document's title; while loading the last one; on an error the
 * last one or [appName] — never the raw screen id. A draft preview (ADR 0030) is marked "Preview · …"
 * so it is not mistaken for the published screen.
 */
internal fun frameTitle(
    readyTitle: String?,
    isError: Boolean,
    lastTitle: String,
    appName: String,
    currentScreen: String?,
): String {
    val title = readyTitle ?: if (isError) lastTitle.ifEmpty { appName } else lastTitle
    val isPreview = currentScreen?.let(PreviewIds::isPreview) == true
    return if (isPreview) listOf("Preview", title).filter { it.isNotBlank() }.joinToString(" · ") else title
}

private const val HTTP_UNAUTHORIZED = 401

/** The error state's text for [error] while showing [screen] from [serverUrl]. */
internal fun errorText(error: ComposeCastError, screen: String?, serverUrl: String, unreachableHint: String): String =
    when (error) {
        is ComposeCastError.UpgradeRequired -> "Please update the app to continue."
        // T-101: the password changed while the app was open; connecting again asks for the new one.
        // The server answered (e.g. 404 unknown screen): not a connectivity problem.
        is ComposeCastError.Http -> if (error.statusCode == HTTP_UNAUTHORIZED) {
            "$serverUrl needs a new password. Connect to the server again."
        } else {
            "Server error ${error.statusCode} for screen '$screen'."
        }
        is ComposeCastError.Network -> "Cannot reach $serverUrl.\n$unreachableHint\n\n${error.message}"
    }

/**
 * The top app bar's navigation icon (T-086, ADR 0061): a catalog icon name, or null when there is
 * nothing to go back to or the screen asks for none (system Back still works).
 */
internal fun navigationIconName(canGoBack: Boolean, navigation: ToolbarNavigation): String? = when {
    !canGoBack || navigation == ToolbarNavigation.None -> null
    navigation == ToolbarNavigation.Close -> "close"
    else -> "arrow_back"
}

/**
 * Resolves the chrome to draw right now: the ready document's chrome, else the chrome previously
 * seen for [screenId] (so switching tabs between a toolbar screen and a hidden-toolbar screen
 * updates on the tap frame instead of flashing/resizing the previous tab's bar), else [last].
 */
internal fun shownChrome(
    screenId: String?,
    ready: ScreenChrome?,
    knownByScreen: Map<String, ScreenChrome>,
    last: ScreenChrome,
): ScreenChrome = ready ?: screenId?.let(knownByScreen::get) ?: last

/** A Preview control triggered from the sticky notification (ADR 0064), never drawn in the toolbar. */
internal enum class PreviewControlAction(val wire: String) {
    Refresh(PreviewControls.CONTROL_REFRESH),
    Extension(PreviewControls.CONTROL_EXTENSION),
    Settings(PreviewControls.CONTROL_SETTINGS),
    ;

    companion object {
        fun parse(raw: String?): PreviewControlAction? = entries.firstOrNull { it.wire == raw }
    }
}

/** One Preview control trigger from the notification; [seq] makes repeated taps (e.g. Refresh) count. */
internal data class PreviewControlRequest(val action: PreviewControlAction, val seq: Int) {
    companion object {
        fun next(previous: PreviewControlRequest?, action: PreviewControlAction) =
            PreviewControlRequest(action, (previous?.seq ?: 0) + 1)
    }
}

/** Subtitle of the Preview controls notification: active app (when multi-app) + server root URL. */
internal fun previewNotificationText(serverRootUrl: String, appSlug: String?, apps: List<PublicApp>): String {
    val appName = appSlug?.let { slug -> apps.firstOrNull { it.slug == slug }?.name ?: slug }
    return listOfNotNull(appName, serverRootUrl).joinToString(" · ")
}
