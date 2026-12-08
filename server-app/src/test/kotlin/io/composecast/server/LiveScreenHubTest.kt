package io.composecast.server

import io.composecast.server.sdk.DataSourceException
import io.composecast.server.sdk.RenderContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** T-056: one render loop per (screen, context), shared by its viewers. */
class LiveScreenHubTest {
    /** Tick n: full document "full-n", the frame sent is "update-n" (n ≥ 2) or "full-1". */
    private class Ticks(private val failFirst: Boolean = false, private val live: Boolean = true) : LiveSource {
        val renders = AtomicInteger()
        override var document: ByteArray? = null
        override val everyMs: Int? get() = if (live) 20 else null

        override fun next(): ByteArray {
            val n = renders.incrementAndGet()
            if (failFirst) throw DataSourceException("down")
            document = "full-$n".encodeToByteArray()
            return (if (n == 1) "full-1" else "update-$n").encodeToByteArray()
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @AfterTest
    fun stop() = scope.cancel()

    private fun hub(source: (String, RenderContext) -> LiveSource) = LiveScreenHub(scope, Dispatchers.Default, source)

    @Test
    fun `two viewers of the same screen share one render loop`() = runBlocking {
        val ticks = Ticks()
        val sources = AtomicInteger()
        val hub = hub { _, _ ->
            sources.incrementAndGet()
            ticks
        }
        val a = Channel<String>(Channel.UNLIMITED)
        val b = Channel<String>(Channel.UNLIMITED)
        val viewerA = launch { hub.watch("dash", RenderContext.EMPTY) { a.send(it.decodeToString()) } }
        val viewerB = launch { hub.watch("dash", RenderContext.EMPTY) { b.send(it.decodeToString()) } }
        val seenA = withTimeout(5_000) { List(6) { a.receive() } }
        withTimeout(5_000) { repeat(5) { b.receive() } }
        viewerA.cancelAndJoin()
        viewerB.cancelAndJoin()

        assertEquals(1, sources.get(), "one feed")
        // One render per tick for both viewers; one loop per viewer would render ~2× the frames.
        assertTrue(ticks.renders.get() <= seenA.size + 2, "renders ${ticks.renders.get()} for ${seenA.size} frames")
        withTimeout(5_000) { while (hub.feedCount > 0) kotlinx.coroutines.delay(10) }
    }

    @Test
    fun `a viewer joining a running feed starts from the latest full document`() = runBlocking {
        val hub = hub { _, _ -> Ticks() }
        val first = Channel<String>(Channel.UNLIMITED)
        val viewerA = launch { hub.watch("dash", RenderContext.EMPTY) { first.send(it.decodeToString()) } }
        withTimeout(5_000) { repeat(3) { first.receive() } }

        val late = Channel<String>(Channel.UNLIMITED)
        val viewerB = launch { hub.watch("dash", RenderContext.EMPTY) { late.send(it.decodeToString()) } }
        val joined = withTimeout(5_000) { List(2) { late.receive() } }
        viewerA.cancelAndJoin()
        viewerB.cancelAndJoin()

        assertTrue(joined[0].startsWith("full-"), "first frame of a late viewer: ${joined[0]}")
        assertTrue(joined[1].startsWith("update-"), joined.toString())
    }

    @Test
    fun `different params or client versions get their own feeds, and the loop stops with the last viewer`() =
        runBlocking {
            val hub = hub { _, _ -> Ticks() }
            coroutineScope {
                val got = Channel<Unit>(Channel.UNLIMITED)
                val viewers = listOf(
                    RenderContext(mapOf("city" to "Krakow")),
                    RenderContext(mapOf("city" to "Gdansk")),
                    RenderContext(mapOf("city" to "Krakow"), rcApiLevel = 7),
                    RenderContext(mapOf("city" to "Krakow")),
                ).map { context -> launch { hub.watch("weather", context) { got.send(Unit) } } }
                withTimeout(5_000) { repeat(4) { got.receive() } }
                assertEquals(3, hub.feedCount)
                viewers.forEach { it.cancelAndJoin() }
            }
            withTimeout(5_000) { while (hub.feedCount > 0) kotlinx.coroutines.delay(10) }
            assertEquals(0, hub.feedCount)
        }

    @Test
    fun `a refusal reaches every viewer`() = runBlocking {
        val hub = hub { _, _ -> Ticks(failFirst = true) }
        val reasons = List(2) { async { hub.watch("dash", RenderContext.EMPTY) { } } }
        assertEquals(
            listOf("data source failed", "data source failed"),
            withTimeout(5_000) {
                reasons.map { it.await() }
            },
        )
        assertEquals(0, hub.feedCount)

        val notLive = hub { _, _ -> Ticks(live = false) }
        val sent = mutableListOf<ByteArray>()
        assertEquals(
            "screen is not live",
            withTimeout(5_000) {
                notLive.watch("plain", RenderContext.EMPTY) { sent += it }
            },
        )
        assertNull(sent.firstOrNull())
    }

    @Test
    fun `the same document bytes go to every viewer`() = runBlocking {
        val hub = hub { _, _ -> Ticks() }
        val a = Channel<ByteArray>(Channel.UNLIMITED)
        val b = Channel<ByteArray>(Channel.UNLIMITED)
        val viewers = listOf(
            launch { hub.watch("dash", RenderContext.EMPTY) { a.send(it) } },
            launch { hub.watch("dash", RenderContext.EMPTY) { b.send(it) } },
        )

        // B may have joined a tick later (its first frame is then full-n): skip A up to render n.
        fun tick(frame: ByteArray) = frame.decodeToString().substringAfter('-').toInt()
        val start = tick(withTimeout(5_000) { b.receive() })
        while (tick(withTimeout(5_000) { a.receive() }) < start) Unit
        repeat(3) { assertContentEquals(withTimeout(5_000) { a.receive() }, withTimeout(5_000) { b.receive() }) }
        viewers.forEach { it.cancelAndJoin() }
    }
}
