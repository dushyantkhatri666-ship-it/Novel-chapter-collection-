package com.autonovel.collector.security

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

class SecureSettingsManager(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("auto_novel_secure_prefs", Context.MODE_PRIVATE)

    fun saveApiKey(apiKey: String) {
        val value = apiKey.trim()
        val encrypted = if (value.isBlank()) "" else encrypt(value)
        prefs.edit().putString(KEY_TRANSLATE_API, encrypted).apply()
    }

    fun getApiKey(): String {
        val encrypted = prefs.getString(KEY_TRANSLATE_API, "").orEmpty()
        if (encrypted.isBlank()) return ""
        return try {
            decrypt(encrypted)
        } catch (_: Exception) {
            ""
        }
    }

    fun hasApiKey(): Boolean = getApiKey().isNotBlank()

    fun setAuthConfirmed(confirmed: Boolean) {
        prefs.edit().putBoolean(KEY_AUTH_CONFIRMED, confirmed).apply()
    }

    fun isAuthConfirmed(): Boolean = prefs.getBoolean(KEY_AUTH_CONFIRMED, false)

    private fun encrypt(plainText: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val combined = cipher.iv + encrypted
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String {
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        require(combined.size > GCM_IV_LENGTH)
        val iv = combined.copyOfRange(0, GCM_IV_LENGTH)
        val encrypted = combined.copyOfRange(GCM_IV_LENGTH, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(GCM_TAG_LENGTH, iv))
        return String(cipher.doFinal(encrypted), Charsets.UTF_8)
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    companion object {
        private const val KEY_TRANSLATE_API = "google_cloud_translate_api_key"
        private const val KEY_AUTH_CONFIRMED = "user_authorization_confirmed"
        private const val KEY_ALIAS = "auto_novel_collector_api_key"
        private const val ANDROID_KEY_STORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_IV_LENGTH = 12
        private const val GCM_TAG_LENGTH = 128
    }
}
