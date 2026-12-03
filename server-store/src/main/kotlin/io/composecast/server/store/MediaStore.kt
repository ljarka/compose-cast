package io.composecast.server.store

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

/** SQLite-backed store for generated/uploaded media assets served at `/media/{id}`. */
class MediaStore(private val db: StoreDatabase, private val clock: Clock = Clock.systemUTC()) {
    fun save(id: String, contentType: String, bytes: ByteArray, prompt: String = ""): StoredMedia {
        val now = Instant.now(clock)
        db.tx {
            MediaAssets.insert {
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
        MediaAssets.selectAll().where { MediaAssets.id eq id }.singleOrNull()?.let { row ->
            StoredMedia(
                id = row[MediaAssets.id],
                contentType = row[MediaAssets.contentType],
                bytes = row[MediaAssets.bytes],
                prompt = row[MediaAssets.prompt],
                createdAt = Instant.parse(row[MediaAssets.createdAt]),
            )
        }
    }

    fun delete(id: String): Boolean = db.tx {
        MediaAssets.deleteWhere { MediaAssets.id eq id } > 0
    }
}
