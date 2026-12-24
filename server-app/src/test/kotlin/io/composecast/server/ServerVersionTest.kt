package io.composecast.server

import io.composecast.protocol.VersionInfo
import io.composecast.server.sdk.composeCast
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

/** T-104: `GET /version` names the release the server was built from. */
class ServerVersionTest {
    private fun version(vararg env: Pair<String, String>) = serverVersion(mapOf(*env)::get)

    @Test
    fun `a release answers its tag without v, other builds say what they are`() {
        assertEquals("0.31.0", version("COMPOSECAST_BUILD_VERSION" to "v0.31.0"))
        assertEquals("0.31.0", version("COMPOSECAST_BUILD_VERSION" to "0.31.0"))
        assertEquals("main", version("COMPOSECAST_BUILD_VERSION" to "main"))
        assertEquals("development", version("COMPOSECAST_BUILD_VERSION" to ""))
        assertEquals("development", version("COMPOSECAST_VERSION" to "release")) // an install's image tag
    }

    @Test
    fun `the endpoint answers it`() = testApplication {
        val screens = LiveScreens(composeCast { screen("main") { text("Main") } })
        application { module(screens) }
        val info = Json.decodeFromString<VersionInfo>(client.get("/version").bodyAsText())
        assertEquals(VersionInfo(serverVersion = "development", protocolVersion = "1.0"), info)
    }
}
