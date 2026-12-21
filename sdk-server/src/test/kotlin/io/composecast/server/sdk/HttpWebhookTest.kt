package io.composecast.server.sdk

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class HttpWebhookTest {
    private fun <T> withServer(handler: (HttpExchange) -> Unit, test: (String) -> T): T {
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/") { exchange -> exchange.use(handler) }
        server.start()
        return try {
            test("http://127.0.0.1:${server.address.port}/hook")
        } finally {
            server.stop(0)
        }
    }

    private fun HttpExchange.answer(status: Int, body: String = "") {
        val bytes = body.toByteArray()
        sendResponseHeaders(status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
        if (bytes.isNotEmpty()) responseBody.write(bytes)
    }

    @Test
    fun `posts JSON with the headers and returns the body`() {
        var seen = ""
        val reply = withServer({
            val auth = it.requestHeaders.getFirst("Authorization")
            seen = "${it.requestMethod} $auth ${it.requestBody.readBytes().decodeToString()}"
            it.answer(200, """{"action":null}""")
        }) { url -> HttpWebhook(true).post(url, mapOf("Authorization" to "Bearer t"), """{"name":"a"}""") }

        assertEquals("""POST Bearer t {"name":"a"}""", seen)
        assertEquals("""{"action":null}""", reply)
    }

    @Test
    fun `a private host is refused unless allowed`() {
        withServer({ it.answer(204) }) { url ->
            val refused = assertFailsWith<IllegalArgumentException> { HttpWebhook().post(url, emptyMap(), "{}") }
            assertContains(refused.message.orEmpty(), "private or local webhook host")
            assertEquals("", HttpWebhook(true).post(url, emptyMap(), "{}"))
        }
        assertFailsWith<IllegalArgumentException> { HttpWebhook(true).post("file:///etc/passwd", emptyMap(), "{}") }
    }

    @Test
    fun `errors, redirects and huge answers fail`() {
        withServer({ it.answer(500, "secret detail") }) { url ->
            val failed = assertFailsWith<IllegalStateException> { HttpWebhook(true).post(url, emptyMap(), "{}") }
            assertEquals("HTTP 500", failed.message)
        }
        withServer({
            it.responseHeaders.add("Location", "http://169.254.169.254/")
            it.answer(302)
        }) { url -> assertFailsWith<IllegalStateException> { HttpWebhook(true).post(url, emptyMap(), "{}") } }
        withServer({ it.answer(200, "x".repeat(HttpWebhook.MAX_BYTES + 1)) }) { url ->
            assertFailsWith<IllegalStateException> { HttpWebhook(true).post(url, emptyMap(), "{}") }
        }
    }
}
