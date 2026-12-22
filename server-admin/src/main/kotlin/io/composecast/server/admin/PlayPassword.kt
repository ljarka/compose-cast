package io.composecast.server.admin

import at.favre.lib.crypto.bcrypt.BCrypt
import io.composecast.server.store.ServerSettingsStore
import java.security.MessageDigest
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.HexFormat
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * The server's one optional password for every `/play` page (T-100, ADR 0068), set in "Live links" on the
 * Apps page. Only its bcrypt hash is stored. A pass is `<expiry>.<HMAC>` keyed with that hash, so nothing
 * else is stored and a new password ends every pass.
 */
class PlayPassword(
    private val settings: ServerSettingsStore,
    trustedProxyCidrs: Set<String> = emptySet(),
    private val clock: Clock = Clock.systemUTC(),
    private val bcryptCost: Int = 12,
) {
    private val limiter = LoginRateLimiter(clock = clock, trustedProxyCidrs = trustedProxyCidrs)

    val isSet: Boolean get() = hash() != null

    /** Throws [IllegalArgumentException] with a message for the admin when [password] is too short or long. */
    fun set(password: String) {
        require(password.length >= MIN_LENGTH) { "The password needs at least $MIN_LENGTH characters." }
        require(password.toByteArray().size <= AdminAuth.MAX_PASSWORD_BYTES) {
            "The password may have at most ${AdminAuth.MAX_PASSWORD_BYTES} bytes (UTF-8)."
        }
        settings[ServerSettingsStore.PLAY_PASSWORD_HASH] =
            BCrypt.withDefaults().hashToString(bcryptCost, password.toCharArray())
    }

    fun clear() {
        settings.delete(ServerSettingsStore.PLAY_PASSWORD_HASH)
    }

    /** True when there is no password or [pass] is valid. */
    fun accepts(pass: String?): Boolean {
        val hash = hash() ?: return true
        val expiry = pass?.substringBefore('.')?.toLongOrNull() ?: return false
        return clock.instant().epochSecond < expiry &&
            MessageDigest.isEqual(sign(expiry, hash).toByteArray(), pass.toByteArray())
    }

    /** Checks a typed [password]; failures are limited per client address. Slow (bcrypt). */
    fun unlock(password: String, remoteAddress: String, forwardedFor: String?): Result {
        val hash = hash() ?: return Result.Open
        val client = limiter.clientKey(remoteAddress, forwardedFor)
        if (limiter.isLimited(client)) return Result.Limited
        val valid = password.toByteArray().size <= AdminAuth.MAX_PASSWORD_BYTES &&
            BCrypt.verifyer().verify(password.toCharArray(), hash).verified
        if (!valid) {
            limiter.recordFailure(client)
            return Result.Wrong
        }
        limiter.recordSuccess(client)
        return Result.Pass(sign(Instant.now(clock).plus(PASS_TTL).epochSecond, hash))
    }

    sealed interface Result {
        /** No password is set. */
        data object Open : Result
        data object Wrong : Result
        data object Limited : Result
        class Pass(val value: String) : Result
    }

    private fun hash(): String? = settings[ServerSettingsStore.PLAY_PASSWORD_HASH]?.takeIf { it.isNotBlank() }

    private fun sign(expiry: Long, hash: String): String {
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(hash.toByteArray(), "HmacSHA256")) }
        return "$expiry." + HexFormat.of().formatHex(mac.doFinal("play:$expiry".toByteArray()))
    }

    companion object {
        const val MIN_LENGTH = 8
        val PASS_TTL: Duration = Duration.ofDays(7)
    }
}
