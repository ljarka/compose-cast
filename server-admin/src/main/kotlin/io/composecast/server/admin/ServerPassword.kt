package io.composecast.server.admin

import at.favre.lib.crypto.bcrypt.BCrypt
import io.composecast.server.store.ServerSettingsStore
import java.security.MessageDigest
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.Collections
import java.util.HexFormat
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * The server's one optional password for all its apps, in the Android app and in `/play` (T-100, T-101,
 * ADR 0069), set in "Live links" on the Apps page. Only its bcrypt hash is stored. Clients send the
 * password itself with every request; browsers a pass, `<expiry>.<HMAC>` keyed with that hash, so nothing
 * else is stored and a new password ends every pass.
 */
class ServerPassword(
    private val settings: ServerSettingsStore,
    trustedProxyCidrs: Set<String> = emptySet(),
    private val clock: Clock = Clock.systemUTC(),
    private val bcryptCost: Int = 12,
) {
    private val limiter = LoginRateLimiter(clock = clock, trustedProxyCidrs = trustedProxyCidrs)

    /** Digests of passwords already checked against [Checked.hash]: bcrypt is too slow for every request. */
    private class Checked(val hash: String) {
        @Volatile var right: String? = null
        val wrong: MutableSet<String> = Collections.synchronizedSet(
            Collections.newSetFromMap(
                object : LinkedHashMap<String, Boolean>() {
                    override fun removeEldestEntry(eldest: Map.Entry<String, Boolean>) = size > MAX_WRONG
                },
            ),
        )
    }

    @Volatile private var checked = Checked("")

    val isSet: Boolean get() = hash() != null

    /** Throws [IllegalArgumentException] with a message for the admin when [password] is too short or long. */
    fun set(password: String) {
        require(password.length >= MIN_LENGTH) { "The password needs at least $MIN_LENGTH characters." }
        require(password.toByteArray().size <= AdminAuth.MAX_PASSWORD_BYTES) {
            "The password may have at most ${AdminAuth.MAX_PASSWORD_BYTES} bytes (UTF-8)."
        }
        settings[ServerSettingsStore.SERVER_PASSWORD_HASH] =
            BCrypt.withDefaults().hashToString(bcryptCost, password.toCharArray())
    }

    fun clear() {
        settings.delete(ServerSettingsStore.SERVER_PASSWORD_HASH)
    }

    /** True when there is no password or [pass] is valid. */
    fun accepts(pass: String?): Boolean {
        val hash = hash() ?: return true
        val expiry = pass?.substringBefore('.')?.toLongOrNull() ?: return false
        return clock.instant().epochSecond < expiry &&
            MessageDigest.isEqual(sign(expiry, hash).toByteArray(), pass.toByteArray())
    }

    /**
     * Checks [password]; new wrong ones are limited per client address. Phones behind one NAT share an
     * address: the right password is never limited once known, and a phone that keeps retrying the same
     * wrong one counts once. The first check of a password is slow (bcrypt).
     */
    fun unlock(password: String, remoteAddress: String, forwardedFor: String?): Result {
        val hash = hash() ?: return Result.Open
        val seen = checked.takeIf { it.hash == hash } ?: Checked(hash).also { checked = it }
        val digest = digest(password)
        if (seen.right == digest) return pass(hash)
        if (digest in seen.wrong) return Result.Wrong
        val client = limiter.clientKey(remoteAddress, forwardedFor)
        if (limiter.isLimited(client)) return Result.Limited
        val valid = password.toByteArray().size <= AdminAuth.MAX_PASSWORD_BYTES &&
            BCrypt.verifyer().verify(password.toCharArray(), hash).verified
        if (!valid) {
            limiter.recordFailure(client)
            seen.wrong += digest
            return Result.Wrong
        }
        seen.right = digest
        return pass(hash)
    }

    sealed interface Result {
        /** No password is set. */
        data object Open : Result
        data object Wrong : Result
        data object Limited : Result
        class Pass(val value: String) : Result
    }

    private fun pass(hash: String) = Result.Pass(sign(Instant.now(clock).plus(PASS_TTL).epochSecond, hash))

    private fun digest(password: String): String =
        HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(password.toByteArray()))

    private fun hash(): String? = settings[ServerSettingsStore.SERVER_PASSWORD_HASH]?.takeIf { it.isNotBlank() }

    private fun sign(expiry: Long, hash: String): String {
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(hash.toByteArray(), "HmacSHA256")) }
        return "$expiry." + HexFormat.of().formatHex(mac.doFinal("play:$expiry".toByteArray()))
    }

    companion object {
        const val MIN_LENGTH = 8
        private const val MAX_WRONG = 256
        val PASS_TTL: Duration = Duration.ofDays(7)
    }
}
