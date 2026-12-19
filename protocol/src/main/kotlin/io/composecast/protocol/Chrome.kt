package io.composecast.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/*
 * Native app chrome around server-driven screens (T-086, ADR 0061): a top app bar per screen and one
 * bottom navigation bar per app. The server describes them as data; the app draws them with its own
 * UI toolkit. They are never part of a Remote Compose document.
 */

/** The navigation icon of a screen's top app bar. */
@Serializable
public enum class ToolbarNavigation {
    /** An arrow back when there is a screen to go back to, else nothing. */
    @SerialName("auto")
    Auto,

    /** A close (X) icon instead of the arrow, same behavior (forms, flows). */
    @SerialName("close")
    Close,

    /** No navigation icon, even with a back stack (system back still works). */
    @SerialName("none")
    None,
}

/** An icon button in the top app bar: [icon] from [ChromeIcons], [label] for accessibility. */
@Serializable
public data class ToolbarAction(val icon: String, val label: String, val action: Action)

/** A screen's top app bar; its title is the screen's `title`. */
@Serializable
public data class Toolbar(
    val navigation: ToolbarNavigation = ToolbarNavigation.Auto,
    val actions: List<ToolbarAction> = emptyList(),
    /** `true` = the screen has no top app bar (e.g. a home screen with its own header). */
    val hidden: Boolean = false,
) {
    public companion object {
        /** At most this many actions (Material: three icons, more would need an overflow menu). */
        public const val MAX_ACTIONS: Int = 3
    }
}

/**
 * What the app draws around one screen: its [toolbar] and whether the app's bottom navigation bar is
 * shown ([bottomBar]). Sent with `GET /screens/{id}` as [Headers.SCREEN_CHROME]; absent = [DEFAULT].
 */
@Serializable
public data class ScreenChrome(val toolbar: Toolbar = Toolbar(), val bottomBar: Boolean = true) {
    public companion object {
        public val DEFAULT: ScreenChrome = ScreenChrome()
    }
}

/** One destination of the bottom navigation bar: opens [screen] with [params] as the tab's root. */
@Serializable
public data class NavigationItem(
    val id: String,
    val label: String,
    val icon: String,
    val screen: String,
    val params: Map<String, String> = emptyMap(),
)

/**
 * The app's bottom navigation bar (`GET /navigation`): empty [items] = no bar. With items, 2 to
 * [MAX_ITEMS] of them; the first is the start tab.
 */
@Serializable
public data class NavigationConfig(val items: List<NavigationItem> = emptyList()) {
    /** Every problem, each starting with its JSON path (`items[1].icon: …`); empty when valid. */
    public fun problems(): List<String> = buildList {
        if (items.size == 1 || items.size > MAX_ITEMS) {
            add("items: expected none or $MIN_ITEMS..$MAX_ITEMS, was ${items.size}")
        }
        val seen = mutableSetOf<String>()
        items.forEachIndexed { i, item ->
            val at = "items[$i]"
            if (!ID.matches(item.id)) add("$at.id: expected letters, digits, _ and - (1..64), was '${item.id}'")
            if (!seen.add(item.id)) add("$at.id: duplicate '${item.id}'")
            labelProblem(item.label)?.let { add("$at.label: $it") }
            iconProblem(item.icon)?.let { add("$at.icon: $it") }
            if (!SCREEN_ID.matches(item.screen)) {
                add("$at.screen: expected a screen id (letters, digits, _ and -), was '${item.screen}'")
            }
            item.params.forEach { (key, value) ->
                if (key.isBlank()) add("$at.params: keys must not be blank")
                if (Template.hasBindings(value)) add("$at.params.$key: bindings are not allowed here")
            }
        }
    }

    public companion object {
        public const val MIN_ITEMS: Int = 2
        public const val MAX_ITEMS: Int = 5
        public val EMPTY: NavigationConfig = NavigationConfig()
        private val ID = Regex("[A-Za-z0-9_-]{1,64}")
    }
}

/**
 * The icon names a toolbar action or navigation item may use. Apps map them to their own vectors
 * (`sdk-android`: `ComposeCastIcons`, Material icons); nothing is downloaded. An app built before a
 * name was added shows no icon for it (the label stays for accessibility).
 */
public object ChromeIcons {
    public val NAMES: List<String> = listOf(
        "account_box", "account_circle", "add", "add_circle", "arrow_back", "arrow_forward", "build",
        "call", "check", "check_circle", "close", "date_range", "delete", "done", "edit", "email",
        "exit_to_app", "face", "favorite", "favorite_border", "home", "info", "list", "location_on",
        "lock", "mail_outline", "menu", "more_vert", "notifications", "person", "phone", "place",
        "play_arrow", "refresh", "search", "send", "settings", "share", "shopping_cart", "star",
        "thumb_up", "warning",
    )

    private val known = NAMES.toSet()

    public fun isKnown(name: String): Boolean = name in known
}

/** JSON of [ScreenChrome] (the header) and [NavigationConfig] (`/navigation`, `navigation.json`). */
public object ChromeJson {
    /** Authoring: strict like [ScreenJson], defaults omitted. */
    private val strict = Json {
        prettyPrint = true
        prettyPrintIndent = "  "
    }

    /** The wire: a newer server may send fields this app does not know. */
    private val lenient = Json { ignoreUnknownKeys = true }

    public fun encode(chrome: ScreenChrome): String = lenient.encodeToString(ScreenChrome.serializer(), chrome)

    /** The header value; `null` = the default chrome (also for a value this app cannot read). */
    public fun decodeChrome(text: String?): ScreenChrome? = text?.let {
        try {
            lenient.decodeFromString(ScreenChrome.serializer(), it)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    public fun encode(navigation: NavigationConfig): String =
        strict.encodeToString(NavigationConfig.serializer(), navigation)

    /** `/navigation` as an app reads it: unknown keys ignored. */
    public fun decodeNavigationResponse(text: String): NavigationConfig =
        lenient.decodeFromString(NavigationConfig.serializer(), text)

    /** The result of [checkNavigation]: [navigation] when [problems] is empty. */
    public data class CheckedNavigation(val navigation: NavigationConfig?, val problems: List<String>)

    /** Authored navigation (file, admin, MCP): strict, then [NavigationConfig.problems]. */
    public fun checkNavigation(text: String): CheckedNavigation {
        val navigation = try {
            strict.decodeFromString(NavigationConfig.serializer(), text)
        } catch (e: SerializationException) {
            return CheckedNavigation(null, listOf(e.message ?: "invalid JSON"))
        } catch (e: IllegalArgumentException) {
            return CheckedNavigation(null, listOf(e.message ?: "invalid value"))
        }
        val problems = navigation.problems()
        return CheckedNavigation(navigation.takeIf { problems.isEmpty() }, problems)
    }

    /** Like [checkNavigation], throwing [IllegalArgumentException] whose message starts with [source]. */
    public fun decodeNavigation(text: String, source: String): NavigationConfig {
        val checked = checkNavigation(text)
        return checked.navigation ?: throw IllegalArgumentException("$source: ${checked.problems.joinToString("; ")}")
    }
}

private val SCREEN_ID = Regex("[A-Za-z0-9_-]{1,128}")
private const val MAX_LABEL = 40

private fun labelProblem(label: String): String? = when {
    label.isBlank() -> "must not be blank"
    label.length > MAX_LABEL -> "at most $MAX_LABEL characters, was ${label.length}"
    else -> null
}

private fun iconProblem(icon: String): String? = if (ChromeIcons.isKnown(
        icon,
    )
) {
    null
} else {
    "unknown icon '$icon' (see ChromeIcons: ${ChromeIcons.NAMES.joinToString()})"
}

/** Problems of a screen's [Toolbar] (paths start with `toolbar`); bindings are checked elsewhere. */
internal fun Toolbar.problems(actionProblem: (Action) -> String?): List<String> = buildList {
    if (actions.size > Toolbar.MAX_ACTIONS) {
        add("toolbar.actions: at most ${Toolbar.MAX_ACTIONS}, was ${actions.size}")
    }
    if (hidden && actions.isNotEmpty()) add("toolbar.actions: a hidden toolbar shows no actions")
    actions.forEachIndexed { i, item ->
        val at = "toolbar.actions[$i]"
        labelProblem(item.label)?.let { add("$at.label: $it") }
        iconProblem(item.icon)?.let { add("$at.icon: $it") }
        when (val action = item.action) {
            is Action.Toggle, is Action.Show, is Action.Hide ->
                add("$at.action: ${action::class.simpleName?.lowercase()} works only inside the screen")
            is Action.Event -> if (action.value != null) add("$at.action.value: not available outside the screen")
            else -> actionProblem(action)?.let { add("$at.action: $it") }
        }
    }
}
