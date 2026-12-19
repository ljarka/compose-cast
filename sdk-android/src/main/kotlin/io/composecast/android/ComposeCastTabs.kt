package io.composecast.android

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import io.composecast.protocol.Action
import io.composecast.protocol.ActionCodec
import io.composecast.protocol.NavigationConfig
import io.composecast.protocol.NavigationItem
import kotlinx.coroutines.CancellationException

/**
 * The tabs of the server's bottom navigation bar (T-086, ADR 0061): which one is selected and one
 * [ComposeCastNavigator] (back stack) per tab. The app draws the bar itself from [items] (icons from
 * [ComposeCastIcons]) and shows [navigator] with [ComposeCastFlow]. Without navigation items there is
 * one implicit tab, the fallback screen, so the same code works with and without a bar.
 *
 * Create it with [rememberComposeCastTabs] (survives configuration changes and process death).
 */
public class ComposeCastTabs internal constructor(
    private val fallbackScreen: String,
    selected: String?,
    stacks: Map<String, List<Action.Navigate>>,
) {
    private var navigators: Map<String, ComposeCastNavigator> by mutableStateOf(
        stacks.mapValues { (_, stack) -> ComposeCastNavigator(stack) },
    )

    /** The bar's items in order; empty = no bar (show [navigator] alone). */
    public var items: List<NavigationItem> by mutableStateOf(emptyList())
        private set

    /** Whether [update] ran (the navigation was loaded, or failed and the fallback is shown). */
    public var loaded: Boolean by mutableStateOf(selected != null)
        private set

    /** The id of the selected tab; [FALLBACK] when there are no items; null before [loaded]. */
    public var selectedId: String? by mutableStateOf(selected)
        private set

    /** The selected item, or null without a bar. */
    public val selected: NavigationItem? get() = items.firstOrNull { it.id == selectedId }

    /** The back stack of the selected tab; an empty one (loading) before [loaded]. */
    public val navigator: ComposeCastNavigator
        get() = selectedId?.let { navigators[it] } ?: loading

    private val loading = ComposeCastNavigator()

    /**
     * Shows [navigation]: tabs whose item (id, screen, params) is unchanged keep their back stacks,
     * the others start at their screen. The selected tab stays selected while it exists, else the
     * first is. Empty [navigation] = one tab with the fallback screen.
     */
    public fun update(navigation: NavigationConfig) {
        val roots = if (navigation.items.isEmpty()) {
            mapOf(FALLBACK to Action.Navigate(fallbackScreen))
        } else {
            navigation.items.associate { it.id to Action.Navigate(it.screen, it.params) }
        }
        navigators = roots.mapValues { (id, root) ->
            navigators[id]?.takeIf { it.backStack.firstOrNull() == root } ?: ComposeCastNavigator(listOf(root))
        }
        items = navigation.items
        selectedId = selectedId?.takeIf { it in roots } ?: roots.keys.first()
        loaded = true
    }

    /** Selects tab [id]; selecting the selected tab again goes back to its first screen. */
    public fun select(id: String) {
        val target = navigators[id] ?: return
        if (id == selectedId) {
            target.backStack.firstOrNull()?.let { root -> target.replaceRoot(root.screen, root.params) }
        } else {
            selectedId = id
        }
    }

    /**
     * System Back at the root of a tab: goes to the first tab (true) unless it is already selected
     * (false: let the activity handle it). [ComposeCastFlow] pops inside a tab first.
     */
    public fun backToFirstTab(): Boolean {
        val first = items.firstOrNull()?.id ?: return false
        if (selectedId == first) return false
        selectedId = first
        return true
    }

    public companion object {
        /** [selectedId] of the one implicit tab when the server has no navigation items. */
        public const val FALLBACK: String = "__fallback"

        /** Selected id, then per tab its id and back stack as action wire forms, one per line. */
        internal fun saver(fallbackScreen: String): Saver<ComposeCastTabs, ArrayList<String>> = Saver(
            save = { tabs ->
                val selected = tabs.selectedId ?: return@Saver ArrayList()
                ArrayList(
                    listOf(selected) + tabs.navigators.map { (id, nav) ->
                        (listOf(id) + nav.backStack.map(ActionCodec::encode)).joinToString("\n")
                    },
                )
            },
            restore = { saved ->
                val stacks = saved.drop(1).associate { entry ->
                    val lines = entry.split("\n")
                    lines.first() to lines.drop(1).mapNotNull { ActionCodec.decode(it) as? Action.Navigate }
                }
                ComposeCastTabs(fallbackScreen, saved.firstOrNull()?.takeIf { it in stacks }, stacks)
            },
        )
    }
}

/**
 * [ComposeCastTabs] for [client]'s server: loads `GET /navigation` once ([ComposeCastClient.getNavigation])
 * and shows [fallbackScreen] alone when there are no items or loading fails (logged). Restored after
 * a configuration change or process death, the tabs keep their back stacks and reload the items.
 */
@Composable
public fun rememberComposeCastTabs(client: ComposeCastClient, fallbackScreen: String = "main"): ComposeCastTabs {
    val tabs = rememberSaveable(fallbackScreen, saver = ComposeCastTabs.saver(fallbackScreen)) {
        ComposeCastTabs(fallbackScreen, selected = null, stacks = emptyMap())
    }
    LaunchedEffect(client, tabs) {
        val navigation = try {
            client.getNavigation()
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception, // offline, server error: keep going without a bar
        ) {
            Log.w("ComposeCast", "No navigation: ${e.message}")
            NavigationConfig.EMPTY
        }
        tabs.update(navigation)
    }
    return tabs
}

/**
 * Does what [ComposeCastFlow] does with a screen's action, for actions from outside the document
 * (a toolbar action, T-086): [Action.Navigate] pushes, [Action.Reload] reloads, [Action.OpenUrl]
 * calls [onOpenUrl]. Returns false for every other action (e.g. [Action.Event]): handle it yourself.
 */
public fun ComposeCastNavigator.perform(action: Action, onOpenUrl: (String) -> Unit): Boolean = when (action) {
    is Action.Navigate -> {
        navigate(action)
        true
    }
    Action.Reload -> {
        reload()
        true
    }
    is Action.OpenUrl -> {
        onOpenUrl(action.url)
        true
    }
    else -> false
}
