package io.composecast.server.admin

import io.composecast.protocol.BrandConfig
import io.composecast.protocol.Component
import io.composecast.protocol.ComponentDefinition
import io.composecast.protocol.ScreenJson
import io.composecast.server.sdk.CustomComponents
import io.composecast.server.store.ScreenStore
import io.composecast.server.store.SettingsStore
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.freemarker.respondTemplate
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URLEncoder

internal fun ApplicationCall.visualModel(
    screens: ScreenStore,
    editing: Editing,
    node: String = "",
    value: (String) -> String? = editing.values(node)::get,
    visualProblems: List<String> = emptyList(),
    notice: String = "",
    checked: ScreenJson.Checked = ScreenJson.check(editing.json),
    preview: Map<String, String>? = null,
    custom: Map<String, ComponentDefinition> = emptyMap(),
    hasAi: Boolean = false,
    hasImageAi: Boolean = false,
): Map<String, Any> {
    val base = appBase.ifEmpty { "/admin" }
    val location = Palette.location(node)
    val treeRows = ScreenTree.rows(editing.root)
    return mapOf(
        "id" to editing.stored.id,
        "status" to screenStatus(editing.stored),
        "liveEveryMs" to (checked.screen?.live?.everyMs ?: 0),
        *timeFields("publishedAt", editing.stored.publishedAt).toTypedArray(),
        "publishedBy" to editing.stored.publishedBy.orEmpty(),
        "json" to editing.json,
        "problems" to checked.problems,
        "warnings" to (checked.screen?.warnings() ?: emptyList()),
        "preview" to (preview ?: emptyMap<String, String>()),
        "history" to historyRows(screens, editing.stored.id),
        "node" to node,
        "nodeLabel" to editing.label(node),
        "componentLink" to editing.componentLink(node, base).orEmpty(),
        "mode" to editing.mode(node),
        "componentType" to (
            ((ScreenTree.get(editing.root, node) as? JsonObject)?.get("type") as? JsonPrimitive)?.content.orEmpty()
            ),
        "isContainer" to editing.isContainer(node),
        "isFirst" to (location?.second == 0),
        "isLast" to (
            location != null &&
                location.second == (ScreenTree.get(editing.root, location.first) as? JsonArray)?.lastIndex
            ),
        "isTopLevel" to (location != null && '.' !in location.first),
        // The error list (and its components) goes on its own card under the tree, with the custom components.
        "tree" to treeRows.filterNot { isErrorRow(it.path) }.map(::treeRow),
        "errorTree" to treeRows.filter { isErrorRow(it.path) }.map(::treeRow),
        "customUses" to customUsesRows(treeRows, editing, node, base),
        "rows" to (
            editing.fields(node)?.let {
                formRows(
                    it,
                    value,
                    (editing.root["values"] as? JsonObject)?.keys?.toList().orEmpty(),
                    collectVisibilityIds(editing.root),
                    editing.dimensionPlaceholders(node),
                )
            } ?: emptyList()
            ),
        "palette" to (
            Palette.groups +
                listOfNotNull(
                    custom.keys.takeIf { it.isNotEmpty() }
                        ?.let { ids -> "My components" to ids.sorted().map { Palette.CUSTOM_PREFIX + it } },
                )
            ).map { (group, types) -> mapOf("name" to group, "types" to types) },
        "containers" to Palette.containers,
        "panelUrl" to "$base/screens/${editing.stored.id.urlEncoded()}/visual/panel?node=${node.urlEncoded()}",
        "visualProblems" to visualProblems,
        "notice" to notice,
        "isDraft" to (editing.stored.draftJson != null),
        "hasAi" to hasAi,
        "hasImageAi" to hasImageAi,
        "hasDraft" to (editing.stored.draftJson != null && editing.stored.liveJson != null),
        *timeFields("draftUpdatedAt", editing.stored.updatedAt).toTypedArray(),
        "newName" to value("__name").orEmpty(),
        "sources" to (editing.root["data"] as? JsonObject).orEmpty().map { (name, source) ->
            mapOf(
                "name" to name,
                "path" to "data.$name",
                "summary" to ((source as? JsonObject)?.get("url") as? JsonPrimitive)?.content.orEmpty(),
            )
        },
        "screenValues" to screenValuesRows(editing.root),
    )
}

private fun customUsesRows(treeRows: List<ScreenTree.Row>, editing: Editing, node: String, appBase: String) =
    treeRows.filter { it.component != null }.groupBy { it.component!! }.toSortedMap().map { (id, uses) ->
        mapOf(
            "id" to id,
            "count" to uses.size,
            "firstPath" to uses.first().path,
            "selected" to uses.any { it.path == node },
            // A draft-only component has no live definition yet: its JSON editor still opens it.
            "link" to (editing.componentLink(uses.first().path, appBase) ?: "$appBase/components/${id.urlEncoded()}"),
        )
    }

private fun screenValuesRows(root: JsonObject) = (root["values"] as? JsonObject).orEmpty().map { (name, value) ->
    val obj = value as? JsonObject
    val min = (obj?.get("min") as? JsonPrimitive)?.content ?: "0"
    val max = (obj?.get("max") as? JsonPrimitive)?.content ?: "100"
    val isAnim = obj?.containsKey("animate") == true
    val badge = if (isAnim) {
        val anim = obj?.get("animate") as? JsonObject
        "animate · ${(anim?.get("mode") as? JsonPrimitive)?.content ?: "pingPong"}"
    } else {
        "$min..$max"
    }
    val summary = if (isAnim) {
        val anim = obj?.get("animate") as? JsonObject
        val dur = (anim?.get("durationMs") as? JsonPrimitive)?.content ?: "2000"
        "${dur}ms · $min..$max"
    } else {
        val def = (obj?.get("default") as? JsonPrimitive)?.content ?: "0"
        "default $def"
    }
    mapOf("name" to name, "path" to "values.$name", "badge" to badge, "summary" to summary)
}

/** The screen's error list (`error`) and the components in it. */
private fun isErrorRow(path: String) = path == "error" || path.startsWith("error.")

/** One outline row for `visual.ftl`. */
private fun treeRow(it: ScreenTree.Row) = mapOf(
    "path" to it.path,
    "depth" to it.depth,
    "type" to it.type.orEmpty(),
    "label" to it.label,
    "component" to it.component.orEmpty(),
    "isContainer" to (it.type in Palette.containers),
    "isList" to (
        it.type == null && it.path != "data" && !it.path.startsWith("data.") &&
            it.path != "values" && !it.path.startsWith("values.")
        ),
)

internal fun collectVisibilityIds(root: JsonObject): List<String> {
    val ids = linkedSetOf<String>()
    fun walk(el: kotlinx.serialization.json.JsonElement?) {
        when (el) {
            is JsonObject -> {
                val vis = (el["modifier"] as? JsonObject)?.get("visibility") as? JsonObject
                val id = (vis?.get("id") as? JsonPrimitive)?.content?.trim()
                if (!id.isNullOrEmpty()) ids += id
                el.values.forEach(::walk)
            }
            is kotlinx.serialization.json.JsonArray -> el.forEach(::walk)
            else -> Unit
        }
    }
    walk(root["components"])
    return ids.toList()
}

/** Where the form re-renders itself (HTMX, variant changes). */
internal fun ApplicationCall.panelUrl(node: String) =
    "${appBase.ifEmpty { "/admin" }}/screens/${screenId.urlEncoded()}/visual/panel?node=${node.urlEncoded()}"
