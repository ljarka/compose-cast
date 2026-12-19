package io.composecast.server.store

import org.jetbrains.exposed.v1.core.Table

// Schema of the screens and settings (ADR 0016, T-007). Timestamps are ISO-8601 UTC strings.

/** Drafts and live versions of JSON documents: screens, and custom components (T-049, ADR 0033). */
internal class Documents(name: String) : Table(name) {
    val id = varchar("id", 128)

    /** Canonical JSON (`ScreenJson.encode` / `ComponentJson.encode`) of the unpublished edit; null = none. */
    val draftJson = text("draft_json").nullable()

    /** Canonical JSON served to apps; null = never published. */
    val liveJson = text("live_json").nullable()
    val updatedAt = varchar("updated_at", 40)
    val publishedAt = varchar("published_at", 40).nullable()
    val publishedBy = varchar("published_by", 255).nullable()
    override val primaryKey = PrimaryKey(id)
}

/** Append-only: every publish (including imports and rollbacks) adds a row; rows are never changed. */
internal class DocumentHistory(name: String, idColumn: String) : Table(name) {
    val id = integer("id").autoIncrement()
    val screenId = varchar(idColumn, 128).index()
    val json = text("json_text")
    val publishedAt = varchar("published_at", 40)
    val publishedBy = varchar("published_by", 255)
    override val primaryKey = PrimaryKey(id)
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
    val key = varchar("key", 128)
    val value = text("value")
    override val primaryKey = PrimaryKey(key)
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
 * Personal agent tokens (T-084): bearer tokens an account creates for its own AI agents (MCP clients).
 * `id` is the SHA-256 of the token, so a copied database grants no access; `role` is at most the
 * creator's role, interpreted by `server-admin`. Removed with their user.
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

/** Stored media assets (e.g. AI-generated images served at `/media/{id}`). */
internal object MediaAssets : Table("media_assets") {
    val id = varchar("id", 64)
    val contentType = varchar("content_type", 64)
    val bytes = binary("data")
    val prompt = text("prompt")
    val createdAt = varchar("created_at", 40)
    override val primaryKey = PrimaryKey(id)
}

/**
 * The phone authoring chat (T-079): one conversation per screen and user, kept on the server so it
 * survives a reinstall or another phone. `content` is what the model sees (a user's text or the
 * model's raw reply); the JSON columns hold string arrays / the guarded-undo snapshot, never parsed here.
 * No foreign keys: [ScreenStore.delete] and [UserStore.delete] remove the turns in their transaction.
 */
internal object ScreenChatTurns : Table("screen_chat_turns") {
    val id = integer("id").autoIncrement()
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
        index(false, screenId, userId)
    }
}

/**
 * Lessons the screen AI learnt from its own fixed mistakes (T-080, ADR 0050): one rule per error
 * signature (`<component type>.<field>`), pending until a person approves it; counters say how often
 * an approved lesson was relevant (`uses`) and how often the error came back anyway (`repeats`).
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
