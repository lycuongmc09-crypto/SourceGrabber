package com.sourcegrabber.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** AES/GCM token encryption at rest via AndroidKeyStore. Never throws. */
class SecureTokenStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveToken(token: String) {
        try {
            val trimmed = token.trim()
            if (trimmed.isEmpty()) { clearToken(); return }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = cipher.iv ?: ByteArray(IV_SIZE).also { SecureRandom().nextBytes(it) }
            val ciphertext = cipher.doFinal(trimmed.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(iv.size + ciphertext.size)
            iv.copyInto(combined); ciphertext.copyInto(combined, iv.size)
            prefs.edit().putString(KEY_ENC_TOKEN, Base64.encodeToString(combined, Base64.NO_WRAP)).apply()
        } catch (_: Exception) { }
    }

    fun loadToken(): String? {
        val raw = try {
            prefs.getString(KEY_ENC_TOKEN, null)?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        } ?: return null
        return try {
            val combined = Base64.decode(raw, Base64.NO_WRAP)
            if (combined.size <= IV_SIZE) return null
            val iv = combined.copyOfRange(0, IV_SIZE)
            val ciphertext = combined.copyOfRange(IV_SIZE, combined.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    fun clearToken() {
        try { prefs.edit().remove(KEY_ENC_TOKEN).apply() } catch (_: Exception) { }
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey?.let { return it }
        val spec = KeyGenParameterSpec.Builder(
            ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(false)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(spec); generateKey()
        }
    }

    private companion object {
        const val PREFS_NAME = "sourcegrabber_secure"
        const val KEY_ENC_TOKEN = "token_v1"
        const val ALIAS = "sourcegrabber_token_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
        const val GCM_TAG_BITS = 128
    }
}
