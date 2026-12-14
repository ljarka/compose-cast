package io.composecast.android

import org.junit.Test
import kotlin.test.assertEquals

class ClientImagesTest {
    @Test
    fun `resolveImageUrl resolves relative server paths and preserves absolute URLs`() {
        assertEquals(
            "https://cast.example.com/media/img-1.png",
            resolveImageUrl("/media/img-1.png", "https://cast.example.com"),
        )
        assertEquals(
            "https://cast.example.com/media/img-1.png",
            resolveImageUrl("/media/img-1.png", "https://cast.example.com/"),
        )
        assertEquals(
            "https://cdn.example.com/photo.jpg",
            resolveImageUrl("https://cdn.example.com/photo.jpg", "https://cast.example.com"),
        )
        assertEquals(
            "http://10.0.2.2:8080/a.png",
            resolveImageUrl("http://10.0.2.2:8080/a.png", "https://cast.example.com"),
        )
        assertEquals(
            "/media/img-1.png",
            resolveImageUrl("/media/img-1.png", null),
        )
    }
}
