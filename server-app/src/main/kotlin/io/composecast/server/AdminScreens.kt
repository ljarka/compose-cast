package io.composecast.server

import io.composecast.protocol.BrandConfig
import io.composecast.protocol.ChromeJson
import io.composecast.protocol.Component
import io.composecast.protocol.ComponentDefinition
import io.composecast.protocol.ComponentJson
import io.composecast.protocol.Live
import io.composecast.protocol.NavigationConfig
import io.composecast.protocol.Padding
import io.composecast.protocol.ScreenDefinition
import io.composecast.protocol.ScreenJson
import io.composecast.server.admin.AdminAuth
import io.composecast.server.admin.AppPublishing
import io.composecast.server.admin.PublishException
import io.composecast.server.admin.ScreenPublishing
import io.composecast.server.sdk.CustomComponents
import io.composecast.server.sdk.DataLoader
import io.composecast.server.sdk.HttpDataLoader
import io.composecast.server.sdk.HttpImageLoader
import io.composecast.server.sdk.ImageLoader
import io.composecast.server.sdk.ImageMode
import io.composecast.server.sdk.RemoteScreen
import io.composecast.server.sdk.RenderContext
import io.composecast.server.sdk.ScreenRegistry
import io.composecast.server.sdk.composeCast
import io.composecast.server.store.AppStore
import io.composecast.server.store.ComponentStore
import io.composecast.server.store.MediaStore
import io.composecast.server.store.ScreenStore
import io.composecast.server.store.SettingsStore
import io.composecast.server.store.StoreDatabase
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import java.nio.file.Path
import kotlin.io.path.isDirectory

/**
 * Admin mode (T-007, ADR 0016): the database in the data directory is the source of truth. On the
 * first start it imports the directory (`screens/<id>.json` + `brand.json`) (validated like files
 * mode); afterwards the files are ignored and screens change only through the store.
 */
class AdminScreens(
    private val screens: ScreenStore,
    private val settings: SettingsStore,
    private val imageLoader: ImageLoader = HttpImageLoader(),
    private val dataLoader: DataLoader = HttpDataLoader,
    private val env: (String) -> String? = System::getenv,
    /** Custom components (T-049, ADR 0033); null = none (tests of screens only). */
    private val components: ComponentStore? = null,
    /** Stored media assets (AI-generated images served at `/media/{id}`); null = none. */
    private val media: MediaStore? = null,
    /** Apps table (T-089); when set, `apps.name` is kept in sync with the published brand's name. */
    private val apps: AppStore? = null,
) {
    /** Slug of the app this [AdminScreens] manages. */
    val appId: String get() = screens.appId

    private val effectiveImageLoader: ImageLoader = if (media == null) {
        imageLoader
    } else {
        ImageLoader { url ->
            if (url.startsWith("/media/")) {
                val id = url.removePrefix("/media/")
                media.get(id)?.bytes ?: throw IllegalArgumentException("Media asset '$url' not found")
            } else {
                imageLoader.load(url)
            }
        }
    }

    /** Imports [dataDir] when the database has no screens yet; returns the number of imported screens. */
    fun importIfEmpty(dataDir: Path): Int {
        if (!screens.isEmpty() || !dataDir.resolve("screens").isDirectory()) return 0
        val files = loadScreens(dataDir, effectiveImageLoader, dataLoader) // validates everything first
        files.brand?.let {
            settings[SettingsStore.BRAND] = Json.encodeToString(BrandConfig.serializer(), it)
            if (it.name.isNotBlank()) apps?.rename(screens.appId, it.name)
        }
        files.navigation.takeIf { it.items.isNotEmpty() }?.let {
            settings[SettingsStore.NAVIGATION] =
                ChromeJson.encode(it)
        }
        components?.publishAll(files.components().mapValues { ComponentJson.encode(it.value) }, by = IMPORT)
        screens.publishAll(files.definitions().mapValues { ScreenJson.encode(it.value) }, by = IMPORT)
        log.info("Imported {} screens from {} into the admin database", files.ids().size, dataDir)
        return files.ids().size
    }

    /** The configured home screen id (served for `main`), or null when `main` itself is used. */
    fun homeScreen(): String? = settings[SettingsStore.HOME_SCREEN]?.takeIf { it.isNotBlank() }

    /** Sets [id] as the home screen (served for `main`) if it is currently live. */
    fun setHome(id: String, serve: (String?) -> Unit) = synchronized(publishLock) {
        require(screens.live().containsKey(id)) { "Screen '$id' must be published before setting it as home" }
        settings[SettingsStore.HOME_SCREEN] = id
        serve(id)
    }

    /** Removes screen [id] (refusing the current home screen) and [serve]s the remaining live screens. */
    fun delete(id: String, serve: (ScreenRegistry) -> Unit) = synchronized(publishLock) {
        val home = homeScreen() ?: "main"
        require(id != home) { "Cannot remove the home screen '$id'; set another screen as home first" }
        val registry = build(screens.live() - id)
        screens.delete(id)
        serve(registry)
    }

    /** The registry of the live screens and brand in the database. */
    fun load(): ScreenRegistry = build(screens.live())

    /** Serializes publishes: build → write → serve must not interleave (a slower one would win with stale data). */
    private val publishLock = Any()

    /**
     * T-007 A4: makes [json] the live version of [id] **only if** all live screens still build with
     * it (e.g. a `{{secret.X}}` must be set); then [serve]s the new registry. On failure nothing changed.
     * Publishing the first live screen of an app without a configured home screen makes it the home screen.
     */
    fun publish(id: String, json: String, by: String, serve: (ScreenRegistry) -> Unit) = synchronized(publishLock) {
        val liveBefore = screens.live()
        val registry = build(liveBefore + (id to json))
        screens.publish(id, json, by)
        if (liveBefore.isEmpty() && homeScreen() == null) {
            settings[SettingsStore.HOME_SCREEN] = id
        }
        serve(registry)
    }

    /** Like [publish] for revision [revisionId] of [id] (a pending draft is kept). */
    fun rollback(id: String, revisionId: Int, by: String, serve: (ScreenRegistry) -> Unit) = synchronized(publishLock) {
        val revision = requireNotNull(screens.revision(id, revisionId)) { "Screen '$id' has no revision $revisionId" }
        val registry = build(screens.live() + (id to revision.json))
        screens.rollback(id, revisionId, by)
        serve(registry)
    }

    /**
     * T-007 A5: makes [brandJson] (`BrandConfig` JSON) the brand of every screen and `/brand`, like
     * [publish]: built first (all static screens re-render with it), written only if that works.
     */
    fun publishBrand(brandJson: String, serve: (ScreenRegistry) -> Unit) = synchronized(publishLock) {
        val brand = Json.decodeFromString(BrandConfig.serializer(), brandJson)
        require(brand.problems().isEmpty()) { brand.problems().joinToString("; ") }
        val registry = build(screens.live(), brandJson)
        settings[SettingsStore.BRAND] = brandJson
        if (brand.name.isNotBlank()) apps?.rename(screens.appId, brand.name)
        serve(registry)
    }

    /**
     * T-086: makes [navigationJson] (`NavigationConfig` JSON) the app's bottom navigation bar, like
     * [publishBrand]: built first (every item must open a live screen), written only if that works.
     */
    fun publishNavigation(navigationJson: String, serve: (ScreenRegistry) -> Unit) = synchronized(publishLock) {
        val navigation = ChromeJson.decodeNavigation(navigationJson, "navigation")
        val stored = ChromeJson.encode(navigation)
        val registry = build(screens.live(), navigationJson = stored)
        settings[SettingsStore.NAVIGATION] = stored
        serve(registry)
    }

    /**
     * T-045 B2: a one-screen registry serving [json] (checked like a draft) as [previewId], with the
     * live brand; nothing is written. Navigation from it goes to the live screens.
     */

    /**
     * [json] as the one screen of a preview registry, served as [previewId] and **live** (T-032,
     * ADR 0030): re-rendered every [PREVIEW_EVERY_MS] (or the draft's own faster `live`), so an
     * open phone shows each saved edit. The stored draft is not changed.
     */
    fun preview(json: String, previewId: String): ScreenRegistry = composeCast(effectiveImageLoader, dataLoader, env) {
        settings[SettingsStore.BRAND]?.let { brand(Json.decodeFromString(BrandConfig.serializer(), it)) }
        liveComponents().forEach(::component)
        val draft = ScreenJson.decode(json, source = "preview")
        val live = screens.liveById()
        includable { id -> if (id == draft.id) draft else live(id) }
        val everyMs = minOf(draft.live?.everyMs ?: PREVIEW_EVERY_MS, PREVIEW_EVERY_MS)
        screen(draft.copy(id = previewId, live = Live(everyMs)))
    }

    /** Renders [json] once (with default param values) and returns the decoded Remote Compose tree. */
    fun describe(json: String): String {
        val rendered = renderOnce(json)
        return "size: ${rendered.size} bytes\netag: ${rendered.etag}\n\n${rendered.describe()}"
    }

    /** T-048: [json] rendered once (default params, live brand) as the RC document an app would get. */
    fun document(json: String, clientImages: Boolean = false): ByteArray = renderOnce(json, clientImages).document

    private fun renderOnce(json: String, clientImages: Boolean = false): RemoteScreen {
        val definition = ScreenJson.decode(json, source = "describe")
        val imageLoaderForRender = if (clientImages) {
            ImageLoader {
                error("client images enabled")
            }
        } else {
            effectiveImageLoader
        }
        val registry = composeCast(imageLoaderForRender, dataLoader, env) {
            settings[SettingsStore.BRAND]?.let { brand(Json.decodeFromString(BrandConfig.serializer(), it)) }
            liveComponents().forEach(::component)
            includable(screens.liveById())
            screen(definition)
        }
        val defaults = definition.params.mapValues { it.value.default.orEmpty() }
        val mode = if (clientImages) ImageMode.ClientNamed else ImageMode.Embedded
        return requireNotNull(
            registry.render(definition.id, RenderContext(params = defaults, imageMode = mode)),
        )
    }

    /** Screens in id order, as [load] after a restart would serve them. */
    private fun build(
        live: Map<String, String>,
        brandJson: String? = settings[SettingsStore.BRAND],
        liveComponents: Map<String, String> = components?.live().orEmpty(),
        navigationJson: String? = settings[SettingsStore.NAVIGATION],
    ): ScreenRegistry = composeCast(effectiveImageLoader, dataLoader, env) {
        brandJson?.let {
            val stored = Json.decodeFromString(BrandConfig.serializer(), it)
            val appName = apps?.get(screens.appId)?.name?.takeIf { n -> n.isNotBlank() }
            brand(if (appName != null) stored.copy(name = appName) else stored)
        }
        liveComponents.toSortedMap().forEach { (id, json) -> component(ComponentJson.decode(json, "component '$id'")) }
        live.toSortedMap().forEach { (id, json) -> screen(ScreenJson.decode(json, source = "screen '$id'")) }
        navigationJson?.let { navigation(ChromeJson.decodeNavigation(it, "navigation")) }
    }

    private fun liveComponents(): List<ComponentDefinition> =
        components?.live().orEmpty().map { (id, json) -> ComponentJson.decode(json, "component '$id'") }

    private val componentStore get() = checkNotNull(components) { "custom components are not enabled" }

    /**
     * T-049: makes [json] (a checked `ComponentDefinition`) the live version of component [id] only if
     * every live screen still builds with it; then [serve]s the new registry. On failure nothing changed.
     */
    fun publishComponent(id: String, json: String, by: String, serve: (ScreenRegistry) -> Unit) =
        synchronized(publishLock) {
            val store = componentStore
            val registry = build(screens.live(), liveComponents = store.live() + (id to json))
            store.publish(id, json, by)
            serve(registry)
        }

    /** Like [publishComponent] for revision [revisionId] of component [id]. */
    fun rollbackComponent(id: String, revisionId: Int, by: String, serve: (ScreenRegistry) -> Unit) =
        synchronized(publishLock) {
            val store = componentStore
            val revision =
                requireNotNull(store.revision(id, revisionId)) { "Component '$id' has no revision $revisionId" }
            val registry = build(screens.live(), liveComponents = store.live() + (id to revision.json))
            store.rollback(id, revisionId, by)
            serve(registry)
        }

    /** Removes component [id]; refused (nothing changes) while a live screen uses it. */
    fun deleteComponent(id: String, serve: (ScreenRegistry) -> Unit) = synchronized(publishLock) {
        val store = componentStore
        val registry = build(screens.live(), liveComponents = store.live() - id)
        store.delete(id)
        serve(registry)
    }

    /**
     * T-049: [json] (a checked draft `ComponentDefinition`) rendered alone on a screen with its sample
     * arguments, with the live brand: the document for the phone frame. Nothing saved.
     */
    fun componentDocument(json: String): ByteArray {
        val definition = ComponentJson.decode(json, source = "component")
        val screen = ScreenDefinition(
            id = "__component-${definition.id}",
            title = definition.title,
            // The component alone with a frame of screen background: `componentThumbnail` crops by it.
            padding = Padding(16),
            components = listOf(Component.Custom(definition.id, CustomComponents.sampleArgs(definition))),
        )
        val registry = composeCast(effectiveImageLoader, dataLoader, env) {
            settings[SettingsStore.BRAND]?.let { brand(Json.decodeFromString(BrandConfig.serializer(), it)) }
            component(definition)
            screen(screen)
        }
        return requireNotNull(registry.render(screen.id)).document
    }

    companion object {
        /** `published_by` of rows created by the first-start import. */
        const val IMPORT = "import"
        const val DATABASE_FILE = "compose-cast.db"

        /** How often an open draft preview is re-rendered: a saved edit shows within this (T-032). */
        const val PREVIEW_EVERY_MS = 500
        private val log = LoggerFactory.getLogger(AdminScreens::class.java)

        fun openDatabase(dataDir: Path): StoreDatabase = StoreDatabase.open(dataDir.resolve(DATABASE_FILE))

        fun open(
            dataDir: Path,
            imageLoader: ImageLoader = HttpImageLoader(),
            dataLoader: DataLoader = HttpDataLoader,
        ): AdminScreens {
            val database = openDatabase(dataDir)
            return AdminScreens(
                ScreenStore(database),
                SettingsStore(database),
                imageLoader,
                dataLoader,
                components = ComponentStore(database),
                media = MediaStore(database),
            )
        }
    }
}

/** The live screens, for a preview: it shows the live version of the screens it includes. Read when first needed. */
private fun ScreenStore.liveById(): (String) -> ScreenDefinition? {
    val live by lazy { live() }
    return { id -> live[id]?.let { ScreenJson.decode(it, source = "screen '$id'") } }
}

/**
 * The first admin account from `COMPOSECAST_ADMIN_EMAIL` / `COMPOSECAST_ADMIN_PASSWORD` (ADR 0016):
 * required while there is no account (fail fast: nobody could log in), ignored afterwards.
 */
internal fun AdminAuth.bootstrapFromEnv(email: String?, password: String?) {
    val log = LoggerFactory.getLogger(AdminScreens::class.java)
    if (hasAccounts()) {
        if (email != null) log.info("Admin accounts exist; COMPOSECAST_ADMIN_EMAIL/PASSWORD are ignored")
        return
    }
    require(!email.isNullOrBlank() && !password.isNullOrEmpty()) {
        "COMPOSECAST_MODE=admin has no account yet: set COMPOSECAST_ADMIN_EMAIL and COMPOSECAST_ADMIN_PASSWORD " +
            "(at least ${AdminAuth.MIN_PASSWORD_LENGTH} characters) for the first admin"
    }
    bootstrapAdmin(email, password)
    log.info("Created the first admin account {}", email.trim().lowercase())
}

/** [ScreenPublishing] for `server-admin`: publishes through [AdminScreens] and swaps [live]. */
class AdminPublishing(private val admin: AdminScreens, private val live: LiveScreens) : ScreenPublishing {
    private val log = LoggerFactory.getLogger(AdminPublishing::class.java)
    private val appId: String get() = admin.appId

    override fun publish(id: String, json: String, by: String) = failsAsPublishException {
        admin.publish(id, json, by) { registry ->
            live.replace(appId, registry)
            live.replaceHome(appId, admin.homeScreen())
        }
    }

    override fun rollback(id: String, revisionId: Int, by: String) = failsAsPublishException {
        admin.rollback(id, revisionId, by) { registry ->
            live.replace(appId, registry)
            live.replaceHome(appId, admin.homeScreen())
        }
    }

    override fun publishBrand(brandJson: String) = failsAsPublishException {
        admin.publishBrand(brandJson) { live.replace(appId, it) }
    }

    override fun publishNavigation(navigationJson: String) = failsAsPublishException {
        admin.publishNavigation(navigationJson) { live.replace(appId, it) }
    }

    override fun navigation(): NavigationConfig = live.app(appId)?.current?.navigation ?: NavigationConfig.EMPTY

    override fun preview(json: String, owner: String): String {
        var id = ""
        failsAsPublishException { id = live.previews.open(owner, screenId(json), appId) { admin.preview(json, it) } }
        return id
    }

    override fun updatePreview(json: String, owner: String) {
        try {
            live.previews.update(owner, screenId(json), appId) { admin.preview(json, it) }
        } catch (e: Exception) {
            // The draft is saved; the phone keeps the last preview that built (e.g. a missing secret).
            log.warn("Preview not updated: {}", e.message)
        }
    }

    override fun stopPreviews(owner: String) = live.previews.revoke(owner)

    private fun screenId(json: String) = ScreenJson.decode(json, source = "preview").id

    override fun publishComponent(id: String, json: String, by: String) = failsAsPublishException {
        admin.publishComponent(id, json, by) { live.replace(appId, it) }
    }

    override fun rollbackComponent(id: String, revisionId: Int, by: String) = failsAsPublishException {
        admin.rollbackComponent(id, revisionId, by) { live.replace(appId, it) }
    }

    override fun deleteComponent(id: String) = failsAsPublishException {
        admin.deleteComponent(id) { live.replace(appId, it) }
    }

    override fun componentDocument(json: String): ByteArray {
        var result = ByteArray(0)
        failsAsPublishException { result = admin.componentDocument(json) }
        return result
    }

    override fun setHome(id: String) = failsAsPublishException {
        admin.setHome(id) { live.replaceHome(appId, it) }
    }

    override fun delete(id: String) = failsAsPublishException {
        admin.delete(id) { live.replace(appId, it) }
    }

    override fun describe(json: String): String {
        var result = ""
        failsAsPublishException { result = admin.describe(json) }
        return result
    }

    override fun document(json: String, clientImages: Boolean): ByteArray {
        var result = ByteArray(0)
        failsAsPublishException { result = admin.document(json, clientImages) }
        return result
    }

    /** Building fails with IllegalArgumentException/IllegalStateException (validation, secrets, dates). */
    private inline fun failsAsPublishException(block: () -> Unit) = try {
        block()
    } catch (e: IllegalArgumentException) {
        throw PublishException(e.message ?: "invalid screen", e)
    } catch (e: IllegalStateException) {
        throw PublishException(e.message ?: "invalid screen", e)
    }
}

/**
 * Multi-app [AppPublishing] (T-091, ADR 0062): creates an [AdminPublishing] for any app slug and
 * evicts cached live state and previews when an app is deleted.
 */
class MultiAppPublishing(
    private val database: StoreDatabase,
    private val apps: AppStore,
    private val live: LiveScreens,
    private val imageLoader: ImageLoader = HttpImageLoader(),
    private val dataLoader: DataLoader = HttpDataLoader,
    private val env: (String) -> String? = System::getenv,
) : AppPublishing {
    private val cache = java.util.concurrent.ConcurrentHashMap<String, AdminPublishing>()

    override fun forApp(slug: String): ScreenPublishing = cache.computeIfAbsent(slug) {
        val admin = AdminScreens(
            ScreenStore(database).forApp(it),
            SettingsStore(database).forApp(it),
            imageLoader,
            dataLoader,
            env,
            components = ComponentStore(database).forApp(it),
            media = MediaStore(database).forApp(it),
            apps = apps,
        )
        AdminPublishing(admin, live)
    }

    override fun onAppDeleted(slug: String) {
        cache.remove(slug)
        live.evict(slug)
    }

    override fun onAliasesChanged() = live.notifyChanged()

    override fun stopAllPreviews(owner: String) = live.previews.revoke(owner)
}
