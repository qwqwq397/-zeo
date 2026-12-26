package com.example.iloveyou.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Values (never passwords) are sealed by Android Keystore. Names are non-secret
 * identifiers, authenticated as AAD so records cannot be moved between users.
 * All instances serialize key creation and read/modify/write on this process.
 */
class SecureStore(context: Context) {
    internal val preferences: SharedPreferences? = try {
        // Application test doubles may implement only getSharedPreferences().
        context.getSharedPreferences("meijian_secure", Context.MODE_PRIVATE)
    } catch (_: Exception) { null }

    private companion object {
        val lock = Any()
        const val KEY = "meijian.aes.gcm.v1"
        const val PROVIDER = "AndroidKeyStore"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
        const val CIPHER = "AES/GCM/NoPadding"

        fun secret(create: Boolean): SecretKey? {
            val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
            (store.getKey(KEY, null) as? SecretKey)?.let { return it }
            if (!create || store.containsAlias(KEY)) return null
            val purposes = KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            val spec = KeyGenParameterSpec.Builder(KEY, purposes)
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
            return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
                .apply { init(spec) }.generateKey()
        }
    }

    private inline fun <T> locked(fallback: T, block: (SharedPreferences) -> T): T =
        synchronized(lock) {
            try {
                block(preferences ?: return@synchronized fallback)
            } catch (_: Exception) {
                // Device locked, invalid key, unavailable provider or corrupted data.
                // No plaintext fallback, and a failed read never erases another record.
                fallback
            }
        }

    internal fun has(key: String): Boolean = locked(false) { it.contains(key) }

    fun read(key: String): String? = locked<String?>(null) { prefs ->
        val encoded = prefs.getString(key, null) ?: return@locked null
        val bytes = Base64.decode(encoded, Base64.NO_WRAP)
        if (bytes.size < IV_BYTES + TAG_BITS / 8) return@locked null
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.DECRYPT_MODE, secret(false) ?: return@locked null,
            GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
        cipher.updateAAD(key.toByteArray())
        String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES), Charsets.UTF_8)
    }

    fun write(key: String, value: String): Boolean = writeIf(key, value) { true }

    // Guards must be nonblocking. Checking inside the same lock as removePrefix
    // prevents an old editor's delayed save from resurrecting a logged-out draft.
    fun writeIf(key: String, value: String, active: () -> Boolean): Boolean = locked(false) { prefs ->
        if (!active()) return@locked false
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.ENCRYPT_MODE, secret(true) ?: return@locked false)
        val iv = cipher.iv
        if (iv.size != IV_BYTES) return@locked false
        cipher.updateAAD(key.toByteArray())
        val sealed = Base64.encodeToString(iv + cipher.doFinal(value.toByteArray()), Base64.NO_WRAP)
        // A rotation must be durable before any request is sent to the server.
        active() && prefs.edit().putString(key, sealed).commit()
    }

    fun remove(key: String) { removeIf(key) { true } }

    fun removeIf(key: String, active: () -> Boolean): Boolean = locked(false) { prefs ->
        active() && prefs.edit().remove(key).commit()
    }

    fun removePrefix(prefix: String) {
        if (prefix.isEmpty()) return
        locked(false) { prefs ->
            val edit = prefs.edit()
            prefs.all.keys.filter { it.startsWith(prefix) }.forEach { edit.remove(it) }
            edit.commit()
        }
    }
}
