package io.composecast.server

import io.composecast.protocol.PreviewIds
import io.composecast.server.sdk.ScreenRegistry
import io.composecast.server.store.AppSlug
import java.security.SecureRandom
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.HexFormat
import java.util.concurrent.ConcurrentHashMap

/**
 * Draft previews (T-045 B2, ADR 0027; live since T-032, ADR 0030; scoped per app since T-090):
 * an unguessable screen id `__preview-<token>` served by `GET /{slug}/screens/{id}` and
 * `/{slug}/screens/{id}/live` like any screen, in memory only (gone on restart, never in the
 * database or `/screens`). One id per `(owner, app, screen)`: it stays the same while the owner
 * edits, every [update] replaces the screen in place and extends it by [ttl]; [revoke] ends all of
 * an owner's previews across every app (logout). At most [max] at a time; the oldest go first.
 */
class PreviewScreens(
    private val clock: Clock = Clock.systemUTC(),
    private val ttl: Duration = Duration.ofMinutes(30),
    private val max: Int = 100,
) {
    private class Entry(val registry: ScreenRegistry, val expiresAt: Instant, val owner: String?, val appId: String)

    private val entries = ConcurrentHashMap<String, Entry>()
    private val random = SecureRandom()

    /** `owner + NUL + appId + NUL + screenId` → preview id. */
    private val byOwner = ConcurrentHashMap<String, String>()

    /** A fresh preview id; build the screen with it, then [put] it. */
    fun newId(): String = PREFIX + HexFormat.of().formatHex(ByteArray(16).also(random::nextBytes))

    /**
     * The preview of [screenId] in [appId] by [owner]: the current id while it is valid, else a
     * new one; [build] makes its registry for that id. Synchronized: two clicks give one id.
     */
    @Synchronized
    fun open(
        owner: String,
        screenId: String,
        appId: String = AppSlug.DEFAULT,
        build: (String) -> ScreenRegistry,
    ): String {
        val key = "$owner\u0000$appId\u0000$screenId"
        val id = byOwner[key]?.takeIf { get(it, appId) != null } ?: newId()
        put(id, build(id), owner, appId)
        byOwner[key] = id
        return id
    }

    /** Replaces the open preview of [screenId] in [appId] by [owner] (a saved edit); false when none. */
    @Synchronized
    fun update(
        owner: String,
        screenId: String,
        appId: String = AppSlug.DEFAULT,
        build: (String) -> ScreenRegistry,
    ): Boolean {
        val id = byOwner["$owner\u0000$appId\u0000$screenId"]?.takeIf { get(it, appId) != null } ?: return false
        put(id, build(id), owner, appId)
        return true
    }

    /** Ends every preview of [owner] at once (logout): open phones get "not found" on their next tick. */
    @Synchronized
    fun revoke(owner: String) {
        entries.entries.removeIf { it.value.owner == owner }
        byOwner.keys.removeIf { it.startsWith("$owner\u0000") }
    }

    /** Ends every preview of [appId] (when the app is deleted). */
    @Synchronized
    fun revokeApp(appId: String) {
        entries.entries.removeIf { it.value.appId == appId }
        byOwner.keys.removeIf { it.contains("\u0000$appId\u0000") }
    }

    fun put(id: String, registry: ScreenRegistry, owner: String? = null, appId: String = AppSlug.DEFAULT) {
        require(isPreview(id)) { "not a preview id: $id" }
        val now = clock.instant()
        entries.entries.removeIf { it.value.expiresAt <= now }
        while (entries.size >= max) {
            entries.entries.minByOrNull { it.value.expiresAt }?.let { entries.remove(it.key) } ?: break
        }
        entries[id] = Entry(registry, now.plus(ttl), owner, appId)
    }

    /** The registry serving preview [id] in [appId], or null (unknown, expired, or another app). */
    operator fun get(id: String, appId: String = AppSlug.DEFAULT): ScreenRegistry? {
        val entry = entries[id] ?: return null
        if (entry.expiresAt <= clock.instant()) {
            entries.remove(id)
            return null
        }
        return if (entry.appId == appId) entry.registry else null
    }

    companion object {
        const val PREFIX = PreviewIds.PREFIX

        fun isPreview(id: String) = PreviewIds.isPreview(id)
    }
}
