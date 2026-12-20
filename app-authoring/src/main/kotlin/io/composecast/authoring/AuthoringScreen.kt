package io.composecast.authoring

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.composecast.android.ComposeCastClient
import io.composecast.android.ComposeCastScreen
import io.composecast.android.ComposeCastView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The authoring chat (T-079): sign in → screens → chat about one screen, with its draft shown as a
 * real Remote Compose preview. One [AuthoringController] per server.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AuthoringScreen(
    serverRootUrl: String,
    appSlug: String? = null,
    client: ComposeCastClient,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val api = remember(serverRootUrl, appSlug) { AuthoringApi(serverRootUrl, appSlug = appSlug) }
    DisposableEffect(api) { onDispose { api.close() } }
    val controller = remember(api) { AuthoringController(serverRootUrl, api, TokenStore(context), scope) }
    var fullPreview by remember { mutableStateOf<PreviewTarget?>(null) }

    val chat = controller.chat
    val target = fullPreview
    if (target != null && chat != null) {
        FullPreview(chat, target, controller, client, onBack = { fullPreview = null })
        return
    }
    var editedBrand by remember { mutableStateOf<BrandColors?>(null) }
    val closeBrand = {
        editedBrand = null
        controller.openBrand(false)
    }
    val brandOpen = controller.brandOpen && chat == null
    BackHandler {
        when {
            brandOpen -> closeBrand()
            chat != null -> controller.closeChat()
            else -> onClose()
        }
    }

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(controller.error) {
        controller.error?.let {
            snackbar.showSnackbar(it)
            controller.dismiss(error = true)
        }
    }
    LaunchedEffect(controller.notice) {
        controller.notice?.let {
            snackbar.showSnackbar(it)
            controller.dismiss(notice = true)
        }
    }
    Scaffold(
        topBar = {
            AuthoringTopBar(
                serverUrl = controller.appName?.let { "$it · $serverRootUrl" } ?: serverRootUrl,
                controller = controller,
                chat = chat,
                brandOpen = brandOpen,
                editedBrand = editedBrand,
                onBack = {
                    when {
                        brandOpen -> closeBrand()
                        chat != null -> controller.closeChat()
                        else -> onClose()
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        val modifier = Modifier
            .fillMaxSize()
            .padding(padding)
            .imePadding()
        when {
            controller.session == null -> LoginForm(serverRootUrl, controller.busy, modifier, controller::login)
            brandOpen -> BrandColorsScreen(controller, editedBrand, { editedBrand = it }, modifier)
            chat == null -> ScreenList(controller, appSlug, modifier)
            else -> ChatView(chat, controller, appSlug, client, modifier, onOpenPreview = { fullPreview = it })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AuthoringTopBar(
    serverUrl: String,
    controller: AuthoringController,
    chat: ChatState?,
    brandOpen: Boolean,
    editedBrand: BrandColors?,
    onBack: () -> Unit,
) {
    TopAppBar(
        colors = frameBarColors(),
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(painterResource(R.drawable.ic_back), contentDescription = "Back")
            }
        },
        title = {
            Column {
                Text(chat?.title ?: if (brandOpen) "Brand colors" else "Create screens with AI", maxLines = 1)
                // Like a coding-agent chat: what you work on, under the title.
                Text(
                    chat?.let { "${it.screenId} · ${statusText(it.status)}" } ?: serverUrl,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                )
            }
        },
        actions = {
            val brand = controller.brand
            if (brandOpen && brand?.canEdit == true && editedBrand != null) {
                TextButton(
                    onClick = { controller.saveBrand(editedBrand) },
                    enabled = !controller.busy && editedBrand != brand.colors && editedBrand.problemRoles().isEmpty(),
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = LocalContentColor.current,
                        disabledContentColor = LocalContentColor.current.copy(alpha = DISABLED_ALPHA),
                    ),
                    modifier = Modifier.testTag("brand:save"),
                ) { Text("Save") }
            } else if (controller.session != null && chat == null && !brandOpen) {
                IconButton(onClick = controller::logout) {
                    Icon(painterResource(R.drawable.ic_logout), contentDescription = "Sign out")
                }
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun frameBarColors() = if (isSystemInDarkTheme()) {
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

@Composable
internal fun LoginForm(serverUrl: String, busy: Boolean, modifier: Modifier, onLogin: (String, String) -> Unit) {
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") } // never saved into the instance state
    Column(modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Sign in with your admin panel account of", style = MaterialTheme.typography.bodyMedium)
        Text(serverUrl, style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            value = email,
            onValueChange = { email = it },
            label = { Text("E-mail") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            modifier = Modifier.fillMaxWidth().testTag("authoring:email"),
        )
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Password") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth().testTag("authoring:password"),
        )
        Button(
            onClick = { onLogin(email, password) },
            enabled = !busy && email.isNotBlank() && password.isNotEmpty(),
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (busy) "Signing in…" else "Sign in") }
        Text(
            "Editors and admins can create and publish screens. The AI only saves drafts; " +
                "nothing goes live until you tap Publish.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun ScreenList(controller: AuthoringController, appSlug: String?, modifier: Modifier) {
    LaunchedEffect(controller) { if (controller.screens == null) controller.loadScreens() }
    var creating by rememberSaveable { mutableStateOf(false) }
    var removing by remember { mutableStateOf<ScreenEntry?>(null) }
    val screens = controller.screens.orEmpty()
    val listState = rememberLazyListState()
    val firstNewId = screens.firstOrNull()?.takeIf { it.isNew }?.id
    // LazyColumn keeps its scroll anchor on the old first key when items are prepended; scroll back to show new ones.
    LaunchedEffect(firstNewId) {
        if (firstNewId != null) listState.scrollToItem(0)
    }
    Column(modifier) {
        if (controller.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (!controller.canEditApp) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth().testTag("authoring:readonly"),
            ) {
                Text(
                    "Read-only access to ${controller.appName ?: appSlug ?: "this app"}.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        } else {
            ListItem(
                headlineContent = { Text("New screen") },
                supportingContent = { Text("Describe it to the AI") },
                leadingContent = { Icon(painterResource(R.drawable.ic_add), contentDescription = null) },
                modifier = Modifier.clickable { creating = true },
            )
        }
        ListItem(
            headlineContent = { Text("Brand colors") },
            supportingContent = { Text("Light and dark colors of every screen") },
            leadingContent = { Icon(painterResource(R.drawable.ic_palette), contentDescription = null) },
            modifier = Modifier.clickable { controller.openBrand() }.testTag("authoring:brand"),
        )
        HorizontalDivider()
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            items(screens, key = { it.id }) { screen ->
                ScreenListRow(
                    screen = screen,
                    busy = controller.busy,
                    onOpen = { controller.open(screen.id) },
                    onSetHome = { controller.setHome(screen.id) },
                    onRemove = { removing = screen },
                )
            }
        }
    }
    if (creating) {
        NewScreenDialog(
            onDismiss = { creating = false },
            onCreate = { id, title ->
                creating = false
                controller.createScreen(id, title)
            },
        )
    }
    removing?.let { target ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove screen?") },
            text = {
                Text(
                    "Remove “${target.title}” (${target.id})? " +
                        "Its draft, live version and chat history will be deleted.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    controller.deleteScreen(target.id)
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ScreenListRow(
    screen: ScreenEntry,
    busy: Boolean,
    onOpen: () -> Unit,
    onSetHome: () -> Unit,
    onRemove: () -> Unit,
) {
    var menuOpen by remember(screen.id) { mutableStateOf(false) }
    val subtitle = if (screen.isNew) {
        "${screen.id} · empty, tap to design"
    } else {
        "${screen.id} · ${statusText(screen.status)}"
    }
    ListItem(
        headlineContent = { Text(screen.title) },
        supportingContent = { Text(subtitle) },
        colors = if (screen.isNew) {
            ListItemDefaults.colors(
                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = NEW_ROW_ALPHA),
            )
        } else {
            ListItemDefaults.colors()
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (screen.isNew) {
                    StatusPill(
                        text = "New",
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                if (screen.home) {
                    StatusPill(
                        text = "Home",
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
                Box {
                    IconButton(onClick = { menuOpen = true }, enabled = !busy) {
                        Icon(painterResource(R.drawable.ic_more_vert), contentDescription = "Screen actions")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Set home") },
                            enabled = !screen.home && screen.status != "unpublished",
                            onClick = {
                                menuOpen = false
                                onSetHome()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Remove") },
                            enabled = !screen.home,
                            onClick = {
                                menuOpen = false
                                onRemove()
                            },
                        )
                    }
                }
            }
        },
        modifier = Modifier.clickable(onClick = onOpen),
    )
}

@Composable
private fun StatusPill(text: String, containerColor: Color, contentColor: Color) {
    Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.padding(end = 4.dp),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun NewScreenDialog(onDismiss: () -> Unit, onCreate: (String, String) -> Unit) {
    var id by rememberSaveable { mutableStateOf("") }
    var title by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New screen") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = id,
                    onValueChange = { id = it.lowercase() },
                    label = { Text("Id (a–z, 0–9, - and _)") },
                    singleLine = true,
                )
                OutlinedTextField(value = title, onValueChange = {
                    title = it
                }, label = { Text("Title") }, singleLine = true)
            }
        },
        confirmButton = { TextButton(onClick = { onCreate(id, title) }, enabled = id.isNotBlank()) { Text("Create") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ChatView(
    chat: ChatState,
    controller: AuthoringController,
    appSlug: String?,
    client: ComposeCastClient,
    modifier: Modifier,
    onOpenPreview: (PreviewTarget) -> Unit,
) {
    Column(modifier) {
        ChatTranscript(chat, controller, client, onOpenPreview, Modifier.weight(1f))
        if (controller.canEditApp) {
            MessageInput(controller)
        } else {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth().testTag("authoring:readonly"),
            ) {
                Text(
                    "Read-only access to ${controller.appName ?: appSlug ?: "this app"}.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        }
    }
}

/**
 * The message field as a rounded box at the bottom, the send button inside it (like opencode), and
 * (T-083) a button to pick an inspiration image, shown above the text until it is sent.
 */
@Composable
private fun MessageInput(controller: AuthoringController) {
    val busy = controller.busy
    val attachment = controller.attachment
    var text by rememberSaveable { mutableStateOf("") }
    val keyboard = LocalSoftwareKeyboardController.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // The system photo picker: no storage permission needed.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching { withContext(Dispatchers.IO) { loadChatImage(context.contentResolver, uri) } }
                    .onSuccess(controller::attach)
                    .onFailure { controller.showError("Could not read the image.") }
            }
        }
    }
    LaunchedEffect(controller.unsent) { controller.unsent?.let { text = it } }
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Column {
            if (attachment != null) {
                AttachmentPreview(attachment, enabled = !busy, onRemove = { controller.attach(null) })
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 6.dp, end = 6.dp)) {
                IconButton(
                    onClick = {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    enabled = !busy,
                    modifier = Modifier.testTag("authoring:attach"),
                ) { Icon(painterResource(R.drawable.ic_add_photo), contentDescription = "Add an inspiration image") }
                BasicTextField(
                    value = text,
                    onValueChange = { text = it },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    maxLines = 5,
                    modifier = Modifier.weight(1f).padding(vertical = 16.dp).testTag("authoring:message"),
                    decorationBox = { field ->
                        if (text.isEmpty()) {
                            Text(
                                when {
                                    busy -> "The AI is working…"
                                    attachment != null -> "What to take from the image?"
                                    else -> "Describe a change"
                                },
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        field()
                    },
                )
                FilledIconButton(
                    onClick = {
                        controller.send(text)
                        text = ""
                        keyboard?.hide() // the answer and the preview need the room
                    },
                    enabled = !busy && (text.isNotBlank() || attachment != null),
                ) { Icon(painterResource(R.drawable.ic_send), contentDescription = "Send") }
            }
        }
    }
}

/** The picked image above the text, with a button to take it away again. */
@Composable
private fun AttachmentPreview(image: ChatImage, enabled: Boolean, onRemove: () -> Unit) {
    val bitmap = remember(image) { BitmapFactory.decodeByteArray(image.bytes, 0, image.bytes.size)?.asImageBitmap() }
    Box(Modifier.padding(start = 12.dp, top = 12.dp).testTag("authoring:attachment")) {
        if (bitmap != null) {
            Image(
                bitmap,
                contentDescription = "Inspiration image",
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(72.dp).clip(RoundedCornerShape(12.dp)),
            )
        }
        FilledIconButton(
            onClick = onRemove,
            enabled = enabled,
            modifier = Modifier.align(Alignment.TopEnd).offset(x = 8.dp, y = (-8).dp).size(24.dp),
        ) { Icon(painterResource(R.drawable.ic_close), "Remove the image", Modifier.size(16.dp)) }
    }
}

/** One version of the screen on the whole phone: a turn's RC document, or the screen as it is now. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FullPreview(
    chat: ChatState,
    target: PreviewTarget,
    controller: AuthoringController,
    client: ComposeCastClient,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    Scaffold(
        topBar = {
            TopAppBar(
                colors = frameBarColors(),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_back), contentDescription = "Back")
                    }
                },
                title = { Text(chat.title) },
            )
        },
    ) { padding ->
        val modifier = Modifier.fillMaxSize().padding(padding)
        when (target) {
            is PreviewTarget.OfTurn -> {
                var attempt by remember(target) { mutableIntStateOf(0) }
                when (val state = rememberTurnDocument(chat.screenId, target.turnId, chat.title, attempt, controller)) {
                    TurnDocumentState.Loading ->
                        Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    is TurnDocumentState.Ready -> ComposeCastScreen(state.document, modifier)
                    TurnDocumentState.Failed -> PreviewFailed(modifier, onRetry = { attempt++ })
                }
            }
            PreviewTarget.Current -> chat.previewId?.let { previewId ->
                ComposeCastView(
                    client = client,
                    screenId = previewId,
                    modifier = modifier,
                    loading = { CircularProgressIndicator() },
                )
            }
        }
    }
}

internal fun statusText(status: String) = when (status) {
    "published" -> "live"
    "draft" -> "live, with a draft"
    else -> "draft only"
}

private const val DISABLED_ALPHA = 0.5f
private const val NEW_ROW_ALPHA = 0.25f
