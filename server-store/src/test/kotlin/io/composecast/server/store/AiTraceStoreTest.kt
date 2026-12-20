package io.composecast.server.store

import java.nio.file.Files
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AiTraceStoreTest {
    private val fixedInstant = Instant.parse("2026-12-20T18:30:00Z")
    private val clock = Clock.fixed(fixedInstant, ZoneOffset.UTC)

    private fun openDb(): StoreDatabase =
        StoreDatabase.open(Files.createTempDirectory("composecast-traces").resolve("compose-cast.db"))

    @Test
    fun `appends traces, lists newest first, filters by app, and attaches turn id`() {
        val db = openDb()
        val apps = AppStore(db)
        apps.create("shop", "Shop")
        val traces = AiTraceStore(db, clock)

        val t1 = traces.append(
            AiTraceStore.NewTrace(
                appId = AppSlug.DEFAULT,
                screenId = "main",
                userId = 1,
                provider = "openai",
                model = "claude-sonnet",
                requestBytes = 2400,
                messagesCount = 1,
                status = AiTraceStore.STATUS_OK,
                latencyMs = 812,
            ),
        )
        val t2 = traces.append(
            AiTraceStore.NewTrace(
                appId = "shop",
                screenId = "cart",
                userId = 2,
                provider = "openai",
                model = "claude-sonnet",
                requestBytes = 3100,
                messagesCount = 3,
                status = AiTraceStore.STATUS_REDACTED,
                latencyMs = 540,
                detail = "[PERSON_NAME]",
            ),
        )
        val probe = traces.append(
            AiTraceStore.NewTrace(
                appId = null,
                screenId = AiTraceStore.PROBE_SCREEN_ID,
                userId = 1,
                provider = "openai",
                model = "claude-sonnet",
                requestBytes = 420,
                messagesCount = 1,
                status = AiTraceStore.STATUS_OK,
                latencyMs = 310,
                detail = "canary echoed",
            ),
        )

        assertTrue(traces.attachTurn(t2.id, 42))
        assertEquals(fixedInstant, t1.createdAt)

        val all = traces.list()
        assertEquals(listOf(probe.id, t2.id, t1.id), all.map { it.id })
        assertNull(all[0].appId)
        assertEquals(42, all[1].turnId)
        assertEquals("[PERSON_NAME]", all[1].detail)

        assertEquals(listOf(t2.id), traces.list(appId = "shop").map { it.id })
        assertEquals(listOf(t1.id), traces.list(appId = AppSlug.DEFAULT).map { it.id })
        assertEquals(listOf(probe.id, t2.id), traces.list(limit = 2).map { it.id })
    }

    @Test
    fun `deleting an app cascades its traces while keeping server-wide probe traces`() {
        val db = openDb()
        val apps = AppStore(db)
        apps.create("news", "News")
        val traces = AiTraceStore(db, clock)

        traces.append(
            AiTraceStore.NewTrace(
                appId = "news",
                screenId = "home",
                userId = 1,
                provider = "ollama",
                model = "gemma3",
                requestBytes = 1000,
                messagesCount = 1,
                status = AiTraceStore.STATUS_INVALID,
                latencyMs = 450,
                detail = "components[0].type: unknown",
            ),
        )
        val probe = traces.append(
            AiTraceStore.NewTrace(
                appId = null,
                screenId = AiTraceStore.PROBE_SCREEN_ID,
                userId = 1,
                provider = "ollama",
                model = "gemma3",
                requestBytes = 250,
                messagesCount = 1,
                status = AiTraceStore.STATUS_OK,
                latencyMs = 120,
            ),
        )

        assertTrue(apps.delete("news"))
        assertTrue(traces.list(appId = "news").isEmpty())
        assertEquals(listOf(probe.id), traces.list().map { it.id })
    }
}
