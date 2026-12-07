package io.composecast.android

import android.util.Log
import androidx.compose.remote.player.view.RemoteComposePlayer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateMap

/**
 * Host-app-owned values for the shown compose-cast screen (T-068, ADR 0042): the screen declares
 * them in its `host` block (`{{host.<name>}}`), the app writes them here and the shown document
 * updates **in place** — no refetch; scroll, state and animations stay.
 *
 * Compose state: set from the main thread; reading [get] in composition recomposes on change.
 * Pass one instance to [ComposeCastScreen], [ComposeCastView] or [ComposeCastFlow] (`hostState`).
 * Values set before the document loads apply once it is shown. Names the screen does not declare
 * are ignored; [Int] writes a float-typed variable as a whole number.
 */
public class ComposeCastHostState {
    private val values: SnapshotStateMap<String, Any> = mutableStateMapOf()

    /** Sets a whole number (float-typed host variables accept it). */
    public operator fun set(name: String, value: Int) {
        values[name] = value
    }

    public operator fun set(name: String, value: Float) {
        values[name] = value
    }

    public operator fun set(name: String, value: String) {
        values[name] = value
    }

    /** The last value set for [name], or null. */
    public operator fun get(name: String): Any? = values[name]

    internal fun snapshot(): Map<String, Any> = values.toMap()

    public companion object {
        /** Saves and restores host values (Int, Float, String) across configuration changes. */
        public val Saver: Saver<ComposeCastHostState, Any> = mapSaver(
            save = { it.snapshot() },
            restore = { saved ->
                ComposeCastHostState().apply {
                    saved.forEach { (name, value) ->
                        when (value) {
                            is Int -> set(name, value)
                            is Float -> set(name, value)
                            is String -> set(name, value)
                        }
                    }
                }
            },
        )
    }
}

/** Remembers a [ComposeCastHostState] that survives configuration changes (rotation). */
@Composable
public fun rememberComposeCastHostState(): ComposeCastHostState =
    rememberSaveable(saver = ComposeCastHostState.Saver) { ComposeCastHostState() }

/** Applies [state] to the played document; unknown names logged once (behavior 26 traps hidden). */
internal fun RemoteComposePlayer.applyHostValues(state: ComposeCastHostState?, unknown: MutableSet<String>) {
    state ?: return
    val snapshot = state.snapshot()
    if (snapshot.isEmpty()) return
    snapshot.forEach { (name, value) ->
        try {
            when (value) {
                is Int -> setUserLocalFloat(name, value.toFloat())
                is Float -> setUserLocalFloat(name, value)
                is String -> setUserLocalString(name, value)
            }
        } catch (e: NoSuchElementException) {
            if (unknown.add(name)) Log.w("ComposeCast", "Host variable '$name' not declared by the screen", e)
        }
    }
    // RemoteComposeView.setLocal* calls mDocument.invalidate() but not View.invalidate() (behavior 26).
    invalidate()
}
