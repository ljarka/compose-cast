package io.composecast.server.store

import org.jetbrains.exposed.v1.core.Table

// Schema of the screens and settings (ADR 0016, T-007; multi-app v9, ADR 0062, T-089).
// Timestamps are ISO-8601 UTC strings.

/** Apps hosted by this server (ADR 0062, T-089). `id` is the immutable URL slug. */
internal object Apps : Table("apps") {
    val id = varchar("id", 32)
    val name = varchar("name", 128)
    val isDefault = bool("is_default").default(false)
    val createdAt = varchar("created_at", 40)
    val createdBy = varchar("created_by", 255).nullable()
    override val primaryKey = PrimaryKey(id)
}

/**
 * Live links (ADR 0065): `/{alias}` serves app [appId], opening [screenId] (null = its home screen).
 * Shares the namespace of [Apps.id]; [AppStore] keeps the two apart.
 */
internal object AppAliases : Table("app_aliases") {
    val alias = varchar("alias", 32)
    val appId = varchar("app_id", 32).references(Apps.id)
    val screenId = varchar("screen_id", 128).nullable()
    val updatedAt = varchar("updated_at", 40)
    val updatedBy = varchar("updated_by", 255).nullable()
    override val primaryKey = PrimaryKey(alias)
}

/** Per-app edit/admin permissions for non-server-admin accounts (ADR 0062 §8). */
internal object AppMembers : Table("app_members") {
    val appId = varchar("app_id", 32).references(Apps.id)
    val userId = integer("user_id").references(Users.id)

    /** `editor` | `admin`; everyone has read-only (`viewer`) access to all apps by default. */
    val role = varchar("role", 16)
    override val primaryKey = PrimaryKey(appId, userId)
}

/** Server-wide key/value settings (AI providers, `admin.debugMode`). */
internal object ServerSettings : Table("server_settings") {
    val key = varchar("key", 128)
    val value = text("value")
    override val primaryKey = PrimaryKey(key)
}

/** Drafts and live versions of JSON documents: screens, and custom components (T-049, ADR 0033). */
internal class Documents(name: String) : Table(name) {
    val appId = varchar("app_id", 32).references(Apps.id)
    val id = varchar("id", 128)

    /** Canonical JSON (`ScreenJson.encode` / `ComponentJson.encode`) of the unpublished edit; null = none. */
    val draftJson = text("draft_json").nullable()

    /** Canonical JSON served to apps; null = never published. */
    val liveJson = text("live_json").nullable()
    val updatedAt = varchar("updated_at", 40)
    val publishedAt = varchar("published_at", 40).nullable()
    val publishedBy = varchar("published_by", 255).nullable()
    override val primaryKey = PrimaryKey(appId, id)
}

/** Append-only: every publish (including imports and rollbacks) adds a row; rows are never changed. */
internal class DocumentHistory(name: String, idColumn: String) : Table(name) {
    val id = integer("id").autoIncrement()
    val appId = varchar("app_id", 32).references(Apps.id)
    val screenId = varchar(idColumn, 128)
    val json = text("json_text")
    val publishedAt = varchar("published_at", 40)
    val publishedBy = varchar("published_by", 255)
    override val primaryKey = PrimaryKey(id)

    init {
        index(false, appId, screenId)
    }
}

/** A document table with its history. */
internal class DocumentTables(
    val documents: Documents,
    val history: DocumentHistory,
    /** Screens only (T-079): chat turns deleted with the screen. */
    val chatTurns: ScreenChatTurns? = null,
)

internal val Screens = Documents("screens")
internal val ScreenHistory = DocumentHistory("screen_history", "screen_id")
internal val ScreenTables = DocumentTables(Screens, ScreenHistory, ScreenChatTurns)

internal val Components = Documents("components")
internal val ComponentHistory = DocumentHistory("component_history", "component_id")
internal val ComponentTables = DocumentTables(Components, ComponentHistory)

internal object AppSettings : Table("app_settings") {
    val appId = varchar("app_id", 32).references(Apps.id)
    val key = varchar("key", 128)
    val value = text("value")
    override val primaryKey = PrimaryKey(appId, key)
}

/** Admin accounts (T-007 A2). `hash` is a bcrypt hash; the store never sees passwords. */
internal object Users : Table("users") {
    val id = integer("id").autoIncrement()
    val email = varchar("email", 255).uniqueIndex()
    val hash = varchar("hash", 100)

    /** `admin` | `editor` | `viewer`; interpreted by `server-admin`. */
    val role = varchar("role", 16)
    val lastLoginAt = varchar("last_login_at", 40).nullable()
    override val primaryKey = PrimaryKey(id)
}

/** Login sessions. `id` is a hash of the cookie token, so a copied database grants no logins. */
internal object Sessions : Table("sessions") {
    val id = varchar("id", 64)
    val userId = integer("user_id").references(Users.id).index()
    val expiresAt = varchar("expires_at", 40)
    override val primaryKey = PrimaryKey(id)
}

/**
 * Personal agent tokens (T-084, server-wide per owner 2026-12-20 / T-092): bearer tokens an
 * account creates for its own AI agents (MCP clients). `id` is the SHA-256 of the token, so a
 * copied database grants no access; `role` is the token's cap, further bounded per app by the
 * account's role on each app. Removed with their user, not with an app.
 */
internal object AgentTokens : Table("agent_tokens") {
    val id = varchar("id", 64)
    val userId = integer("user_id").references(Users.id).index()
    val name = varchar("name", 64)
    val role = varchar("role", 16)

    /** The first characters of the token, shown in the list so a person can tell tokens apart. */
    val prefix = varchar("prefix", 16)
    val createdAt = varchar("created_at", 40)
    val expiresAt = varchar("expires_at", 40).nullable()
    val lastUsedAt = varchar("last_used_at", 40).nullable()
    override val primaryKey = PrimaryKey(id)
}

/** Stored media assets per app (e.g. AI-generated images served at `/{slug}/media/{id}`). */
internal object MediaAssets : Table("media_assets") {
    val appId = varchar("app_id", 32).references(Apps.id)
    val id = varchar("id", 64)
    val contentType = varchar("content_type", 64)
    val bytes = binary("data")
    val prompt = text("prompt")
    val createdAt = varchar("created_at", 40)
    override val primaryKey = PrimaryKey(appId, id)
}

/**
 * The phone authoring chat (T-079, per app since T-089): one conversation per app, screen and user,
 * kept on the server so it survives a reinstall or another phone. `content` is what the model sees
 * (a user's text or the model's raw reply); the JSON columns hold string arrays / the guarded-undo
 * snapshot, never parsed here. [ScreenStore.delete], [UserStore.delete] and [AppStore.delete]
 * remove the turns in their transaction.
 */
internal object ScreenChatTurns : Table("screen_chat_turns") {
    val id = integer("id").autoIncrement()
    val appId = varchar("app_id", 32).references(Apps.id)
    val screenId = varchar("screen_id", 128)
    val userId = integer("user_id")

    /** `user` | `agent` | `event` (e.g. a publish); interpreted by `server-admin`. */
    val role = varchar("role", 16)
    val content = text("content")

    /** JSON array of strings: next-step ideas the model offered. */
    val suggestions = text("suggestions").nullable()

    /** JSON array of strings: why nothing was saved. */
    val problems = text("problems").nullable()

    /** JSON object: what the guarded undo (ADR 0036) needs; null = the turn changed nothing. */
    val undo = text("undo").nullable()
    val undone = bool("undone").default(false)

    /** The screen JSON this turn saved as the draft (its own preview in the chat); null = none. */
    val screenJson = text("screen_json").nullable()

    /** T-083: an inspiration image the user sent with this message (PNG/JPEG/WebP); null = none. */
    val image = binary("image").nullable()
    val imageMime = varchar("image_mime", 32).nullable()
    val createdAt = varchar("created_at", 40)
    override val primaryKey = PrimaryKey(id)

    init {
        index(false, appId, screenId, userId)
    }
}

/**
 * Lessons the screen AI learnt from its own fixed mistakes (T-080, ADR 0050): server-wide (apply
 * to every app, ADR 0062 §3). One rule per error signature (`<component type>.<field>`), pending
 * until a person approves it; counters say how often an approved lesson was relevant (`uses`) and
 * how often the error came back anyway (`repeats`).
 */
internal object AiLessons : Table("ai_lessons") {
    val id = integer("id").autoIncrement()
    val signature = varchar("signature", 128)
    val text = text("text")
    val protocolSuggestion = text("protocol_suggestion").nullable()
    val problem = text("problem")

    /** `pending` | `approved`; interpreted by `server-admin`. */
    val status = varchar("status", 16)
    val screenId = varchar("screen_id", 128)
    val turnId = integer("turn_id").nullable()
    val userId = integer("user_id")
    val occurrences = integer("occurrences").default(1)
    val uses = integer("uses").default(0)
    val repeats = integer("repeats").default(0)
    val createdAt = varchar("created_at", 40)
    val approvedAt = varchar("approved_at", 40).nullable()
    val lastUsedAt = varchar("last_used_at", 40).nullable()
    override val primaryKey = PrimaryKey(id)
}

/**
 * Diagnostic traces of AI chat turns and provider probes (T-095): metadata only (sizes, statuses,
 * latencies, short error/redaction details — never user message bodies or provider payloads).
 * Per-app when tied to a screen (`app_id` references `apps.id`); `null` for server-wide probes.
 */
internal object AiTurnTraces : Table("ai_turn_traces") {
    val id = integer("id").autoIncrement()
    val appId = varchar("app_id", 32).references(Apps.id).nullable()
    val screenId = varchar("screen_id", 128)
    val userId = integer("user_id")
    val turnId = integer("turn_id").nullable()
    val provider = varchar("provider", 32)
    val model = varchar("model", 128)
    val requestBytes = integer("request_bytes")
    val messagesCount = integer("messages_count")

    /** `ok` | `question` | `invalid` | `failure` | `redacted`; interpreted by `server-admin`. */
    val status = varchar("status", 16)
    val latencyMs = long("latency_ms")

    /** First error line or detected redaction token; never user message text. */
    val detail = text("detail").nullable()
    val createdAt = varchar("created_at", 40)
    override val primaryKey = PrimaryKey(id)

    init {
        index(false, appId, id)
    }
}
