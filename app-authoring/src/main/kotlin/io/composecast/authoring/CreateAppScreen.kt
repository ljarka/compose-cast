package io.composecast.authoring

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import io.composecast.protocol.PublicApp
import io.ktor.http.HttpMethod
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private const val MAX_SLUG_LENGTH = 32
private val NON_SLUG_CHARS = Regex("[^a-z0-9]+")

internal suspend fun AuthoringApi.me(): MeResponse = call(HttpMethod.Get, "/me", MeResponse.serializer())

internal suspend fun AuthoringApi.createApp(slug: String, name: String, template: String? = null): CreatedAppResponse =
    call(
        HttpMethod.Post,
        "/apps",
        CreatedAppResponse.serializer(),
        buildJsonObject {
            put("slug", slug)
            put("name", name)
            template?.takeIf { it.isNotBlank() }?.let { put("template", it) }
        },
    )

/** Suggests a URL-safe app slug from a display [name] (lowercase ASCII letters, digits, hyphens). */
internal fun suggestAppSlug(name: String): String = name
    .lowercase()
    .replace(NON_SLUG_CHARS, "-")
    .trim('-')
    .take(MAX_SLUG_LENGTH)
    .trimEnd('-')

/** State and calls for creating an app from the Preview app's Settings / empty-server screen. */
internal class CreateAppController(
    val serverUrl: String,
    private val api: AuthoringApi,
    private val sessions: SessionStore,
    private val scope: CoroutineScope,
) {
    var session by mutableStateOf(sessions.get(serverUrl).also { api.token = it?.token })
        private set
    var role by mutableStateOf<String?>(null)
        private set
    var templates by mutableStateOf<List<AppTemplateEntry>>(emptyList())
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    val isAdmin: Boolean get() = role == null || role == "admin"

    fun loadMe() = run {
        val me = api.me()
        role = me.role
        templates = me.templates
    }

    fun login(email: String, password: String) = run {
        val result = api.login(email.trim(), password)
        session = Session(result.token, result.email).also { sessions.put(serverUrl, it) }
        role = result.role
        val me = api.me()
        role = me.role
        templates = me.templates
    }

    fun logout() = run {
        api.logout()
        signedOut()
    }

    fun create(slug: String, name: String, template: String?, onCreated: (String, List<PublicApp>) -> Unit) = run {
        val created = api.createApp(slug.trim().lowercase(), name.trim(), template?.takeIf { it.isNotBlank() })
        val apps = created.apps.ifEmpty {
            listOf(
                PublicApp(
                    slug = created.slug,
                    name = created.name,
                    default = created.default,
                    url = created.url.ifEmpty { "/${created.slug}" },
                ),
            )
        }
        onCreated(created.slug, apps)
    }

    fun dismissError() {
        error = null
    }

    private fun signedOut() {
        sessions.clear(serverUrl)
        api.token = null
        session = null
        role = null
        templates = emptyList()
    }

    private fun run(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                block()
            } catch (e: AuthoringException) {
                if (e.signedOut) signedOut()
                error = e.message
            } finally {
                busy = false
            }
        }
    }
}

/** Full-screen "Create app" flow opened from Preview Settings (above the app list) or an empty server. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CreateAppScreen(
    serverRootUrl: String,
    onCreated: (slug: String, apps: List<PublicApp>) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val api = remember(serverRootUrl) { AuthoringApi(serverRootUrl) }
    DisposableEffect(api) { onDispose { api.close() } }
    val controller = remember(api) { CreateAppController(serverRootUrl, api, TokenStore(context), scope) }
    BackHandler(onBack = onClose)

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(controller.error) {
        controller.error?.let {
            snackbar.showSnackbar(it)
            controller.dismissError()
        }
    }
    LaunchedEffect(controller.session) {
        if (controller.session != null && controller.role == null) controller.loadMe()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = frameBarColors(),
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(painterResource(R.drawable.ic_back), contentDescription = "Back")
                    }
                },
                title = {
                    Column {
                        Text("Create app", maxLines = 1)
                        Text(serverRootUrl, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                    }
                },
                actions = {
                    if (controller.session != null) {
                        IconButton(onClick = controller::logout, enabled = !controller.busy) {
                            Icon(painterResource(R.drawable.ic_logout), contentDescription = "Sign out")
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        val modifier = Modifier.fillMaxSize().padding(padding).imePadding()
        val session = controller.session
        when {
            session == null -> LoginForm(serverRootUrl, controller.busy, modifier, controller::login)
            !controller.isAdmin -> AdminRequired(session.email, controller.busy, modifier, controller::logout)
            else -> CreateAppForm(controller, modifier) { slug, name, template ->
                controller.create(slug, name, template, onCreated)
            }
        }
    }
}

@Composable
private fun AdminRequired(email: String, busy: Boolean, modifier: Modifier, onLogout: () -> Unit) {
    Column(modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            "Only a server admin can create apps. You are signed in as $email.",
            style = MaterialTheme.typography.bodyLarge,
        )
        OutlinedButton(onClick = onLogout, enabled = !busy) { Text("Sign out") }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CreateAppForm(
    controller: CreateAppController,
    modifier: Modifier,
    onCreate: (slug: String, name: String, template: String?) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    var slug by rememberSaveable { mutableStateOf("") }
    var slugEdited by rememberSaveable { mutableStateOf(false) }
    var template by rememberSaveable { mutableStateOf("") }

    Column(modifier.verticalScroll(rememberScrollState())) {
        if (controller.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            OutlinedTextField(
                value = name,
                onValueChange = {
                    name = it
                    if (!slugEdited) slug = suggestAppSlug(it)
                },
                label = { Text("App name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("create-app:name"),
            )
            OutlinedTextField(
                value = slug,
                onValueChange = {
                    slugEdited = true
                    slug = it.lowercase()
                },
                label = { Text("Slug (a–z, 0–9, -)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("create-app:slug"),
            )
            if (controller.templates.isNotEmpty()) {
                Text("Template", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterChip(
                        selected = template.isEmpty(),
                        onClick = { template = "" },
                        label = { Text("Empty") },
                    )
                    controller.templates.forEach { entry ->
                        FilterChip(
                            selected = template == entry.id,
                            onClick = { template = entry.id },
                            label = { Text(entry.name) },
                        )
                    }
                }
            }
            Button(
                onClick = { onCreate(slug, name, template.ifEmpty { null }) },
                enabled = !controller.busy && name.isNotBlank() && slug.isNotBlank(),
                modifier = Modifier.fillMaxWidth().testTag("create-app:submit"),
            ) { Text(if (controller.busy) "Creating…" else "Create app") }
            Text(
                "Creates the app on this server and switches compose-cast Preview to it.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
