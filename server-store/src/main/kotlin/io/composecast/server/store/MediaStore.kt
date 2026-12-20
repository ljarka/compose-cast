package io.composecast.server.store

import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import java.time.Clock
import java.time.Instant

/** A stored media asset (e.g. an AI-generated image). */
class StoredMedia(
    val id: String,
    val contentType: String,
    val bytes: ByteArray,
    val prompt: String,
    val createdAt: Instant,
)

/** SQLite-backed store for generated/uploaded media assets served at `/{slug}/media/{id}` (scoped per app). */
class MediaStore(
    private val db: StoreDatabase,
    private val clock: Clock = Clock.systemUTC(),
    val appId: String = AppSlug.DEFAULT,
) {
    /** Returns a view of this store scoped to [slug]. */
    fun forApp(slug: String): MediaStore = MediaStore(db, clock, slug)

    fun save(id: String, contentType: String, bytes: ByteArray, prompt: String = ""): StoredMedia {
        val now = Instant.now(clock)
        db.tx {
            MediaAssets.insert {
                it[MediaAssets.appId] = this@MediaStore.appId
                it[MediaAssets.id] = id
                it[MediaAssets.contentType] = contentType
                it[MediaAssets.bytes] = bytes
                it[MediaAssets.prompt] = prompt
                it[MediaAssets.createdAt] = now.toString()
            }
        }
        return StoredMedia(id, contentType, bytes, prompt, now)
    }

    fun get(id: String): StoredMedia? = db.tx {
        MediaAssets.selectAll()
            .where { (MediaAssets.appId eq appId) and (MediaAssets.id eq id) }
            .singleOrNull()?.let { row ->
                StoredMedia(
                    id = row[MediaAssets.id],
                    contentType = row[MediaAssets.contentType],
                    bytes = row[MediaAssets.bytes],
                    prompt = row[MediaAssets.prompt],
                    createdAt = Instant.parse(row[MediaAssets.createdAt]),
                )
            }
    }

    /** Every asset of this app, oldest first (T-094: the MCP `list_media` tool). */
    fun list(): List<StoredMedia> = db.tx {
        MediaAssets.selectAll()
            .where { MediaAssets.appId eq appId }
            .orderBy(MediaAssets.createdAt)
            .map { row ->
                StoredMedia(
                    id = row[MediaAssets.id],
                    contentType = row[MediaAssets.contentType],
                    bytes = row[MediaAssets.bytes],
                    prompt = row[MediaAssets.prompt],
                    createdAt = Instant.parse(row[MediaAssets.createdAt]),
                )
            }
    }

    /** Removes [id] from this app only (a bare `appId` inside `deleteWhere` would be the column). */
    fun delete(id: String): Boolean = db.tx {
        val app = appId
        MediaAssets.deleteWhere { (MediaAssets.appId eq app) and (MediaAssets.id eq id) } > 0
    }
}
