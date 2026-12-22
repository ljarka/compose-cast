package io.composecast.server

import io.composecast.protocol.UpgradeRequiredResponse
import io.composecast.server.admin.AdminAuth
import io.composecast.server.admin.AdminStores
import io.composecast.server.admin.AppPublishing
import io.composecast.server.admin.AuthoringStores
import io.composecast.server.admin.CachingPhoneRenderer
import io.composecast.server.admin.HttpPhoneRenderer
import io.composecast.server.admin.PhoneRenderer
import io.composecast.server.admin.RcPlayerAssets
import io.composecast.server.admin.ServerPassword
import io.composecast.server.admin.adminPanel
import io.composecast.server.sdk.DataSourceException
import io.composecast.server.sdk.HttpDataLoader
import io.composecast.server.sdk.HttpImageLoader
import io.composecast.server.sdk.HttpWebhook
import io.composecast.server.sdk.ScreenParameterException
import io.composecast.server.sdk.UnsupportedClientVersionException
import io.composecast.server.store.AgentTokenStore
import io.composecast.server.store.AiLessonStore
import io.composecast.server.store.AiTraceStore
import io.composecast.server.store.AppSlug
import io.composecast.server.store.AppStore
import io.composecast.server.store.ComponentStore
import io.composecast.server.store.MediaStore
import io.composecast.server.store.ScreenChatStore
import io.composecast.server.store.ScreenStore
import io.composecast.server.store.ServerSettingsStore
import io.composecast.server.store.SettingsStore
import io.composecast.server.store.UserStore
import io.ktor.http.CacheControl
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopping
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import kotlin.time.Duration.Companion.hours

/**
 * Configuration (environment variables):
 * - `PORT` (default 8080)
 * - `COMPOSECAST_DATA_DIR`: serve `screens/<id>.json` (+ optional `brand.json`) from this directory
 *   instead of the built-in demo screens (layout: ADR 0011).
 * - `COMPOSECAST_ALLOW_PRIVATE_IMAGE_HOSTS=true`: allow image URLs on loopback/private/link-local
 *   hosts (local development only; default false, T-026).
 * - `COMPOSECAST_RELOAD=false`: do not reload the data directory when its files change (default:
 *   reload, polled every 2 s; T-042). Files mode only.
 * - `COMPOSECAST_MODE`: `files` (default: serve `COMPOSECAST_DATA_DIR` read-only) or `admin`
 *   (T-007: `compose-cast.db` in `COMPOSECAST_DATA_DIR` is the source of truth; the first start
 *   imports the directory's screens and brand; the directory must be writable).
 * - Admin mode only: `COMPOSECAST_ADMIN_EMAIL` / `COMPOSECAST_ADMIN_PASSWORD` create the first
 *   admin account when there is none (required on the first start; ignored afterwards).
 *   `COMPOSECAST_ADMIN_ALLOW_HTTP=true`: the login cookie is not `Secure` (local testing without
 *   TLS; default false: the panel at `/admin` needs HTTPS or localhost).
 *   `COMPOSECAST_TRUSTED_PROXY_CIDRS`: comma-separated CIDRs for trusted reverse proxies. Only
 *   these peers may supply `X-Forwarded-For`; unset means use the socket peer address.
 *   `COMPOSECAST_PREVIEW_RENDERER_URL` (the image sets `http://preview-renderer:8090`, the
 *   service the distribution compose file starts, ADR 0059): the screen editor shows each screen
 *   in a phone frame (T-048). `COMPOSECAST_PREVIEW_RENDERER=0` turns it off (the compose file
 *   then also starts no renderer).
 */
fun main() {
    val port = System.getenv("PORT")?.toInt() ?: 8080
    // Built before the server starts: an invalid screen stops startup with a clear message.
    val allowPrivateImageHosts = System.getenv("COMPOSECAST_ALLOW_PRIVATE_IMAGE_HOSTS").toBoolean()
    val imageLoader = HttpImageLoader(allowPrivateHosts = allowPrivateImageHosts)
    val dataLoader = HttpDataLoader(allowPrivateHosts = allowPrivateImageHosts)
    val dataDir = System.getenv("COMPOSECAST_DATA_DIR")?.let(Path::of)
    var admin: AdminPanelConfig? = null
    var healthCheck: () -> Boolean = { true }
    var onStop: () -> Unit = {}
    val screens = when (val mode = System.getenv("COMPOSECAST_MODE") ?: "files") {
        "files" -> LiveScreens(
            loadScreens(dataDir, imageLoader = imageLoader, dataLoader = dataLoader),
        ).also { screens ->
            if (dataDir != null && System.getenv("COMPOSECAST_RELOAD")?.toBoolean() != false) {
                val reloader = DataDirReloader(
                    dataDir,
                    screens,
                    load = { loadScreens(it, imageLoader = imageLoader, dataLoader = dataLoader) },
                )
                reloader.start()
                onStop = reloader::stop
            }
        }
        "admin" -> {
            requireNotNull(dataDir) { "COMPOSECAST_MODE=admin needs COMPOSECAST_DATA_DIR (the database lives there)" }
            require(Files.isWritable(dataDir)) {
                "COMPOSECAST_MODE=admin writes ${AdminScreens.DATABASE_FILE} into COMPOSECAST_DATA_DIR ($dataDir), " +
                    "which is not writable: in Docker drop ':ro' from the volume and run " +
                    "'sudo chown -R 1000:1000 <data dir>'"
            }
            val database = AdminScreens.openDatabase(dataDir)
            RcPlayerAssets.cacheRoot = dataDir.resolve("cache")
            healthCheck = database::ping
            val appStore = AppStore(database)
            val serverSettings = ServerSettingsStore(database)
            val defaultApp = appStore.default()?.slug ?: AppSlug.DEFAULT
            val screenStore = ScreenStore(database).forApp(defaultApp)
            val settingsStore = SettingsStore(database).forApp(defaultApp)
            val componentStore = ComponentStore(database).forApp(defaultApp)
            val mediaStore = MediaStore(database).forApp(defaultApp)
            val adminScreens = AdminScreens(
                screenStore,
                settingsStore,
                imageLoader,
                dataLoader = dataLoader,
                components = componentStore,
                media = mediaStore,
                apps = appStore,
            )
            // Seed only a brand-new database (its app `default` exists): with 0 apps the import
            // would violate the apps foreign key, and an emptied app must not get the demo back.
            if (database.createdFresh) adminScreens.importIfEmpty(dataDir)
            val userStore = UserStore(database)
            userStore.deleteExpiredSessions()
            val auth = AdminAuth(userStore)
            auth.bootstrapFromEnv(System.getenv("COMPOSECAST_ADMIN_EMAIL"), System.getenv("COMPOSECAST_ADMIN_PASSWORD"))
            LiveScreens.fromStore(appStore) { slug ->
                loadAppSlot(
                    database,
                    appStore,
                    slug,
                    defaultApp,
                    adminScreens,
                    imageLoader,
                    dataLoader,
                )
            }.also { live ->
                // Fail fast on startup for the default app if one exists.
                live.defaultApp()
                admin = AdminPanelConfig(
                    auth,
                    AdminStores(appStore, serverSettings, screenStore, settingsStore, componentStore, mediaStore),
                    MultiAppPublishing(database, appStore, live, imageLoader, dataLoader),
                    allowHttp = System.getenv("COMPOSECAST_ADMIN_ALLOW_HTTP").toBoolean(),
                    // The wizard's API probe follows the image rule (T-026): private hosts only for local development.
                    allowPrivateApiHosts = allowPrivateImageHosts,
                    phoneRenderer = previewRendererUrl(System::getenv)?.let {
                        CachingPhoneRenderer(HttpPhoneRenderer(it))
                    },
                    trustedProxyCidrs = System.getenv("COMPOSECAST_TRUSTED_PROXY_CIDRS")
                        .orEmpty()
                        .split(',')
                        .map(String::trim)
                        .filter(String::isNotEmpty)
                        .toSet(),
                    pruneExpiredSessions = userStore::deleteExpiredSessions,
                    authoring = AuthoringStores(
                        ScreenChatStore(database).forApp(defaultApp),
                        AiLessonStore(database),
                        AgentTokenStore(database),
                        AiTraceStore(database),
                    ),
                )
            }
        }
        else -> error("COMPOSECAST_MODE must be 'files' or 'admin', was '$mode'")
    }
    embeddedServer(Netty, port = port, host = "0.0.0.0") {
        val events = EventForwarder(HttpWebhook(allowPrivateHosts = allowPrivateImageHosts))
        module(screens, admin, healthCheck = healthCheck, onStop = onStop, events = events)
    }.start(wait = true)
}

/** The admin panel of admin mode (T-007); `null` in files mode, where `/admin` does not exist. */
class AdminPanelConfig(
    val auth: AdminAuth,
    val stores: AdminStores,
    val publishing: AppPublishing,
    val allowHttp: Boolean = false,
    val allowPrivateApiHosts: Boolean = false,
    val phoneRenderer: PhoneRenderer? = null,
    /** Periodically removes expired admin sessions (T-053); null in tests without a background loop. */
    val pruneExpiredSessions: (() -> Int)? = null,
    /** CIDRs allowed to supply X-Forwarded-For for the admin login limiter. */
    val trustedProxyCidrs: Set<String> = emptySet(),
    /** T-079 phone chat history and T-080 lessons of the screen AI. */
    val authoring: AuthoringStores = AuthoringStores(),
)

fun Application.module(
    screens: LiveScreens,
    admin: AdminPanelConfig? = null,
    healthCheck: () -> Boolean = { true },
    onStop: () -> Unit = {},
    events: EventForwarder = EventForwarder(),
    serverPassword: ServerPassword? = admin?.let { ServerPassword(it.stores.serverSettings, it.trustedProxyCidrs) },
) {
    monitor.subscribe(ApplicationStopping) { onStop() }
    install(CallLogging)
    installLiveScreens()
    install(ContentNegotiation) {
        json(Json { prettyPrint = true })
    }
    install(StatusPages) {
        // A dynamic screen without a required query parameter: the client's fault.
        exception<ScreenParameterException> { call, cause ->
            call.respond(HttpStatusCode.BadRequest, mapOf("error" to cause.message))
        }
        // An external API failed and the screen has no `error` components (T-006); already logged.
        exception<DataSourceException> { call, cause ->
            call.respond(HttpStatusCode.BadGateway, mapOf("error" to cause.message))
        }
        // Client player RC API level is too old for the requested screen (T-004).
        exception<UnsupportedClientVersionException> { call, cause ->
            call.respond(
                HttpStatusCode.UpgradeRequired,
                UpgradeRequiredResponse(cause.message ?: "App update required", cause.minApiLevel),
            )
        }
        exception<Throwable> { call, cause ->
            call.application.environment.log.error("Unhandled error for ${call.request.local.uri}", cause)
            call.respond(HttpStatusCode.InternalServerError, mapOf("error" to "internal error"))
        }
    }
    configureRouting(screens, healthCheck, events, serverPassword)
    admin?.let {
        adminPanel(
            it.auth,
            it.stores,
            it.publishing,
            it.allowHttp,
            it.allowPrivateApiHosts,
            it.phoneRenderer,
            it.trustedProxyCidrs,
            it.authoring,
        )
        it.pruneExpiredSessions?.let { prune ->
            launch {
                while (isActive) {
                    delay(1.hours)
                    runCatching { withContext(Dispatchers.IO) { prune() } }
                        .onFailure { e -> environment.log.warn("Failed to prune expired sessions", e) }
                }
            }
        }
    }
}

/**
 * The phone preview renderer's address (T-048, ADR 0059): `COMPOSECAST_PREVIEW_RENDERER_URL` (set by
 * the image to the compose service), or null when it is empty or `COMPOSECAST_PREVIEW_RENDERER=0`.
 */
internal fun previewRendererUrl(env: (String) -> String?): String? = env("COMPOSECAST_PREVIEW_RENDERER_URL")?.takeIf {
    it.isNotBlank() &&
        env("COMPOSECAST_PREVIEW_RENDERER")?.trim() != "0"
}

private fun loadAppSlot(
    database: io.composecast.server.store.StoreDatabase,
    appStore: AppStore,
    slug: String,
    defaultApp: String,
    defaultAdmin: AdminScreens,
    imageLoader: HttpImageLoader,
    dataLoader: HttpDataLoader,
): LiveScreens.AppSlot {
    val appMedia = MediaStore(database).forApp(slug)
    val appAdmin = if (slug == defaultApp) {
        defaultAdmin
    } else {
        AdminScreens(
            ScreenStore(database).forApp(slug),
            SettingsStore(database).forApp(slug),
            imageLoader,
            dataLoader = dataLoader,
            components = ComponentStore(database).forApp(slug),
            media = appMedia,
            apps = appStore,
        )
    }
    val settings = SettingsStore(database).forApp(slug)
    return LiveScreens.AppSlot(slug, appAdmin.load(), appAdmin.homeScreen(), appMedia) { EventTarget.of(settings) }
}
