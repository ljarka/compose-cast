package io.composecast.server.store

import java.nio.file.Files
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MediaStoreTest {
    @Test
    fun `saves, loads and deletes media assets across database reopen`() {
        val file = Files.createTempDirectory("composecast-media").resolve("compose-cast.db")
        val now = Instant.parse("2026-12-03T10:00:00Z")
        val bytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3)

        val db1 = StoreDatabase.open(file)
        val store1 = MediaStore(db1, Clock.fixed(now, ZoneOffset.UTC))
        store1.save("img-abc.png", "image/png", bytes, "Sunny mountain")

        val db2 = StoreDatabase.open(file)
        val store2 = MediaStore(db2)
        val loaded = assertNotNull(store2.get("img-abc.png"))
        assertEquals("image/png", loaded.contentType)
        assertContentEquals(bytes, loaded.bytes)
        assertEquals("Sunny mountain", loaded.prompt)
        assertEquals(now, loaded.createdAt)

        assertTrue(store2.delete("img-abc.png"))
        assertFalse(store2.delete("img-abc.png"))
        assertNull(store2.get("img-abc.png"))
    }
}
