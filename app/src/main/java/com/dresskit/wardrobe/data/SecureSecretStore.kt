package com.dresskit.wardrobe.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts sensitive user credentials (Gemini API keys, Hugging Face tokens)
 * at rest using a hardware-backed / AndroidKeyStore AES-256-GCM key and
 * transparently upgrades legacy plaintext SharedPreferences entries.
 */
internal object SecureSecretStore {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "dresskit_secret_aes_v1"
    private val LOCK = Any()
    private val cipher = SecretCipher(::getOrCreateKey)
    val sessionTokens = SessionTokenStore(cipher)

    @Synchronized
    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    fun getSecret(
        context: Context,
        prefsName: String,
        prefKey: String,
        validator: (String) -> Boolean
    ): String = synchronized(LOCK) {
        val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val raw = prefs.getString(prefKey, "")?.trim().orEmpty()
        if (raw.isEmpty()) return ""

        if (raw.startsWith(SecretCipher.PREFIX)) {
            val decrypted = runCatching { cipher.decrypt(raw).trim() }.getOrDefault("")
            return if (validator(decrypted)) decrypted else ""
        }

        // Legacy plaintext migration: re-encrypt valid secret or purge invalid entry
        if (!validator(raw)) {
            prefs.edit().remove(prefKey).apply()
            return ""
        }
        runCatching {
            val sealed = cipher.encrypt(raw)
            prefs.edit().putString(prefKey, sealed).apply()
        }
        return raw
    }

    fun setSecret(
        context: Context,
        prefsName: String,
        prefKey: String,
        value: String,
        validator: (String) -> Boolean
    ) = synchronized(LOCK) {
        val clean = value.trim()
        val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        if (clean.isEmpty()) {
            prefs.edit().remove(prefKey).apply()
            return
        }
        if (!validator(clean)) return
        // Fail closed: never fall back to writing plaintext secrets
        val sealed = runCatching { cipher.encrypt(clean) }.getOrNull() ?: return
        prefs.edit().putString(prefKey, sealed).apply()
    }

    fun clearSecret(context: Context, prefsName: String, prefKey: String) = synchronized(LOCK) {
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            .edit()
            .remove(prefKey)
            .apply()
    }
}

internal class SecretCipher(private val key: () -> SecretKey) {
    companion object {
        const val PREFIX = "enc_v1:"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_LENGTH = 12
    }

    fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val iv = cipher.iv
        require(iv.size == IV_LENGTH)
        val ciphertext = cipher.doFinal(plain.toByteArray(StandardCharsets.UTF_8))
        return PREFIX + Base64.getEncoder().encodeToString(iv + ciphertext)
    }

    fun decrypt(encoded: String): String {
        require(encoded.startsWith(PREFIX))
        val bytes = Base64.getDecoder().decode(encoded.substring(PREFIX.length))
        require(bytes.size >= IV_LENGTH + 16)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV_LENGTH))
        return String(cipher.doFinal(bytes, IV_LENGTH, bytes.size - IV_LENGTH), StandardCharsets.UTF_8)
    }
}

internal class SessionTokens(val idToken: String, val refreshToken: String)

/** All operations run under the auth service's networkLock, including backup and restore. */
internal class SessionTokenStore(private val cipher: SecretCipher) {
    private val idKey = "auth_id_token"
    private val refreshKey = "auth_refresh_token"
    private val secureIdKey = "secure_auth_id_token"
    private val secureRefreshKey = "secure_auth_refresh_token"

    // null indicates an unreadable credential. Keep it intact for the next attempt.
    fun read(prefs: SharedPreferences): SessionTokens? {
        val id = readToken(prefs, secureIdKey, idKey) ?: return null
        val refresh = readToken(prefs, secureRefreshKey, refreshKey) ?: return null
        return SessionTokens(id, refresh)
    }

    private fun readToken(prefs: SharedPreferences, secure: String, legacy: String): String? {
        val encrypted = prefs.getString(secure, null)
        if (encrypted != null) {
            val token = runCatching { cipher.decrypt(encrypted) }.getOrNull() ?: return null
            if (prefs.contains(legacy)) prefs.edit().remove(legacy).apply()
            return token
        }
        val token = prefs.getString(legacy, null) ?: return ""
        if (token.isEmpty()) {
            prefs.edit().remove(legacy).apply()
            return ""
        }
        // One editor replaces the legacy entry atomically. On KeyStore failure the
        // existing session remains usable and a later read retries the migration.
        val sealed = runCatching { cipher.encrypt(token) }.getOrNull() ?: return token
        prefs.edit().putString(secure, sealed).remove(legacy).apply()
        return token
    }

    // Stage both ciphertexts before publishing either token or its associated UID/expiry.
    fun write(editor: SharedPreferences.Editor, idToken: String, refreshToken: String): Boolean {
        val id = runCatching { idToken.takeIf { it.isNotEmpty() }?.let(cipher::encrypt) }
            .getOrElse { return false }
        val refresh = runCatching { refreshToken.takeIf { it.isNotEmpty() }?.let(cipher::encrypt) }
            .getOrElse { return false }
        return editor.putString(secureIdKey, id).putString(secureRefreshKey, refresh)
            .remove(idKey).remove(refreshKey).commit()
    }

    fun clear(editor: SharedPreferences.Editor): Boolean =
        editor.remove(secureIdKey).remove(secureRefreshKey).remove(idKey).remove(refreshKey).commit()
}
