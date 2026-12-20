package io.composecast.server.admin

import io.composecast.protocol.NavigationConfig
import io.composecast.protocol.ScreenDefinition
import io.composecast.protocol.ScreenJson
import io.composecast.server.store.ScreenStore
import io.composecast.server.store.SettingsStore
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.freemarker.respondTemplate
import io.ktor.server.plugins.origin
import io.ktor.server.request.host
import io.ktor.server.request.port
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingCall
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import java.net.URLEncoder
/**
 * Screens in the admin panel (T-007 A3, A4): the list, the JSON editor with validation while typing
 * (HTMX → `validate`), drafts, publish, history and rollback. Only valid screens are saved, as
 * canonical JSON (ADR 0016); a draft never changes what apps are served (`ScreenStore.live`);
 * publishing goes through [ScreenPublishing], which changes nothing when the screens would not build.
 */
internal fun Route.screenPages() {
    // Drag and drop on the Screens list: the new order of all ids (not under /screens/{id}: a screen
    // may be called "order"). Unknown ids are dropped; screens missing from it keep their place after.
    post("/screen-order") {
        val ctx = call.appContext
        val known = ctx.screens.list().map { it.id }.toSet()
        val order = call.receiveParameters().getAll("id").orEmpty().filter { it in known }.distinct()
        ctx.settings[SettingsStore.SCREEN_ORDER] = order.joinToString("\n")
        call.respond(HttpStatusCode.NoContent)
    }
    route("/screens") {
        get {
            val ctx = call.appContext
            call.respondTemplate(
                "admin/screens.ftl",
                call.page("Screens") + mapOf("screens" to rows(ctx.screens, ctx.settings, ctx.publishing.navigation())),
            )
        }
        post {
            val ctx = call.appContext
            val screens = ctx.screens
            val form = call.receiveParameters()
            val id = form["id"].orEmpty().trim()
            val title = form["title"].orEmpty().trim().ifEmpty { id }
            val error = when {
                !SCREEN_ID.matches(
                    id,
                ) -> "The id may use a–z, 0–9, '-' and '_' (at most 64, starting with a letter or digit)."
                screens.get(id) != null -> "A screen '$id' already exists."
                else -> null
            }
            if (error != null) {
                call.response.status(HttpStatusCode.UnprocessableEntity)
                return@post call.respondTemplate(
                    "admin/screens.ftl",
                    call.page("Screens") +
                        mapOf(
                            "screens" to rows(screens, ctx.settings, ctx.publishing.navigation()),
                            "error" to error,
                            "newId" to id,
                            "newTitle" to title,
                        ),
                )
            }
            screens.saveDraft(id, ScreenJson.encode(ScreenDefinition(id = id, title = title)))
            call.seeOther("${ctx.basePath}/screens/${id.urlEncoded()}")
        }
        route("/{id}") {
            get {
                val ctx = call.appContext
                val stored = ctx.screens.get(call.screenId) ?: return@get call.notFound()
                val json = stored.draftJson ?: stored.liveJson.orEmpty()
                val notice = NOTICES.entries.firstOrNull { it.key in call.request.queryParameters }?.value
                call.editor(ctx.screens, stored, json, problems(call.screenId, json), notice)
            }
            post {
                val ctx = call.appContext
                val stored = ctx.screens.get(call.screenId) ?: return@post call.notFound()
                val json = call.receiveParameters()["json"].orEmpty()
                val checked = problems(stored.id, json)
                if (checked.problems.isNotEmpty()) {
                    call.response.status(HttpStatusCode.UnprocessableEntity)
                    return@post call.editor(ctx.screens, stored, json, checked)
                }
                val before = stored.draftJson ?: stored.liveJson.orEmpty()
                val saved = ScreenJson.encode(checked.screen!!)
                call.draftUndoHistory.record(stored.id, DraftUndoHistory.Snapshot(before, ""), saved, ctx.slug)
                ctx.screens.saveDraft(stored.id, saved)
                ctx.publishing.updatePreview(saved, call.adminUser.previewOwner) // T-032: open phones follow
                call.seeOther("${ctx.basePath}/screens/${stored.id.urlEncoded()}?saved")
            }
            post("/validate") {
                val json = call.receiveParameters()["json"].orEmpty()
                call.respondTemplate("admin/_problems.ftl", problemsModel(problems(call.screenId, json)))
            }
            post("/describe") {
                val ctx = call.appContext
                val json = call.receiveParameters()["json"].orEmpty()
                val checked = problems(call.screenId, json)
                val screen = checked.screen
                if (screen == null) {
                    return@post call.respondTemplate(
                        "admin/_describe.ftl",
                        mapOf("error" to checked.problems.joinToString("; ")),
                    )
                }
                val model = try {
                    mapOf("output" to ctx.publishing.describe(ScreenJson.encode(screen)))
                } catch (e: PublishException) {
                    mapOf("error" to (e.message ?: "Cannot render Remote Compose output"))
                }
                call.respondTemplate("admin/_describe.ftl", model)
            }
            // The editor's "Publish" submits the textarea: exactly what is shown goes live.
            post("/publish") {
                val ctx = call.appContext
                val stored = ctx.screens.get(call.screenId) ?: return@post call.notFound()
                val json = call.receiveParameters()["json"] ?: stored.draftJson ?: stored.liveJson.orEmpty()
                val checked = problems(stored.id, json)
                val shown = checked.screen?.let { screen ->
                    val failure = publishOrProblem {
                        ctx.publishing.publish(stored.id, ScreenJson.encode(screen), call.adminUser.email)
                    }
                    failure?.let { ScreenJson.Checked(null, listOf(it)) }
                } ?: checked.takeIf { it.problems.isNotEmpty() }
                if (shown != null) {
                    call.response.status(HttpStatusCode.UnprocessableEntity)
                    return@post call.editor(ctx.screens, stored, json, shown)
                }
                call.draftUndoHistory.clear(stored.id, ctx.slug)
                call.seeOther("${ctx.basePath}/screens/${stored.id.urlEncoded()}?published")
            }
            // T-045 B2: the textarea as a temporary screen for the Preview app; nothing is saved.
            post("/preview") {
                val ctx = call.appContext
                val stored = ctx.screens.get(call.screenId) ?: return@post call.notFound()
                val json = call.receiveParameters()["json"] ?: stored.draftJson ?: stored.liveJson.orEmpty()
                val checked = problems(stored.id, json)
                val screen = checked.screen ?: run {
                    call.response.status(HttpStatusCode.UnprocessableEntity)
                    return@post call.editor(ctx.screens, stored, json, checked)
                }
                val previewId = try {
                    ctx.publishing.preview(ScreenJson.encode(screen), call.adminUser.previewOwner)
                } catch (e: PublishException) {
                    call.response.status(HttpStatusCode.UnprocessableEntity)
                    return@post call.editor(
                        ctx.screens,
                        stored,
                        json,
                        ScreenJson.Checked(null, listOf("No preview: ${e.message}")),
                    )
                }
                val serverUrl = call.publicServerUrl() ?: return@post call.respond(HttpStatusCode.BadRequest)
                val connect = "$serverUrl/${ctx.slug}/connect?screen=$previewId"
                call.editor(
                    ctx.screens,
                    stored,
                    json,
                    checked,
                    preview = mapOf("url" to connect, "qr" to QrCode.svg(connect), "screen" to previewId),
                )
            }
            post("/home") {
                val ctx = call.appContext
                val stored = ctx.screens.get(call.screenId) ?: return@post call.notFound()
                val failure = publishOrProblem { ctx.publishing.setHome(stored.id) }
                if (failure != null) {
                    call.response.status(HttpStatusCode.UnprocessableEntity)
                    return@post call.respondTemplate(
                        "admin/screens.ftl",
                        call.page("Screens") +
                            mapOf(
                                "screens" to rows(ctx.screens, ctx.settings, ctx.publishing.navigation()),
                                "homeError" to failure,
                            ),
                    )
                }
                call.seeOther("${ctx.basePath}/screens")
            }
            post("/delete") {
                val ctx = call.appContext
                val stored = ctx.screens.get(call.screenId) ?: return@post call.notFound()
                val failure = publishOrProblem { ctx.publishing.delete(stored.id) }
                if (failure != null) {
                    call.response.status(HttpStatusCode.UnprocessableEntity)
                    return@post call.respondTemplate(
                        "admin/screens.ftl",
                        call.page("Screens") +
                            mapOf(
                                "screens" to rows(ctx.screens, ctx.settings, ctx.publishing.navigation()),
                                "homeError" to failure,
                            ),
                    )
                }
                call.seeOther("${ctx.basePath}/screens")
            }
            post("/rollback") {
                val ctx = call.appContext
                val stored = ctx.screens.get(call.screenId) ?: return@post call.notFound()
                val revision = call.receiveParameters()["revision"]?.toIntOrNull()
                    ?.let { ctx.screens.revision(stored.id, it) } ?: return@post call.notFound()
                val failure = publishOrProblem {
                    ctx.publishing.rollback(stored.id, revision.id, call.adminUser.email)
                }
                if (failure != null) {
                    call.response.status(HttpStatusCode.UnprocessableEntity)
                    val json = stored.draftJson ?: stored.liveJson.orEmpty()
                    return@post call.editor(ctx.screens, stored, json, ScreenJson.Checked(null, listOf(failure)))
                }
                call.seeOther("${ctx.basePath}/screens/${stored.id.urlEncoded()}?rolledback")
            }
            get("/revisions/{revision}") {
                val ctx = call.appContext
                val revision = call.parameters["revision"]?.toIntOrNull()
                    ?.let { ctx.screens.revision(call.screenId, it) }
                    ?: return@get call.notFound()
                call.respondTemplate(
                    "admin/revision.ftl",
                    call.page("${revision.screenId} #${revision.id}") + mapOf(
                        "id" to revision.screenId,
                        "revision" to revision.id,
                        "json" to revision.json,
                        *timeFields("publishedAt", revision.publishedAt).toTypedArray(),
                        "publishedBy" to revision.publishedBy,
                    ),
                )
            }
            post("/revisions/{revision}/delete") {
                val ctx = call.appContext
                val stored = ctx.screens.get(call.screenId) ?: return@post call.notFound()
                val revId = call.parameters["revision"]?.toIntOrNull()
                    ?.takeIf { ctx.screens.revision(stored.id, it) != null } ?: return@post call.notFound()
                if (ctx.screens.history(stored.id).firstOrNull()?.id == revId) {
                    call.response.status(HttpStatusCode.UnprocessableEntity)
                    val json = stored.draftJson ?: stored.liveJson.orEmpty()
                    return@post call.editor(
                        ctx.screens,
                        stored,
                        json,
                        ScreenJson.Checked(null, listOf("Cannot remove the currently live revision #$revId.")),
                    )
                }
                ctx.screens.deleteRevision(stored.id, revId)
                call.seeOther("${ctx.basePath}/screens/${stored.id.urlEncoded()}?revisionRemoved")
            }
            post("/draft/revert") {
                val ctx = call.appContext
                val stored = ctx.screens.get(call.screenId) ?: return@post call.notFound()
                val liveJson = stored.liveJson
                if (liveJson == null || stored.draftJson == null) {
                    call.response.status(HttpStatusCode.UnprocessableEntity)
                    val json = stored.draftJson ?: liveJson.orEmpty()
                    return@post call.editor(
                        ctx.screens,
                        stored,
                        json,
                        ScreenJson.Checked(null, listOf("There is no pending draft to revert.")),
                    )
                }
                ctx.screens.discardDraft(stored.id)
                call.draftUndoHistory.clear(stored.id, ctx.slug)
                ctx.publishing.updatePreview(liveJson, call.adminUser.previewOwner) // T-032: open phone follows
                call.seeOther("${ctx.basePath}/screens/${stored.id.urlEncoded()}?draftReverted")
            }
        }
    }
}

private val NOTICES = mapOf(
    "saved" to "Draft saved (as formatted JSON). Apps still get the live version.",
    "published" to "Published: apps get this version from their next request.",
    "rolledback" to "Rolled back: apps get the chosen version from their next request. A pending draft was kept.",
    "revisionRemoved" to "Removed the revision from history.",
    "draftReverted" to "Draft reverted: showing the last published version.",
)

private fun rows(screens: ScreenStore, settings: SettingsStore, navigation: NavigationConfig): List<Map<String, Any>> {
    val home = settings[SettingsStore.HOME_SCREEN]?.takeIf { it.isNotBlank() } ?: "main"
    return ordered(screens.list(), settings[SettingsStore.SCREEN_ORDER]).map { stored ->
        val json = stored.draftJson ?: stored.liveJson
        val parsed = json?.let { ScreenJson.check(it).screen }
        mapOf(
            "id" to stored.id,
            "title" to (parsed?.title ?: stored.id),
            "status" to screenStatus(stored),
            "liveEveryMs" to (parsed?.live?.everyMs ?: 0),
            "isHome" to (stored.id == home),
            "isLive" to (stored.liveJson != null),
            *timeFields("publishedAt", stored.publishedAt).toTypedArray(),
            "publishedBy" to stored.publishedBy.orEmpty(),
            // T-088: the thumbnail's toolbar and tabs, like the editor's phone frame (empty = invalid screen).
            "chrome" to (parsed?.let { thumbChrome(phoneChrome(it, navigation, home)) } ?: emptyMap()),
        )
    }
}

/** New screen ids: safe in URLs and file names (`<id>.json`, ADR 0011). */
internal val SCREEN_ID = Regex("[a-z0-9][a-z0-9_-]{0,63}")

/** [ScreenJson.check] plus the rule that a screen keeps its id (the URL and the stored row). */
private fun problems(id: String, json: String): ScreenJson.Checked {
    val checked = ScreenJson.check(json)
    val screen = checked.screen ?: return checked
    if (screen.id == id) return checked
    return ScreenJson.Checked(null, listOf("id: must be '$id' (to use another id, create a new screen)"))
}

private fun problemsModel(checked: ScreenJson.Checked) = mapOf(
    "problems" to checked.problems,
    "warnings" to (checked.screen?.warnings() ?: emptyList()),
)

private suspend fun ApplicationCall.editor(
    screens: ScreenStore,
    stored: ScreenStore.StoredScreen,
    json: String,
    checked: ScreenJson.Checked,
    notice: String? = null,
    preview: Map<String, String>? = null,
) {
    if (checked.screen != null) {
        val editing = Editing(stored, json, customComponents())
        return respondTemplate(
            "admin/visual.ftl",
            page(stored.id) + visualModel(
                screens = screens,
                editing = editing,
                notice = notice.orEmpty(),
                checked = checked,
                preview = preview,
                custom = customComponents(),
                hasAi = hasAi,
                hasImageAi = hasImageAi,
            ),
        )
    }
    respondTemplate(
        "admin/screen.ftl",
        page(stored.id) + problemsModel(checked) + mapOf(
            "id" to stored.id,
            "json" to json,
            "status" to screenStatus(stored),
            *timeFields("publishedAt", stored.publishedAt).toTypedArray(),
            "publishedBy" to stored.publishedBy.orEmpty(),
            "notice" to notice.orEmpty(),
            "preview" to (preview ?: emptyMap()),
            "hasDraft" to (stored.draftJson != null && stored.liveJson != null),
            *timeFields("draftUpdatedAt", stored.updatedAt).toTypedArray(),
            "history" to historyRows(screens, stored.id),
        ),
    )
}

/** Host header characters of a hostname, IPv4/IPv6 address and port. */
private val HOST = Regex("[A-Za-z0-9.\\-:\\[\\]]{1,255}")

/**
 * This server as the phone reaches it (same rule as `server-app`'s `ConnectPage.serverUrl`):
 * `X-Forwarded-Proto` from the HTTPS proxy or the connection's scheme, plus the `Host` header.
 */
internal fun ApplicationCall.publicServerUrl(): String? {
    val host =
        (request.headers["Host"] ?: "${request.host()}:${request.port()}").takeIf { HOST.matches(it) } ?: return null
    val forwarded = request.headers["X-Forwarded-Proto"]?.substringBefore(',')?.trim()?.lowercase()
    return "${forwarded?.takeIf { it == "https" || it == "http" } ?: request.origin.scheme}://$host"
}

private suspend fun ApplicationCall.notFound() = respondText("No screen '$screenId'", status = HttpStatusCode.NotFound)
