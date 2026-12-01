package io.composecast.server.admin

import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * In-memory per-IP sliding-window rate limiter for `POST /admin/login` (T-051):
 * blocks brute-force attempts and prevents BCrypt CPU exhaustion.
 */
internal class LoginRateLimiter(
    private val maxFailures: Int = 10,
    private val window: Duration = Duration.ofMinutes(5),
    private val clock: Clock = Clock.systemUTC(),
    private val maxTrackedKeys: Int = 4096,
    trustedProxyCidrs: Set<String> = emptySet(),
) {
    private val failures = LinkedHashMap<String, ArrayDeque<Instant>>()
    private val clientIpResolver = ClientIpResolver(trustedProxyCidrs)
    private var newKeysSincePrune = 0

    init {
        require(maxFailures > 0) { "maxFailures must be positive" }
        require(!window.isNegative && !window.isZero) { "window must be positive" }
        require(maxTrackedKeys > 0) { "maxTrackedKeys must be positive" }
    }

    internal val trackedKeyCount: Int
        @Synchronized get() = failures.size

    fun clientKey(remoteAddress: String, forwardedFor: String?): String =
        clientIpResolver.resolve(remoteAddress, forwardedFor)

    @Synchronized
    fun isLimited(key: String): Boolean {
        val queue = failures[key] ?: return false
        prune(queue, clock.instant())
        if (queue.isEmpty()) {
            failures.remove(key)
            return false
        }
        return queue.size >= maxFailures
    }

    @Synchronized
    fun recordFailure(key: String) {
        val now = clock.instant()
        if (key !in failures) {
            newKeysSincePrune++
            if (newKeysSincePrune >= PRUNE_EVERY_NEW_KEYS) {
                pruneExpired(now)
                newKeysSincePrune = 0
            }
            while (failures.size >= maxTrackedKeys) {
                val eldest = failures.entries.iterator()
                if (!eldest.hasNext()) break
                eldest.next()
                eldest.remove()
            }
        }
        val queue = failures.getOrPut(key) { ArrayDeque() }
        prune(queue, now)
        queue.addLast(now)
    }

    @Synchronized
    fun recordSuccess(key: String) {
        failures.remove(key)
    }

    private fun prune(queue: ArrayDeque<Instant>, now: Instant) {
        val cutoff = now.minus(window)
        while (queue.isNotEmpty() && !queue.first().isAfter(cutoff)) {
            queue.removeFirst()
        }
    }

    private fun pruneExpired(now: Instant) {
        val expired = failures.filterValues { queue ->
            prune(queue, now)
            queue.isEmpty()
        }.keys
        expired.forEach(failures::remove)
    }

    private companion object {
        const val PRUNE_EVERY_NEW_KEYS = 64
    }
}
