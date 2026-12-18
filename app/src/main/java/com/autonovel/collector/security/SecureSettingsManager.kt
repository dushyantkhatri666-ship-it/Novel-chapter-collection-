package com.autonovel.collector.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

class SecureSettingsManager(context: Context) {

    private val prefs: SharedPreferences = try {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "auto_novel_secure_prefs",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_GCM,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    } catch (_: Exception) {
        context.getSharedPreferences("auto_novel_fallback_prefs", Context.MODE_PRIVATE)
    }

    fun saveApiKey(apiKey: String) {
        prefs.edit().putString(KEY_TRANSLATE_API, apiKey.trim()).apply()
    }

    fun getApiKey(): String {
        return prefs.getString(KEY_TRANSLATE_API, "").orEmpty().trim()
    }

    fun hasApiKey(): Boolean = getApiKey().isNotBlank()

    fun setAuthConfirmed(confirmed: Boolean) {
        prefs.edit().putBoolean(KEY_AUTH_CONFIRMED, confirmed).apply()
    }

    fun isAuthConfirmed(): Boolean = prefs.getBoolean(KEY_AUTH_CONFIRMED, false)

    companion object {
        private const val KEY_TRANSLATE_API = "google_cloud_translate_api_key"
        private const val KEY_AUTH_CONFIRMED = "user_authorization_confirmed"
    }
}
