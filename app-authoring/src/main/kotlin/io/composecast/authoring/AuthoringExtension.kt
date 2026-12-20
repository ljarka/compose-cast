package io.composecast.authoring

import androidx.compose.runtime.Composable
import io.composecast.android.ComposeCastClient
import io.composecast.shell.ShellExtension

/**
 * The Preview app's authoring chat as a [ShellExtension] (T-079): the chat icon in the top app bar.
 * Created by app-shell from the manifest meta-data (public no-arg constructor, kept for R8).
 */
class AuthoringExtension : ShellExtension {
    override val icon: Int get() = R.drawable.ic_authoring_chat
    override val label: String get() = "Create screens with AI"

    @Composable
    override fun Content(serverRootUrl: String, appSlug: String?, client: ComposeCastClient, onClose: () -> Unit) =
        AuthoringScreen(serverRootUrl = serverRootUrl, appSlug = appSlug, client = client, onClose = onClose)
}
