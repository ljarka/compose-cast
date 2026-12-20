package io.composecast.server.admin

import io.composecast.protocol.ChromeIcons
import io.composecast.protocol.ChromeJson
import io.composecast.protocol.NavigationConfig
import io.composecast.protocol.NavigationItem
import io.composecast.server.store.ScreenStore
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.freemarker.respondTemplate
import io.ktor.server.request.receiveParameters
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route

/**
 * `/admin/navigation` (T-086, ADR 0061): the app's bottom navigation bar, one row per tab (label,
 * icon from [ChromeIcons], live screen). Everyone logged in reads it; editors and admins save it
 * (`loggedIn` refuses a viewer's POST). Saving publishes it at once, like the home screen.
 */
internal fun Route.navigationPages() {
    route("/navigation") {
        get {
            val ctx = call.appContext
            val rows = rowsOf(ctx.publishing.navigation())
            call.navigationPage(ctx.screens, rows, saved = "saved" in call.request.queryParameters)
        }
        post {
            val ctx = call.appContext
            val fields = call.receiveParameters()
            val current = ctx.publishing.navigation()
            val rows = (0 until NavigationConfig.MAX_ITEMS).map { i ->
                Row(
                    label = fields["label$i"].orEmpty().trim(),
                    icon = fields["icon$i"].orEmpty().trim(),
                    screen = fields["screen$i"].orEmpty().trim(),
                )
            }
            val (navigation, problems) = toNavigation(rows, current)
            val failure = problems.ifEmpty {
                listOfNotNull(publishOrProblem { ctx.publishing.publishNavigation(ChromeJson.encode(navigation)) })
            }
            if (failure.isNotEmpty()) {
                call.response.status(HttpStatusCode.UnprocessableEntity)
                return@post call.navigationPage(ctx.screens, rows, problems = failure)
            }
            call.seeOther("${ctx.basePath}/navigation?saved")
        }
    }
}

/** One tab as the form shows it. */
internal data class Row(val label: String, val icon: String, val screen: String) {
    val isEmpty: Boolean get() = label.isEmpty() && icon.isEmpty() && screen.isEmpty()
}

private fun rowsOf(navigation: NavigationConfig): List<Row> = navigation.items.map { Row(it.label, it.icon, it.screen) }

/**
 * The filled [rows] as a [NavigationConfig]. An item keeps its id and params from [current] when its
 * screen is the same at that position (the form edits neither); a new item's id is its screen id.
 */
internal fun toNavigation(rows: List<Row>, current: NavigationConfig): Pair<NavigationConfig, List<String>> {
    val problems = mutableListOf<String>()
    val filled = rows.withIndex().filterNot { it.value.isEmpty }
    filled.forEach { (i, row) ->
        if (row.label.isEmpty() || row.icon.isEmpty() || row.screen.isEmpty()) {
            problems += "Tab ${i + 1}: fill in the label, the icon and the screen (or clear all three)."
        }
    }
    val used = mutableSetOf<String>()
    val items = filled.mapIndexed { position, (_, row) ->
        val kept = current.items.getOrNull(position)?.takeIf { it.screen == row.screen }
        var id = kept?.id ?: row.screen
        var n = 2
        while (!used.add(id)) id = "${kept?.id ?: row.screen}-${n++}"
        NavigationItem(id, row.label, row.icon, row.screen, kept?.params.orEmpty())
    }
    val navigation = NavigationConfig(items)
    if (problems.isEmpty()) problems += navigation.problems()
    return navigation to problems
}

private suspend fun ApplicationCall.navigationPage(
    screens: ScreenStore,
    rows: List<Row>,
    problems: List<String> = emptyList(),
    saved: Boolean = false,
) {
    val padded = rows + List(maxOf(0, NavigationConfig.MAX_ITEMS - rows.size)) { Row("", "", "") }
    respondTemplate(
        "admin/navigation.ftl",
        page("Navigation") + mapOf(
            "rows" to padded.take(NavigationConfig.MAX_ITEMS).map {
                mapOf("label" to it.label, "icon" to it.icon, "screen" to it.screen)
            },
            "icons" to ChromeIcons.NAMES,
            "screens" to screens.live().keys.sorted(),
            "problems" to problems,
            "saved" to saved,
        ),
    )
}
