package io.composecast.server.admin

import io.composecast.protocol.BrandConfig
import io.composecast.protocol.ComponentJson
import io.composecast.server.mcp.AppBuilding
import io.composecast.server.mcp.CheckResult
import io.composecast.server.mcp.ComponentSource
import io.composecast.server.mcp.MediaResult
import io.composecast.server.mcp.MediaSummary
import io.composecast.server.sdk.ModelFiles
import io.composecast.server.store.MediaStore
import io.composecast.templates.AppTemplates
import io.ktor.server.application.ApplicationCall
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * The MCP tools that build the rest of an app (T-094, ADR 0063): apps, brand, home screen, custom
 * components and media, for app [resolvedSlug], through the same checks and publishing as the panel.
 * Roles as in the panel: editors of the app write, its admins change the brand, server admins
 * (with an admin token) create apps.
 */
internal class AgentAppBuilding(
    private val call: ApplicationCall,
    private val identity: AgentTokens.Identity,
    private val stores: AdminStores,
    private val allPublishing: AppPublishing,
    private val resolvedSlug: String,
) : AppBuilding {
    private val screens by lazy { stores.screens.forApp(resolvedSlug) }
    private val settings by lazy { stores.settings.forApp(resolvedSlug) }
    private val publishing by lazy { allPublishing.forApp(resolvedSlug) }

    override fun canAdmin(): Boolean =
        minOf(identity.role, effectiveAppRole(identity.user, stores.apps, resolvedSlug)) == Role.ADMIN

    override fun templates(): List<String> = AppTemplates.all.map { it.id }

    override fun createApp(slug: String, name: String, template: String?): CheckResult {
        if (identity.role != Role.ADMIN || identity.user.role != Role.ADMIN) {
            return CheckResult(listOf("Only an admin token of a server admin can create apps."))
        }
        val cleanSlug = slug.trim().lowercase()
        val cleanName = name.trim()
        validateNewApp(cleanSlug, cleanName, template.orEmpty(), stores.apps)?.let { return CheckResult(listOf(it)) }
        stores.apps.create(cleanSlug, cleanName, by = identity.label)
        template?.let { applyTemplateToNewApp(it, cleanSlug, cleanName, stores, allPublishing) }
        return CheckResult(
            emptyList(),
            notes = listOfNotNull(template?.let { "The template's screens are drafts: publish them." }),
        )
    }

    override fun setAlias(alias: String, app: String, screen: String?): CheckResult {
        if (identity.role != Role.ADMIN || identity.user.role != Role.ADMIN) {
            return CheckResult(listOf("Only an admin token of a server admin can change live links."))
        }
        val problem = setLiveLink(alias.trim().lowercase(), app, screen, identity.label, stores, allPublishing)
        return CheckResult(listOfNotNull(problem))
    }

    override fun brandConfig(): String =
        Json.encodeToString(BrandConfig.serializer(), currentBrand(settings, stores.apps))

    override fun setBrand(json: String): CheckResult {
        if (!canAdmin()) return CheckResult(listOf("Only admins of this app can change its brand."))
        val brand = try {
            BrandJson.decodeFromString(BrandConfig.serializer(), json)
        } catch (e: SerializationException) {
            return CheckResult(listOf("Not a BrandConfig: ${e.message}"))
        } catch (e: IllegalArgumentException) {
            return CheckResult(listOf("Not a BrandConfig: ${e.message}"))
        }
        brand.problems().takeIf { it.isNotEmpty() }?.let { return CheckResult(it) }
        publishOrProblem { publishing.publishBrand(Json.encodeToString(BrandConfig.serializer(), brand)) }
            ?.let { return CheckResult(listOf(it)) }
        stores.apps.rename(resolvedSlug, brand.name)
        return CheckResult(emptyList())
    }

    override fun setHome(id: String): CheckResult {
        val stored = screens.get(id) ?: return CheckResult(listOf("No screen '$id'."))
        if (stored.liveJson == null) return CheckResult(listOf("Publish '$id' first: the home screen must be live."))
        publishOrProblem { publishing.setHome(id) }?.let { return CheckResult(listOf(it)) }
        return CheckResult(emptyList())
    }

    override fun deleteScreen(id: String): CheckResult {
        screens.get(id) ?: return CheckResult(listOf("No screen '$id'."))
        publishOrProblem { publishing.delete(id) }
            ?.let { return CheckResult(listOf(it.replace("Not published", "Not deleted"))) }
        call.draftUndoHistory.clear(id, resolvedSlug)
        return CheckResult(emptyList())
    }

    override fun component(id: String): ComponentSource? = stores.components?.forApp(resolvedSlug)?.get(id)?.let {
        ComponentSource(it.id, screenStatus(it), it.draftJson, it.liveJson)
    }

    override fun saveComponent(id: String, json: String): CheckResult {
        val components = stores.components?.forApp(resolvedSlug)
            ?: return CheckResult(listOf("Custom components are not enabled on this server."))
        if (components.get(id) == null && !COMPONENT_ID.matches(id)) {
            return CheckResult(listOf("id: '$id' is not a valid component id ([a-z0-9][a-z0-9_-]{0,63})"))
        }
        val checked = checkComponent(id, json, settings)
        val definition = checked.definition ?: return CheckResult(checked.problems)
        components.saveDraft(id, ComponentJson.encode(definition))
        return CheckResult(emptyList())
    }

    override fun publishComponent(id: String): CheckResult {
        val components = stores.components?.forApp(resolvedSlug)
            ?: return CheckResult(listOf("Custom components are not enabled on this server."))
        val stored = components.get(id) ?: return CheckResult(listOf("No component '$id'."))
        val json = stored.draftJson
            ?: return CheckResult(emptyList(), notes = listOf("No draft: '$id' is already live."))
        val checked = checkComponent(id, json, settings)
        val definition = checked.definition ?: return CheckResult(checked.problems)
        publishOrProblem { publishing.publishComponent(id, ComponentJson.encode(definition), identity.label) }
            ?.let { return CheckResult(listOf(it)) }
        return CheckResult(emptyList())
    }

    private fun mediaStore(slug: String = resolvedSlug): MediaStore? =
        (stores.media ?: call.application.attributes.getOrNull(MediaStoreKey))?.forApp(slug)

    override fun media(): List<MediaSummary> = mediaStore()?.list().orEmpty().map {
        MediaSummary(it.id, "/media/${it.id}", it.contentType, it.bytes.size, it.prompt)
    }

    override fun addMedia(bytes: ByteArray, description: String): MediaResult {
        val media = mediaStore() ?: return MediaResult(null, listOf("Media is not enabled on this server."))
        if (bytes.size > ImageAiClient.MAX_GENERATED_IMAGE_BYTES) {
            return MediaResult(null, listOf("The file is over 5 MB."))
        }
        val isModel = ModelFiles.isGlb(bytes)
        if (isModel) {
            ModelFiles.problem(bytes)?.let { return MediaResult(null, listOf("This 3D model cannot be shown: $it.")) }
        }
        val type = (if (isModel) ModelFiles.CONTENT_TYPE else ImageAiClient.detectMime(bytes))
            ?: return MediaResult(null, listOf("Not a PNG, JPEG or WebP image, nor a 3D model (.glb)."))
        val ext = when (type) {
            ModelFiles.CONTENT_TYPE -> "glb"
            "image/jpeg" -> "jpg"
            "image/webp" -> "webp"
            else -> "png"
        }
        val id = "${if (isModel) "model" else "img"}-${ImageAiClient.randomHex(12)}.$ext"
        media.save(id, type, bytes, description.trim())
        return MediaResult("/media/$id")
    }

    override fun copyMedia(fromApp: String, id: String): MediaResult {
        if (stores.apps.get(fromApp) == null) return MediaResult(null, listOf("Unknown app '$fromApp'."))
        val source = mediaStore(fromApp)?.get(id) ?: return MediaResult(null, listOf("No media '$id' in '$fromApp'."))
        val media = mediaStore() ?: return MediaResult(null, listOf("Media is not enabled on this server."))
        if (media.get(id) == null) media.save(id, source.contentType, source.bytes, source.prompt)
        return MediaResult("/media/$id")
    }
}

private val BrandJson = Json { ignoreUnknownKeys = false }
