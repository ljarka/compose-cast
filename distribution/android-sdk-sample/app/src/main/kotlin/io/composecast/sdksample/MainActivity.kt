package io.composecast.sdksample

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.composecast.android.ComposeCastClient
import io.composecast.android.ComposeCastConfig
import io.composecast.android.ComposeCastFlow
import io.composecast.android.ComposeCastNavigator
import io.composecast.android.ComposeCastUiState
import io.composecast.android.ComposeCastView
import io.composecast.android.rememberComposeCastClient
import io.composecast.android.rememberComposeCastHostState
import io.composecast.android.rememberComposeCastNavigator
import io.composecast.protocol.Action

/**
 * Minimal external consumer of `io.composecast:sdk-android` (T-061): no `io.composecast.app`
 * plugin, no `app-shell`. Two tabs show the two recommended SDK levels — a multi-screen
 * [ComposeCastFlow] with a native screen pushed from an intercepted action, and a single
 * [ComposeCastView] driven by query parameters; "Mixed" and "Contacts" show host variables and
 * host lists (on-device data, T-068 / T-085). Walkthrough: `docs/guides/android-sdk.md`.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { SampleApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SampleApp() {
    val dark = isSystemInDarkTheme()
    MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
        // One stable config per server. Remember it: a fresh `headers` lambda on every
        // recomposition would not equal the previous one and would recreate the client.
        val config = remember {
            ComposeCastConfig(
                serverUrl = BuildConfig.SERVER_URL,
                logEnabled = BuildConfig.DEBUG,
                // Called once per request, so a refreshed token applies to the next one.
                headers = { mapOf("Authorization" to "Bearer sample-token") },
            )
        }
        val client = rememberComposeCastClient(config)
        // Hoisted so the back stack survives tab switches and the native overlay.
        val navigator = rememberComposeCastNavigator(startScreen = "main")
        var tab by rememberSaveable { mutableIntStateOf(0) }
        var nativePayload by rememberSaveable { mutableStateOf<String?>(null) }
        var title by rememberSaveable { mutableStateOf("compose-cast SDK sample") }
        val contacts = rememberContactStore() // on-device data of the address book tab (T-085)
        Scaffold(
            topBar = { TopAppBar(title = { Text(title, maxLines = 1) }) },
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(
                        selected = tab == 0,
                        onClick = { tab = 0 },
                        icon = {},
                        label = { Text("Flow") },
                    )
                    NavigationBarItem(
                        selected = tab == 1,
                        onClick = { tab = 1 },
                        icon = {},
                        label = { Text("One screen") },
                    )
                    NavigationBarItem(
                        selected = tab == 2,
                        onClick = { tab = 2 },
                        icon = {},
                        label = { Text("Mixed") },
                    )
                    NavigationBarItem(
                        selected = tab == 3,
                        onClick = { tab = 3 },
                        icon = {},
                        label = { Text("Contacts") },
                    )
                }
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                when (tab) {
                    0 -> FlowTab(client, navigator, onTitle = { title = it }, onNative = { nativePayload = it })
                    1 -> SingleScreenTab(client, onTitle = { title = it })
                    2 -> MixedTab(client, onTitle = { title = it }, onOpenCart = { nativePayload = it })
                    else -> AddressBookTab(client, contacts, onTitle = { title = it })
                }
                // The native screen is an overlay: the flow stays composed underneath, so its
                // back stack, scroll and player state survive the visit.
                val payload = nativePayload
                if (payload != null) {
                    BackHandler { nativePayload = null }
                    NativeDetail(payload, onBack = { nativePayload = null })
                }
            }
        }
    }
}

/** Level 2: a multi-screen flow with a saved back stack; the app intercepts actions first. */
@Composable
private fun FlowTab(
    client: ComposeCastClient,
    navigator: ComposeCastNavigator,
    onTitle: (String) -> Unit,
    onNative: (String) -> Unit,
) {
    ComposeCastFlow(
        client = client,
        navigator = navigator,
        modifier = Modifier.fillMaxSize(),
        onAction = { action ->
            when (action) {
                // The demo `actions` screen has a button emitting custom:hello — open a native screen.
                is Action.Custom -> {
                    onNative(action.payload)
                    true // handled here; the flow does nothing
                }
                is Action.Track -> {
                    Log.d("SdkSample", "track ${action.event} ${action.params}")
                    true
                }
                // Navigate / Reload / OpenUrl: false = the flow's defaults (push / refetch / ACTION_VIEW).
                else -> false
            }
        },
        onStateChanged = { state ->
            if (state is ComposeCastUiState.Ready) onTitle(state.screen.title)
        },
    )
}

/** Level 1: one screen by id + query parameters; changing `reloadKey` fetches it again. */
@Composable
private fun SingleScreenTab(client: ComposeCastClient, onTitle: (String) -> Unit) {
    var word by rememberSaveable { mutableStateOf("hello") }
    var submitted by rememberSaveable { mutableStateOf("hello") }
    var reloads by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            value = word,
            onValueChange = { word = it },
            label = { Text("word — a query parameter of the echo screen") },
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = {
            submitted = word
            reloads++
        }) { Text("Show / reload") }
        ComposeCastView(
            client = client,
            screenId = "echo",
            modifier = Modifier.fillMaxWidth().weight(1f),
            params = mapOf("word" to submitted),
            reloadKey = reloads,
            onStateChanged = { state ->
                if (state is ComposeCastUiState.Ready) onTitle(state.screen.title)
            },
        )
    }
}

/** Mixed app bridge (T-068): native state updates the shown server screen in place, no refetch. */
@Composable
private fun MixedTab(client: ComposeCastClient, onTitle: (String) -> Unit, onOpenCart: (String) -> Unit) {
    val hostState = rememberComposeCastHostState()
    var cartCount by rememberSaveable { mutableIntStateOf(0) }
    var userName by rememberSaveable { mutableStateOf("Ada") }
    hostState["cartCount"] = cartCount
    hostState["userName"] = userName

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            value = userName,
            onValueChange = { userName = it },
            label = { Text("Native user name (updates in place)") },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { cartCount = (cartCount - 1).coerceAtLeast(0) }) { Text("-1 cart") }
            Button(onClick = { cartCount++ }) { Text("+1 cart ($cartCount)") }
        }
        ComposeCastView(
            client = client,
            screenId = "host",
            modifier = Modifier.fillMaxWidth().weight(1f),
            hostState = hostState,
            onActionValue = { action, value ->
                if (action is Action.Event && action.name == "openCart") {
                    onOpenCart("event:${action.name} from=${action.args["from"]} count=$value")
                }
            },
            onStateChanged = { state ->
                if (state is ComposeCastUiState.Ready) onTitle(state.screen.title)
            },
        )
    }
}

/** A plain native Compose screen — an overlay pushed from a server action; Back returns to the flow. */
@Composable
private fun NativeDetail(payload: String, onBack: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Native screen", style = MaterialTheme.typography.headlineSmall)
        Text(
            "The server screen emitted custom:$payload. onAction returned true, so the app " +
                "opened this native Compose UI instead of letting the flow handle it.",
        )
        Button(onClick = onBack) { Text("Back to the flow") }
    }
}
