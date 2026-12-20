package io.composecast.server.admin

import io.composecast.protocol.BrandConfig
import io.composecast.protocol.ComponentDefinition
import io.composecast.protocol.ComponentDesign
import io.composecast.protocol.ComponentJson
import io.composecast.protocol.ComponentParam
import io.composecast.server.sdk.CustomComponents
import io.composecast.server.store.ComponentStore
import io.composecast.server.store.ScreenStore
import io.composecast.server.store.SettingsStore
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.freemarker.respondTemplate
import io.ktor.server.request.receiveParameters
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.util.AttributeKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.net.URLEncoder

/**
 * Custom components in the admin panel (T-049, ADR 0033): list, JSON editor with the full check
 * (definition, whitelist, trial parse with the live brand) while typing, drafts, publish, history,
 * rollback, remove, and a phone image of the component alone with its sample arguments.
 */
internal fun Route.componentPages(phoneRenderer: PhoneRenderer?, aiClient: ComponentAiClient = ComponentAiClient()) {
    route("/components") {
        get {
            val ctx = call.appContext
            val components = ctx.components ?: return@get call.componentNotFound()
            call.list(components, ctx.screens)
        }
        post {
            val ctx = call.appContext
            val components = ctx.components ?: return@post call.componentNotFound()
            val form = call.receiveParameters()
            val id = form["id"].orEmpty().trim()
            val error = when {
                !COMPONENT_ID.matches(
                    id,
                ) -> "The id may use a–z, 0–9, '-' and '_' (at most 64, starting with a letter or digit)."
                components.get(id) != null -> "A component '$id' already exists."
                else -> null
            }
            if (error != null) {
                call.response.status(HttpStatusCode.UnprocessableEntity)
                return@post call.list(components, ctx.screens, error, id)
            }
            if (form["start"] != "json") {
                components.saveDraft(id, ComponentJson.encode(starterDesign(id)))
                return@post call.seeOther("${ctx.basePath}/components/${id.urlEncoded()}/design")
            }
            components.saveDraft(id, ComponentJson.encode(starter(id)))
            call.seeOther("${ctx.basePath}/components/${id.urlEncoded()}")
        }
        // T-057: the designer's script (a vanilla JS island, ADR 0034); ids cannot contain '.'.
        get("/designer.js") {
            val js = checkNotNull(ComponentStore::class.java.getResource("/admin-assets/designer.js")) {
                "missing resource admin-assets/designer.js"
            }.readBytes()
            call.respondBytes(js, ContentType.Application.JavaScript)
        }
        get("/component-ai.js") {
            val js = checkNotNull(ComponentStore::class.java.getResource("/admin-assets/component-ai.js")) {
                "missing resource admin-assets/component-ai.js"
            }.readBytes()
            call.respondBytes(js, ContentType.Application.JavaScript)
        }
        route("/{id}") {
            get {
                val ctx = call.appContext
                val components = ctx.components ?: return@get call.componentNotFound()
                val stored = components.get(call.screenId) ?: return@get call.componentNotFound()
                val notice = COMPONENT_NOTICES.entries.firstOrNull { it.key in call.request.queryParameters }?.value
                val json = stored.draftJson ?: stored.liveJson.orEmpty()
                call.editor(
                    components,
                    stored,
                    json,
                    checkComponent(stored.id, json, ctx.settings),
                    notice,
                    phoneRenderer != null,
                    hasAi = call.hasAi,
                )
            }
            post {
                val ctx = call.appContext
                val components = ctx.components ?: return@post call.componentNotFound()
                val stored = components.get(call.screenId) ?: return@post call.componentNotFound()
                val json = call.receiveParameters()["json"].orEmpty()
                val checked = checkComponent(stored.id, json, ctx.settings)
                if (checked.problems.isNotEmpty()) {
                    call.response.status(HttpStatusCode.UnprocessableEntity)
                    return@post call.editor(components, stored, json, checked, null, phoneRenderer != null)
                }
                components.saveDraft(stored.id, ComponentJson.encode(checked.definition!!))
                call.seeOther("${ctx.basePath}/components/${stored.id.urlEncoded()}?saved")
            }
            componentDesignRoutes(phoneRenderer, aiClient)
            post("/validate") {
                val ctx = call.appContext
                val json = call.receiveParameters()["json"].orEmpty()
                val checked = checkComponent(call.screenId, json, ctx.settings)
                call.respondTemplate(
                    "admin/_problems.ftl",
                    mapOf(
                        "problems" to checked.problems,
                        "warnings" to emptyList<String>(),
                    ),
                )
            }
            post("/publish") {
                val ctx = call.appContext
                val components = ctx.components ?: return@post call.componentNotFound()
                val stored = components.get(call.screenId) ?: return@post call.componentNotFound()
                val params = call.receiveParameters()
                val json = params["json"] ?: stored.draftJson ?: stored.liveJson.orEmpty()
                val checked = checkComponent(stored.id, json, ctx.settings)
                val failure = checked.definition?.let { definition ->
                    publishOrProblem {
                        ctx.publishing.publishComponent(
                            stored.id,
                            ComponentJson.encode(definition),
                            call.adminUser.email,
                        )
                    }
                }
                val problems = failure?.let { listOf(it) } ?: checked.problems
                if (problems.isNotEmpty()) {
                    call.response.status(HttpStatusCode.UnprocessableEntity)
                    return@post call.editor(
                        components,
                        stored,
                        json,
                        ComponentJson.Checked(null, problems),
                        null,
                        phoneRenderer != null,
                    )
                }
                val target = if (params["from"] == "design") "/design" else ""
                call.seeOther("${ctx.basePath}/components/${stored.id.urlEncoded()}$target?published")
            }
            post("/rollback") {
                val ctx = call.appContext
                val components = ctx.components ?: return@post call.componentNotFound()
                val stored = components.get(call.screenId) ?: return@post call.componentNotFound()
                val params = call.receiveParameters()
                val revision = params["revision"]?.toIntOrNull()
                    ?.let { components.revision(stored.id, it) } ?: return@post call.componentNotFound()
                val failure = publishOrProblem {
                    ctx.publishing.rollbackComponent(stored.id, revision.id, call.adminUser.email)
                }
                if (failure != null) {
                    call.response.status(HttpStatusCode.UnprocessableEntity)
                    val json = stored.draftJson ?: stored.liveJson.orEmpty()
                    return@post call.editor(
                        components,
                        stored,
                        json,
                        ComponentJson.Checked(null, listOf(failure)),
                        null,
                        phoneRenderer != null,
                    )
                }
                val target = if (params["from"] == "design") "/design" else ""
                call.seeOther("${ctx.basePath}/components/${stored.id.urlEncoded()}$target?rolledback")
            }
            post("/draft/revert") {
                val ctx = call.appContext
                val components = ctx.components ?: return@post call.componentNotFound()
                val stored = components.get(call.screenId) ?: return@post call.componentNotFound()
                val params = call.receiveParameters()
                if (stored.liveJson == null || stored.draftJson == null) {
                    call.response.status(HttpStatusCode.UnprocessableEntity)
                    val json = stored.draftJson ?: stored.liveJson.orEmpty()
                    return@post call.editor(
                        components,
                        stored,
                        json,
                        ComponentJson.Checked(null, listOf("There is no pending draft to revert.")),
                        null,
                        phoneRenderer != null,
                    )
                }
                components.discardDraft(stored.id)
                val target = if (params["from"] == "design") "/design" else ""
                call.seeOther("${ctx.basePath}/components/${stored.id.urlEncoded()}$target?draftReverted")
            }
            get("/revisions/{revision}") {
                val ctx = call.appContext
                val components = ctx.components ?: return@get call.componentNotFound()
                val revision =
                    call.parameters["revision"]?.toIntOrNull()?.let { components.revision(call.screenId, it) }
                        ?: return@get call.componentNotFound()
                call.respondTemplate(
                    "admin/revision.ftl",
                    call.page("${revision.screenId} #${revision.id}") + mapOf(
                        "id" to revision.screenId,
                        "revision" to revision.id,
                        "json" to revision.json,
                        "backUrl" to "${ctx.basePath}/components/${revision.screenId.urlEncoded()}",
                        *timeFields("publishedAt", revision.publishedAt).toTypedArray(),
                        "publishedBy" to revision.publishedBy,
                    ),
                )
            }
            post("/revisions/{revision}/delete") {
                val ctx = call.appContext
                val components = ctx.components ?: return@post call.componentNotFound()
                val stored = components.get(call.screenId) ?: return@post call.componentNotFound()
                val params = call.receiveParameters()
                val revId = call.parameters["revision"]?.toIntOrNull()
                    ?.takeIf { components.revision(stored.id, it) != null } ?: return@post call.componentNotFound()
                if (components.history(stored.id).firstOrNull()?.id == revId) {
                    call.response.status(HttpStatusCode.UnprocessableEntity)
                    val json = stored.draftJson ?: stored.liveJson.orEmpty()
                    return@post call.editor(
                        components,
                        stored,
                        json,
                        ComponentJson.Checked(null, listOf("Cannot remove the currently live revision #$revId.")),
                        null,
                        phoneRenderer != null,
                    )
                }
                components.deleteRevision(stored.id, revId)
                val target = if (params["from"] == "design") "/design" else ""
                call.seeOther("${ctx.basePath}/components/${stored.id.urlEncoded()}$target?revisionRemoved")
            }
            post("/delete") {
                val ctx = call.appContext
                val components = ctx.components ?: return@post call.componentNotFound()
                val stored = components.get(call.screenId) ?: return@post call.componentNotFound()
                val failure = if (stored.liveJson == null) {
                    components.delete(stored.id)
                    null
                } else {
                    publishOrProblem { ctx.publishing.deleteComponent(stored.id) }
                        ?.replace("Not published", "Not removed")
                }
                if (failure != null) {
                    call.response.status(HttpStatusCode.UnprocessableEntity)
                    return@post call.list(components, ctx.screens, error = failure)
                }
                call.seeOther("${ctx.basePath}/components")
            }
            if (phoneRenderer != null) componentPreviewRoutes(phoneRenderer)
        }
    }
}

/** The live custom components for the visual editor's palette (T-049); absent = feature off. */
internal val ComponentStoreKey = AttributeKey<ComponentStore>("composecast.components")

/** Live custom component definitions by id (empty when components are off). */
internal fun ApplicationCall.customComponents(): Map<String, ComponentDefinition> =
    (appContextOrNull?.components ?: application.attributes.getOrNull(ComponentStoreKey))?.live().orEmpty()
        .mapNotNull { (id, json) -> ComponentJson.check(json).definition?.let { id to it } }.toMap()

private suspend fun ApplicationCall.list(
    components: ComponentStore,
    screens: ScreenStore,
    error: String? = null,
    newId: String = "",
) {
    val uses = componentUses(screens)
    val rows = components.list().map { stored ->
        val definition = (stored.draftJson ?: stored.liveJson)?.let { ComponentJson.check(it).definition }
        mapOf(
            "id" to stored.id,
            "title" to (definition?.title ?: stored.id),
            "description" to definition?.description.orEmpty(),
            "version" to (definition?.version ?: 0),
            "rcVersion" to definition?.rcVersion.orEmpty(),
            "status" to screenStatus(stored),
            *timeFields("publishedAt", stored.publishedAt).toTypedArray(),
            "publishedBy" to stored.publishedBy.orEmpty(),
            "publishedByShort" to shortAuthor(stored.publishedBy.orEmpty()),
            "publishedByInitial" to authorInitial(stored.publishedBy.orEmpty()),
            "designed" to (definition?.design != null),
            "usedOn" to uses[stored.id].orEmpty(),
        )
    }
    val (used, unused) = rows.partition { (it["usedOn"] as List<*>).isNotEmpty() }
    respondTemplate(
        "admin/components.ftl",
        page("Components") + mapOf(
            "components" to rows,
            "used" to used,
            "unused" to unused,
            "error" to error.orEmpty(),
            "newId" to newId,
            "rcVersion" to CustomComponents.RC_VERSION,
        ),
    )
}

private fun shortAuthor(raw: String): String {
    val trimmed = raw.trim()
    val at = trimmed.indexOf('@')
    return if (at > 0) trimmed.substring(0, at) else trimmed
}

private fun authorInitial(raw: String): String =
    shortAuthor(raw).firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString().orEmpty()

private suspend fun ApplicationCall.editor(
    components: ComponentStore,
    stored: io.composecast.server.store.ScreenStore.StoredScreen,
    json: String,
    checked: ComponentJson.Checked,
    notice: String?,
    phone: Boolean,
    hasAi: Boolean = false,
) {
    val definition = checked.definition ?: ComponentJson.check(json).definition
    respondTemplate(
        "admin/component.ftl",
        page(stored.id) + mapOf(
            "id" to stored.id,
            "json" to json,
            "problems" to checked.problems,
            "warnings" to emptyList<String>(),
            "status" to screenStatus(stored),
            *timeFields("publishedAt", stored.publishedAt).toTypedArray(),
            "publishedBy" to stored.publishedBy.orEmpty(),
            "notice" to notice.orEmpty(),
            "hasDraft" to (stored.draftJson != null && stored.liveJson != null),
            *timeFields("draftUpdatedAt", stored.updatedAt).toTypedArray(),
            "history" to historyRows(components, stored.id),
            "usage" to (definition?.let(::usage) ?: ""),
            "designed" to (definition?.design != null || "\"design\"" in json),
            "phoneImage" to phone,
            "hasAi" to hasAi,
            "rcVersion" to CustomComponents.RC_VERSION,
        ),
    )
}

/** The screen JSON that uses [definition], with its required params filled with samples. */
private fun usage(definition: ComponentDefinition): String {
    val use = Palette.customStarter(definition.id, CustomComponents.requiredSampleArgs(definition))
    return Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), use)
}

internal suspend fun ApplicationCall.componentNotFound() =
    respondText("No component '$screenId'", status = HttpStatusCode.NotFound)
