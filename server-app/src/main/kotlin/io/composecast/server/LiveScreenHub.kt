package io.composecast.server

import io.composecast.server.sdk.DataSourceException
import io.composecast.server.sdk.LiveFrames
import io.composecast.server.sdk.RenderContext
import io.composecast.server.sdk.ScreenParameterException
import io.composecast.server.sdk.UnsupportedClientVersionException
import io.composecast.server.store.AppSlug
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory

/** What [LiveScreenHub] needs from a live screen's frames: [LiveFrames], or a fake in tests. */
internal interface LiveSource {
    /** The next document to send (full or data update), or null when nothing changed. Blocks on data sources. */
    fun next(): ByteArray?

    /** The screen's interval as of the last [next]; null = not live. */
    val everyMs: Int?

    /** The full document of the last successful [next]; null before it. */
    val document: ByteArray?
}

/** [LiveFrames] as a [LiveSource]. */
internal class LiveFramesSource(private val frames: LiveFrames) : LiveSource {
    override fun next(): ByteArray? = frames.next()?.document
    override val everyMs: Int? get() = frames.everyMs
    override val document: ByteArray? get() = frames.document
}

/**
 * Live screen fan-out (T-056, keyed per app since T-090): one render loop per
 * `(appSlug, screen, RenderContext)` — params and client RC version included — shared by every
 * viewer of it. The loop starts with the first viewer and stops when the last one leaves. A viewer
 * joining a running feed first gets the latest full document, then the same data updates as
 * everybody else (ADR 0029). N viewers of a dashboard = one upstream fetch and one render per tick.
 */
internal class LiveScreenHub(
    private val scope: CoroutineScope,
    private val renderDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val source: (appSlug: String, id: String, context: RenderContext) -> LiveSource,
) {
    /** Single-app convenience constructor for tests. */
    constructor(
        scope: CoroutineScope,
        renderDispatcher: CoroutineDispatcher = Dispatchers.IO,
        singleSource: (id: String, context: RenderContext) -> LiveSource,
    ) : this(scope, renderDispatcher, { _, id, context -> singleSource(id, context) })

    private data class Key(val appSlug: String, val id: String, val context: RenderContext)

    private sealed interface Event {
        class Send(val document: ByteArray) : Event
        class Refuse(val reason: String) : Event
    }

    private class Feed {
        val viewers = mutableSetOf<Channel<Event>>()
        var latest: ByteArray? = null
        var job: Job? = null
    }

    private val lock = Any()
    private val feeds = HashMap<Key, Feed>()

    /** Number of running render loops (tests, debugging). */
    val feedCount: Int get() = synchronized(lock) { feeds.size }

    /**
     * Sends the screen's documents to one viewer via [send] until the viewer is cancelled (returns
     * null) or the screen is refused (returns the close reason: not found, missing parameter, app
     * too old, not live, first data fetch failed, or the viewer fell [BACKLOG] frames behind).
     */
    suspend fun watch(
        id: String,
        context: RenderContext,
        appSlug: String = AppSlug.DEFAULT,
        send: suspend (ByteArray) -> Unit,
    ): String? {
        val key = Key(appSlug, id, context)
        val inbox = Channel<Event>(BACKLOG)
        val feed = synchronized(lock) {
            val feed = feeds.getOrPut(key) { Feed() }
            feed.latest?.let { inbox.trySend(Event.Send(it)) }
            feed.viewers += inbox
            if (feed.job == null) feed.job = scope.launch(renderDispatcher) { produce(key, feed) }
            feed
        }
        try {
            for (event in inbox) {
                when (event) {
                    is Event.Send -> send(event.document)
                    is Event.Refuse -> return event.reason
                }
            }
            return "too slow, reconnect"
        } finally {
            synchronized(lock) {
                feed.viewers -= inbox
                if (feed.viewers.isEmpty()) {
                    feed.job?.cancel()
                    feeds.remove(key, feed)
                }
            }
        }
    }

    private suspend fun produce(key: Key, feed: Feed) {
        val frames = source(key.appSlug, key.id, key.context)
        while (currentCoroutineContext().isActive) {
            var document: ByteArray? = null
            val refusal = try {
                document = frames.next()
                if (frames.everyMs == null) "screen is not live" else null
            } catch (e: NoSuchElementException) {
                e.message ?: "screen not found"
            } catch (e: ScreenParameterException) {
                e.message ?: "missing parameter"
            } catch (_: UnsupportedClientVersionException) {
                "app update required"
            } catch (_: DataSourceException) {
                // Already logged by the binder; viewers keep the last frame and the next tick tries again.
                if (frames.document == null) "data source failed" else null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.error("Live '{}/{}' failed", key.appSlug, key.id, e)
                "server error"
            }
            synchronized(lock) {
                if (refusal != null) {
                    feed.viewers.forEach { it.trySend(Event.Refuse(refusal)) }
                    feed.viewers.clear()
                    feeds.remove(key, feed)
                    return
                }
                feed.latest = frames.document
                if (document != null) {
                    // A viewer whose inbox is full is closed (its watch ends): it would otherwise hold memory forever.
                    feed.viewers.forEach { if (!it.trySend(Event.Send(document)).isSuccess) it.close() }
                }
            }
            delay(frames.everyMs?.toLong() ?: return)
        }
    }

    companion object {
        private val log = LoggerFactory.getLogger(LiveScreenHub::class.java)

        /** Frames a viewer may lag behind before it is dropped (≥ 25 s at the 500 ms preview tick). */
        const val BACKLOG = 50

        /** The hub of [LiveFrames] for [screens]: the registry is looked up every tick (publish/reload reach feeds). */
        fun of(scope: CoroutineScope, screens: LiveScreens) = LiveScreenHub(scope) { appSlug, id, context ->
            LiveFramesSource(LiveFrames(id, context) { screens.registryFor(appSlug, id) })
        }
    }
}
