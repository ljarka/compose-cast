package io.composecast.server.store

import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.time.Clock
import java.time.Instant

/**
 * Validation and reserved words for app URL slugs (ADR 0062 §2).
 * Single source of truth used by [AppStore], admin forms, and routing.
 */
object AppSlug {
    /** Slug of the migrated / initial app. */
    const val DEFAULT = "default"

    val PATTERN = Regex("[a-z][a-z0-9-]{1,31}")

    val RESERVED: Set<String> = setOf(
        "admin",
        "apps",
        "screens",
        "brand",
        "navigation",
        "connect",
        "version",
        "health",
        "media",
        "api",
        "static",
        "assets",
        "play",
        "events",
        "updates",
    )

    /** Returns a human-readable problem message, or `null` when [slug] is valid. */
    fun validate(slug: String): String? = when {
        !PATTERN.matches(slug) ->
            "must start with a lowercase letter, contain only a-z, 0-9 and '-', and be 2–32 characters"
        slug in RESERVED -> "'$slug' is reserved by the server"
        else -> null
    }

    fun isValid(slug: String): Boolean = validate(slug) == null
}

/**
 * Apps hosted by this server and per-app edit/admin memberships (ADR 0062, T-089).
 *
 * `apps.name` is the single source of truth for an app's display name.
 * Deleting the default app is refused while other apps exist (make another default first),
 * but deleting the last remaining app on the server is allowed (leaving 0 apps).
 */
class AppStore(private val database: StoreDatabase, private val clock: Clock = Clock.systemUTC()) {
    data class App(
        val slug: String,
        val name: String,
        val isDefault: Boolean,
        val createdAt: Instant,
        val createdBy: String?,
    )

    /** A live link (ADR 0065): `/{alias}` serves [app], opening [screen] (null = the app's home screen). */
    data class Alias(
        val alias: String,
        val app: String,
        val screen: String?,
        val updatedAt: Instant,
        val updatedBy: String?,
    )

    data class Member(val appId: String, val userId: Int, val role: String)

    /** All apps, default first, then by slug (cached until the next change through an [AppStore]). */
    fun list(): List<App> {
        val version = database.appsVersion.get()
        database.appsCache.get()?.takeIf { it.first == version }?.let { return it.second }
        val apps = database.tx {
            Apps.selectAll()
                .orderBy(Apps.isDefault to SortOrder.DESC, Apps.id to SortOrder.ASC)
                .map(::app)
        }
        // A change committed meanwhile bumped the version: this (maybe stale) list is not kept.
        if (database.appsVersion.get() == version) database.appsCache.set(version to apps)
        return apps
    }

    fun get(slug: String): App? = list().firstOrNull { it.slug == slug }

    /** The default app, or `null` when the server has 0 apps. */
    fun default(): App? = list().firstOrNull { it.isDefault }

    /** Runs a change of the apps table and invalidates the [list] cache once it is committed. */
    private fun <T> change(block: JdbcTransaction.() -> T): T = try {
        database.tx(block)
    } finally {
        database.appsVersion.incrementAndGet()
    }

    /**
     * Creates a new app with immutable [slug] and display [name].
     * If no apps exist yet, the new app becomes the default.
     */
    fun create(slug: String, name: String, by: String? = null): App {
        AppSlug.validate(slug)?.let { throw IllegalArgumentException("Invalid app slug '$slug': $it") }
        val trimmedName = name.trim()
        require(trimmedName.isNotEmpty()) { "App name must not be blank" }
        val now = Instant.now(clock)
        return change {
            require(Apps.selectAll().where { Apps.id eq slug }.empty()) {
                "App '$slug' already exists"
            }
            require(AppAliases.selectAll().where { AppAliases.alias eq slug }.empty()) {
                "'$slug' is already a live link"
            }
            val first = Apps.selectAll().empty()
            Apps.insert {
                it[id] = slug
                it[Apps.name] = trimmedName
                it[isDefault] = first
                it[createdAt] = now.toString()
                it[createdBy] = by
            }
            App(slug, trimmedName, isDefault = first, createdAt = now, createdBy = by)
        }
    }

    /** Renames [slug] to [name] (`apps.name` = single source of truth). Returns false if missing. */
    fun rename(slug: String, name: String): Boolean {
        val trimmedName = name.trim()
        require(trimmedName.isNotEmpty()) { "App name must not be blank" }
        return change {
            Apps.update({ Apps.id eq slug }) { it[Apps.name] = trimmedName } > 0
        }
    }

    /** Makes [slug] the default app; returns false if [slug] does not exist. */
    fun setDefault(slug: String): Boolean = change {
        if (Apps.selectAll().where { Apps.id eq slug }.empty()) return@change false
        Apps.update({ Apps.isDefault eq true }) { it[isDefault] = false }
        Apps.update({ Apps.id eq slug }) { it[isDefault] = true } > 0
    }

    /**
     * Deletes [slug] and every per-app row in one transaction.
     * Refuses to delete the default app while other apps exist (make another default first),
     * but allows deleting the last remaining app on the server (leaving 0 apps).
     */
    fun delete(slug: String): Boolean = change {
        val target = Apps.selectAll().where { Apps.id eq slug }.singleOrNull() ?: return@change false
        check(!(target[Apps.isDefault] && Apps.selectAll().count() > 1)) {
            "Cannot delete the default app '$slug' while other apps exist; make another app default first."
        }
        val links = AppAliases.selectAll().where { AppAliases.appId eq slug }.map { it[AppAliases.alias] }
        check(links.isEmpty()) {
            "Cannot delete '$slug': live link ${links.joinToString {
                "'$it'"
            }} points to it; change or remove it first."
        }
        AppMembers.deleteWhere { AppMembers.appId eq slug }
        MediaAssets.deleteWhere { MediaAssets.appId eq slug }
        AiTurnTraces.deleteWhere { AiTurnTraces.appId eq slug }
        ScreenChatTurns.deleteWhere { ScreenChatTurns.appId eq slug }
        AppSettings.deleteWhere { AppSettings.appId eq slug }
        ComponentHistory.deleteWhere { ComponentHistory.appId eq slug }
        Components.deleteWhere { Components.appId eq slug }
        ScreenHistory.deleteWhere { ScreenHistory.appId eq slug }
        Screens.deleteWhere { Screens.appId eq slug }
        Apps.deleteWhere { Apps.id eq slug } > 0
    }

    /** All live links by name (cached like [list]). */
    fun aliases(): List<Alias> {
        val version = database.appsVersion.get()
        database.aliasesCache.get()?.takeIf { it.first == version }?.let { return it.second }
        val aliases = database.tx {
            AppAliases.selectAll().orderBy(AppAliases.alias to SortOrder.ASC).map(::alias)
        }
        if (database.appsVersion.get() == version) database.aliasesCache.set(version to aliases)
        return aliases
    }

    fun alias(name: String): Alias? = aliases().firstOrNull { it.alias == name }

    /**
     * Points live link [name] at [app] (created when missing), opening [screen] (null = the app's
     * home screen). The caller checks that the screen is published. Throws [IllegalArgumentException].
     */
    fun setAlias(name: String, app: String, screen: String? = null, by: String? = null): Alias {
        AppSlug.validate(name)?.let { throw IllegalArgumentException("Invalid live link '$name': $it") }
        val now = Instant.now(clock)
        return change {
            require(!Apps.selectAll().where { Apps.id eq app }.empty()) { "Unknown app '$app'" }
            require(Apps.selectAll().where { Apps.id eq name }.empty()) { "'$name' is already an app" }
            AppAliases.deleteWhere { AppAliases.alias eq name }
            AppAliases.insert {
                it[AppAliases.alias] = name
                it[appId] = app
                it[screenId] = screen
                it[updatedAt] = now.toString()
                it[updatedBy] = by
            }
            Alias(name, app, screen, now, by)
        }
    }

    /** Removes live link [name]; false when there is none. */
    fun deleteAlias(name: String): Boolean = change { AppAliases.deleteWhere { AppAliases.alias eq name } > 0 }

    /** Explicit per-app edit/admin memberships of [slug]. */
    fun members(slug: String): List<Member> = database.tx {
        AppMembers.selectAll()
            .where { AppMembers.appId eq slug }
            .orderBy(AppMembers.userId to SortOrder.ASC)
            .map(::member)
    }

    /** Explicit per-app memberships of [userId]. */
    fun membershipsFor(userId: Int): List<Member> = database.tx {
        AppMembers.selectAll()
            .where { AppMembers.userId eq userId }
            .orderBy(AppMembers.appId to SortOrder.ASC)
            .map(::member)
    }

    /** Explicit per-app role of [userId] on [slug], or `null` (default read-only `viewer`). */
    fun roleFor(userId: Int, slug: String): String? = database.tx {
        AppMembers.selectAll()
            .where { (AppMembers.appId eq slug) and (AppMembers.userId eq userId) }
            .singleOrNull()?.get(AppMembers.role)
    }

    /** Grants [userId] the per-app [role] (`editor` or `admin`) on [slug]. */
    fun setMember(slug: String, userId: Int, role: String) {
        require(role in ALLOWED_MEMBER_ROLES) { "Per-app role must be one of $ALLOWED_MEMBER_ROLES, was '$role'" }
        database.tx {
            val updated = AppMembers.update({ (AppMembers.appId eq slug) and (AppMembers.userId eq userId) }) {
                it[AppMembers.role] = role
            }
            if (updated == 0) {
                AppMembers.insert {
                    it[appId] = slug
                    it[AppMembers.userId] = userId
                    it[AppMembers.role] = role
                }
            }
        }
    }

    /** Revokes [userId]'s explicit edit/admin membership on [slug] (reverts to default read-only). */
    fun removeMember(slug: String, userId: Int): Boolean = database.tx {
        AppMembers.deleteWhere { (AppMembers.appId eq slug) and (AppMembers.userId eq userId) } > 0
    }

    private fun app(row: ResultRow) = App(
        slug = row[Apps.id],
        name = row[Apps.name],
        isDefault = row[Apps.isDefault],
        createdAt = Instant.parse(row[Apps.createdAt]),
        createdBy = row[Apps.createdBy],
    )

    private fun member(row: ResultRow) = Member(
        appId = row[AppMembers.appId],
        userId = row[AppMembers.userId],
        role = row[AppMembers.role],
    )

    companion object {
        val ALLOWED_MEMBER_ROLES: Set<String> = setOf("editor", "admin")
    }
}

private fun alias(row: ResultRow) = AppStore.Alias(
    alias = row[AppAliases.alias],
    app = row[AppAliases.appId],
    screen = row[AppAliases.screenId],
    updatedAt = Instant.parse(row[AppAliases.updatedAt]),
    updatedBy = row[AppAliases.updatedBy],
)
