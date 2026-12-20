package io.composecast.server

import io.composecast.server.sdk.ScreenRegistry
import io.composecast.server.store.AppSlug
import io.composecast.server.store.AppStore
import io.composecast.server.store.MediaStore
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

/**
 * The registries currently served, keyed by app slug (T-090, ADR 0062).
 *
 * - **Files mode** (single-app constructor): one app (`default`), swapped atomically on reload.
 * - **Admin mode** ([fromStore]): backed by [AppStore]; each app's [AppSlot] is built lazily on
 *   first request and swapped atomically on publish (`replace`, `replaceHome`).
 */
class LiveScreens private constructor(
    val previews: PreviewScreens,
    private val appStore: AppStore?,
    private val loadSlot: ((String) -> AppSlot)?,
) {
    /** Public metadata of one served app (for `GET /apps` and `/brand`). */
    data class AppInfo(val slug: String, val name: String, val isDefault: Boolean)

    /** Live state of a single app: its registry, home screen id, and optional media store. */
    class AppSlot(
        val slug: String,
        initial: ScreenRegistry,
        initialHome: String? = null,
        val media: MediaStore? = null,
    ) {
        private val ref = AtomicReference(initial)
        private val homeRef = AtomicReference(initialHome)

        val current: ScreenRegistry get() = ref.get()
        val homeScreen: String? get() = homeRef.get()

        fun replace(registry: ScreenRegistry) = ref.set(registry)
        fun replaceHome(screenId: String?) = homeRef.set(screenId)
    }

    private val slots = ConcurrentHashMap<String, AppSlot>()

    /** Single-app / files-mode constructor (one `default` app). */
    constructor(
        initial: ScreenRegistry,
        previews: PreviewScreens = PreviewScreens(),
        initialHome: String? = null,
        media: MediaStore? = null,
    ) : this(previews, appStore = null, loadSlot = null) {
        slots[AppSlug.DEFAULT] = AppSlot(AppSlug.DEFAULT, initial, initialHome, media)
    }

    /** Lists every app hosted by this server (default first). */
    fun apps(): List<AppInfo> = appStore?.list()?.map { AppInfo(it.slug, it.name, it.isDefault) }
        ?: listOf(AppInfo(AppSlug.DEFAULT, slots[AppSlug.DEFAULT]?.current?.brand?.name ?: "App", isDefault = true))

    /** The default app's slug, or `null` when the server has 0 apps. */
    fun defaultSlug(): String? = if (appStore != null) appStore.default()?.slug else AppSlug.DEFAULT

    /** Metadata of [slug], or `null` if no such app exists. */
    fun appInfo(slug: String): AppInfo? = if (appStore != null) {
        appStore.get(slug)?.let { AppInfo(it.slug, it.name, it.isDefault) }
    } else if (slug == AppSlug.DEFAULT) {
        AppInfo(AppSlug.DEFAULT, slots[AppSlug.DEFAULT]?.current?.brand?.name ?: "App", isDefault = true)
    } else {
        null
    }

    /** The live [AppSlot] for [slug] (built lazily in admin mode), or `null` for an unknown app. */
    fun app(slug: String): AppSlot? {
        if (appStore != null) {
            if (appStore.get(slug) == null) {
                slots.remove(slug)
                return null
            }
            return slots.computeIfAbsent(slug) { requireNotNull(loadSlot)(it) }
        }
        return slots[slug]
    }

    /** The default app's [AppSlot], or `null` when 0 apps exist. */
    fun defaultApp(): AppSlot? = defaultSlug()?.let(::app)

    /** The registry serving [id] in [slug]: a draft preview's (T-045 B2) or the live one. */
    fun registryFor(slug: String, id: String): ScreenRegistry? =
        if (PreviewScreens.isPreview(id)) previews[id, slug] else app(slug)?.current

    /** Convenience for single-app / default-app callers (`RoutingTest`, `DataDirReloader`, etc.). */
    val current: ScreenRegistry get() = requireNotNull(defaultApp()) { "No default app configured" }.current

    /** Convenience for single-app / default-app callers. */
    val homeScreen: String? get() = defaultApp()?.homeScreen

    /** Convenience for single-app / default-app callers. */
    fun registryFor(id: String): ScreenRegistry? = defaultSlug()?.let { registryFor(it, id) }

    /** Atomically serves [registry] for [slug] from the next request on. */
    fun replace(slug: String, registry: ScreenRegistry) {
        app(slug)?.replace(registry)
    }

    /** Atomically serves [registry] for the default app. */
    fun replace(registry: ScreenRegistry) {
        defaultSlug()?.let { replace(it, registry) }
    }

    /** Atomically switches which screen id is served for `main` in [slug]. */
    fun replaceHome(slug: String, screenId: String?) {
        app(slug)?.replaceHome(screenId)
    }

    /** Atomically switches which screen id is served for `main` in the default app. */
    fun replaceHome(screenId: String?) {
        defaultSlug()?.let { replaceHome(it, screenId) }
    }

    /** Drops cached state and previews for [slug] (after deleting or reloading an app). */
    fun evict(slug: String) {
        slots.remove(slug)
        previews.revokeApp(slug)
    }

    companion object {
        /** Multi-app admin mode: apps come from [appStore], each loaded lazily via [loadSlot]. */
        fun fromStore(
            appStore: AppStore,
            previews: PreviewScreens = PreviewScreens(),
            loadSlot: (slug: String) -> AppSlot,
        ): LiveScreens = LiveScreens(previews, appStore, loadSlot)
    }
}
