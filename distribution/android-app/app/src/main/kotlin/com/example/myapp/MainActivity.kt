package com.example.myapp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import io.composecast.android.ComposeCastConfig
import io.composecast.android.ComposeCastFlow
import io.composecast.android.rememberComposeCastClient
import io.composecast.android.rememberComposeCastNavigator

/**
 * The whole app: shows your server's screen `main` and follows its navigation (Back included).
 * Add your own code around it: native screens, host values, events
 * (https://github.com/ljarka/compose-cast/blob/main/docs/guides/android-sdk.md).
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme {
                val client =
                    rememberComposeCastClient(remember { ComposeCastConfig(serverUrl = BuildConfig.SERVER_URL) })
                val navigator = rememberComposeCastNavigator(startScreen = "main")
                Scaffold { padding ->
                    ComposeCastFlow(client, navigator, Modifier.fillMaxSize().padding(padding))
                }
            }
        }
    }
}
