package io.composecast.server.admin

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ClientIpResolverTest {
    @Test
    fun `ignores forwarded headers from untrusted peers`() {
        val resolver = ClientIpResolver()

        assertEquals("203.0.113.8", resolver.resolve("203.0.113.8", "198.51.100.1"))
    }

    @Test
    fun `uses forwarded chain only from trusted proxy and selects nearest untrusted address`() {
        val resolver = ClientIpResolver(setOf("10.0.0.0/8"))

        assertEquals(
            "198.51.100.7",
            resolver.resolve("10.1.2.3", "198.51.100.7, 10.4.5.6"),
        )
    }

    @Test
    fun `rejects invalid trusted proxy ranges`() {
        assertFailsWith<IllegalArgumentException> { ClientIpResolver(setOf("not-a-cidr")) }
        assertFailsWith<IllegalArgumentException> { ClientIpResolver(setOf("10.0.0.1/99")) }
        assertFailsWith<IllegalArgumentException> { ClientIpResolver(setOf("10.0.0.1/not-a-prefix")) }
    }
}
