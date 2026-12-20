package io.composecast.server.admin

import io.composecast.protocol.NavigationConfig
import io.composecast.protocol.ScreenDefinition
import io.composecast.protocol.ScreenJson
import io.composecast.protocol.ToolbarNavigation
import io.composecast.server.store.ScreenStore
import io.composecast.server.store.SettingsStore
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respondText
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/*
 * T-087 (ADR 0061): the native chrome around the admin phone preview. The app draws the toolbar and
 * the bottom navigation itself, outside the Remote Compose document, so the rendered PNG has neither;
 * the editor draws them in HTML around it (`visual.ftl`) from this model, with the SDK's own icon
 * vectors (`chrome-icons.json`, checked by sdk-android's `ChromeIconsSvgTest`).
 */

/** An icon: its SVG path (24×24 viewBox, Material), or null when unknown (the label is shown). */
@Serializable
internal data class PhoneChromeIcon(val label: String, val path: String?)

/** A tab of the bottom navigation; [selected] = the previewed screen is this tab's first screen. */
@Serializable
internal data class PhoneChromeTab(val label: String, val icon: String?, val selected: Boolean)

/**
 * What the phone frame draws around the previewed screen: a top app bar ([toolbar]: [title], the
 * [navigation] icon, the screen's [actions]) and the app's bottom navigation ([tabs], empty = none).
 */
@Serializable
internal data class PhoneChrome(
    val toolbar: Boolean,
    val title: String,
    val navigation: PhoneChromeIcon?,
    val actions: List<PhoneChromeIcon>,
    val tabs: List<PhoneChromeTab>,
)

/** The SDK's icon vectors as SVG path data, by catalog name. */
internal val chromeIconPaths: Map<String, String> by lazy {
    val text = requireNotNull(PhoneChrome::class.java.getResource("/chrome-icons.json")) {
        "chrome-icons.json"
    }.readText()
    Json.decodeFromString(MapSerializer(String.serializer(), String.serializer()), text)
}

/**
 * The chrome of [screen] as the app shows it when opened on its own: a screen that is a tab's first
 * screen (or the home screen without tabs) has nothing to go back to, any other one was opened from
 * another screen and gets the back arrow (or X) its `toolbar.navigation` asks for.
 */
internal fun phoneChrome(
    screen: ScreenDefinition,
    navigation: NavigationConfig,
    homeScreen: String,
    icons: Map<String, String> = chromeIconPaths,
): PhoneChrome {
    val chrome = screen.chrome
    val tab = navigation.items.indexOfFirst { it.screen == screen.id }
    val isRoot = if (navigation.items.isEmpty()) screen.id == homeScreen else tab >= 0
    val back = when {
        isRoot || chrome.toolbar.navigation == ToolbarNavigation.None -> null
        chrome.toolbar.navigation == ToolbarNavigation.Close -> PhoneChromeIcon("Close", icons["close"])
        else -> PhoneChromeIcon("Back", icons["arrow_back"])
    }
    return PhoneChrome(
        toolbar = !chrome.toolbar.hidden,
        title = screen.title,
        navigation = back,
        actions = chrome.toolbar.actions.map { PhoneChromeIcon(it.label, icons[it.icon]) },
        tabs = if (!chrome.bottomBar) {
            emptyList()
        } else {
            navigation.items.mapIndexed { i, item -> PhoneChromeTab(item.label, icons[item.icon], i == tab) }
        },
    )
}

/** `GET /admin/screens/{id}/phone-chrome.json`: the chrome of the saved draft (else live). */
internal suspend fun ApplicationCall.respondPhoneChrome(screens: ScreenStore, publishing: ScreenPublishing) {
    val stored = screens.get(screenId) ?: return respondText("No screen", status = HttpStatusCode.NotFound)
    val saved = stored.draftJson ?: stored.liveJson ?: return respondText("No screen", status = HttpStatusCode.NotFound)
    val screen = ScreenJson.check(saved).screen
        ?: return respondText("Invalid screen", status = HttpStatusCode.UnprocessableEntity)
    val home = (appContextOrNull?.settings ?: application.attributes.getOrNull(SettingsStoreKey))
        ?.get(SettingsStore.HOME_SCREEN)
        ?.takeIf { it.isNotBlank() } ?: "main"
    val model = phoneChrome(screen, publishing.navigation(), home)
    respondText(Json.encodeToString(PhoneChrome.serializer(), model), ContentType.Application.Json)
}

/**
 * [chrome] for a screen card's thumbnail (`screens.ftl`): the same bars, as a Freemarker model.
 * Titles stay out: at 90 px they would not be readable, the card shows the title beside it.
 */
internal fun thumbChrome(chrome: PhoneChrome): Map<String, Any> = mapOf(
    "toolbar" to chrome.toolbar,
    "navigation" to chrome.navigation?.path.orEmpty(),
    "actions" to chrome.actions.map { it.path.orEmpty() },
    "tabs" to chrome.tabs.map { mapOf("icon" to it.icon.orEmpty(), "selected" to it.selected) },
)
