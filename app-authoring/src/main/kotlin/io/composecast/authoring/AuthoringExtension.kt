package io.composecast.authoring

import android.content.Context
import androidx.compose.runtime.Composable
import io.composecast.android.ComposeCastClient
import io.composecast.protocol.PublicApp
import io.composecast.shell.ShellExtension

/**
 * The Preview app's authoring chat as a [ShellExtension] (T-079, ADR 0064): opened from the
 * Preview app's sticky notification. Created by app-shell from the manifest meta-data (public
 * no-arg constructor, kept for R8).
 */
class AuthoringExtension : ShellExtension {
    override val icon: Int get() = R.drawable.ic_authoring_chat
    override val label: String get() = "Create screens with AI"
    override val shortLabel: String get() = "Create with AI"

    override fun hasNotificationPermission(context: Context): Boolean =
        PreviewControlsNotification.hasPermission(context)

    override fun showControlsNotification(context: Context, subtitle: String): Boolean =
        PreviewControlsNotification.show(context, subtitle, icon, shortLabel)

    override fun cancelControlsNotification(context: Context) = PreviewControlsNotification.cancel(context)

    @Composable
    override fun CreateAppContent(
        serverRootUrl: String,
        onCreated: (slug: String, apps: List<PublicApp>) -> Unit,
        onClose: () -> Unit,
    ) = CreateAppScreen(serverRootUrl = serverRootUrl, onCreated = onCreated, onClose = onClose)

    @Composable
    override fun Content(serverRootUrl: String, appSlug: String?, client: ComposeCastClient, onClose: () -> Unit) =
        AuthoringScreen(serverRootUrl = serverRootUrl, appSlug = appSlug, client = client, onClose = onClose)
}
