package io.composecast.authoring

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** A signed-in account on one server. */
internal data class Session(val token: String, val email: String)

/**
 * Remembers the sign-in per server URL (T-079). The token is encrypted with an AES-GCM key from the
 * Android Keystore (never leaves it), so a copied preferences file or backup signs nobody in.
 * `androidx.security:security-crypto` is deprecated, hence the Keystore directly.
 */
internal class TokenStore(context: Context) : SessionStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun get(serverUrl: String): Session? {
        val key = key(serverUrl)
        val sealed = prefs.getString("$key.token", null) ?: return null
        val email = prefs.getString("$key.email", null) ?: return null
        val token = runCatching { open(sealed) }.getOrNull() ?: return null.also { clear(serverUrl) }
        return Session(token, email)
    }

    override fun put(serverUrl: String, session: Session) {
        val key = key(serverUrl)
        prefs.edit()
            .putString("$key.token", seal(session.token))
            .putString("$key.email", session.email)
            .apply()
    }

    override fun clear(serverUrl: String) {
        val key = key(serverUrl)
        prefs.edit().remove("$key.token").remove("$key.email").apply()
    }

    private fun key(serverUrl: String): String = MessageDigest.getInstance("SHA-256")
        .digest(serverUrl.trimEnd('/').toByteArray())
        .joinToString("") { "%02x".format(it) }

    private fun seal(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, secretKey()) }
        val bytes = cipher.iv + cipher.doFinal(plain.toByteArray())
        return Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    private fun open(sealed: String): String {
        val bytes = Base64.decode(sealed, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
        }
        return cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES).decodeToString()
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).apply {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
        }.generateKey()
    }

    private companion object {
        const val PREFS = "composecast_authoring"
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "composecast_authoring_token"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}
