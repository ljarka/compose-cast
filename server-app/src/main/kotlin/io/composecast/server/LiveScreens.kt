package io.composecast.server

import io.composecast.protocol.AppUpdate
import io.composecast.server.sdk.ScreenRegistry
import io.composecast.server.store.AppSlug
import io.composecast.server.store.AppStore
import io.composecast.server.store.MediaStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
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
    data class AppInfo(val slug: String, val name: String, val isDefault: Boolean, val aliasOf: String? = null)

    /** What an address `/{name}` serves: app [slug], opening [screen] (a live link's; null = its home). */
    data class Target(val name: String, val slug: String, val screen: String? = null)

    /** Live state of a single app: its registry, home screen id, and optional media store. */
    class AppSlot(
        val slug: String,
        initial: ScreenRegistry,
        initialHome: String? = null,
        val media: MediaStore? = null,
        /** Where this app's events are forwarded (ADR 0067), read per event; null = nowhere. */
        val eventTarget: () -> EventTarget? = { null },
    ) {
        private val ref = AtomicReference(initial)
        private val homeRef = AtomicReference(initialHome)

        // Starts at the clock, so a restarted server never repeats a revision a client has seen.
        private val revisionRef = AtomicLong(System.currentTimeMillis())

        val current: ScreenRegistry get() = ref.get()
        val homeScreen: String? get() = homeRef.get()

        /** Changes with every publish of this app (ADR 0065). */
        val revision: Long get() = revisionRef.get()

        fun replace(registry: ScreenRegistry) {
            ref.set(registry)
            revisionRef.incrementAndGet()
        }

        fun replaceHome(screenId: String?) {
            if (homeRef.getAndSet(screenId) != screenId) revisionRef.incrementAndGet()
        }
    }

    private val slots = ConcurrentHashMap<String, AppSlot>()

    private val changeCount = MutableStateFlow(0L)

    /** A new value after every publish, live link change or app removal: check [update] again. */
    val changes: StateFlow<Long> get() = changeCount

    /** Tells open apps to look again (`/updates`); called after a live link changed. */
    fun notifyChanged() = changeCount.update { it + 1 }

    /** What `/{name}` serves: an app or the app behind a live link; null when unknown. */
    fun target(name: String): Target? {
        if (appInfo(name) != null) return Target(name, name)
        return appStore?.alias(name)?.let { Target(name, it.app, it.screen) }
    }

    /** The message for an app connected to `/{name}`; null when the address serves nothing. */
    fun update(name: String): AppUpdate? {
        val target = target(name) ?: return null
        val slot = app(target.slug) ?: return null
        return AppUpdate(target.slug, slot.revision, target.screen)
    }

    /** Single-app / files-mode constructor (one `default` app). */
    constructor(
        initial: ScreenRegistry,
        previews: PreviewScreens = PreviewScreens(),
        initialHome: String? = null,
        media: MediaStore? = null,
    ) : this(previews, appStore = null, loadSlot = null) {
        slots[AppSlug.DEFAULT] = AppSlot(AppSlug.DEFAULT, initial, initialHome, media)
    }

    /** Lists every app hosted by this server (default first), then its live links. */
    fun apps(): List<AppInfo> = appStore
        ?.let { store ->
            store.list().map { AppInfo(it.slug, it.name, it.isDefault) } +
                store.aliases().map { AppInfo(it.alias, it.alias, isDefault = false, aliasOf = it.app) }
        }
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
        notifyChanged()
    }

    /** Atomically serves [registry] for the default app. */
    fun replace(registry: ScreenRegistry) {
        defaultSlug()?.let { replace(it, registry) }
    }

    /** Atomically switches which screen id is served for `main` in [slug]. */
    fun replaceHome(slug: String, screenId: String?) {
        app(slug)?.replaceHome(screenId)
        notifyChanged()
    }

    /** Atomically switches which screen id is served for `main` in the default app. */
    fun replaceHome(screenId: String?) {
        defaultSlug()?.let { replaceHome(it, screenId) }
    }

    /** Drops cached state and previews for [slug] (after deleting or reloading an app). */
    fun evict(slug: String) {
        slots.remove(slug)
        previews.revokeApp(slug)
        notifyChanged()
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
