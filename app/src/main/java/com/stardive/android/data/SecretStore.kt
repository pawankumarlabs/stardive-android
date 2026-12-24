package com.stardive.android.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Stores API keys securely using Android Keystore via EncryptedSharedPreferences.
 */
object SecretStore {
    enum class Name(val key: String) {
        GEMINI("gemini_api_key"),
        OPENROUTER("openrouter_api_key"),
        SONIOX("soniox_api_key"),
    }

    private var cachedPrefs: SharedPreferences? = null

    @Synchronized
    private fun prefs(context: Context): SharedPreferences {
        cachedPrefs?.let { return it }
        val appContext = context.applicationContext
        val created = try {
            val masterKey = MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                appContext,
                "stardive_secrets",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        } catch (_: Exception) {
            appContext.getSharedPreferences("stardive_secrets_fallback", Context.MODE_PRIVATE)
        }
        cachedPrefs = created
        return created
    }

    fun get(context: Context, name: Name): String? =
        prefs(context).getString(name.key, null)?.takeIf { it.isNotBlank() }

    fun set(context: Context, name: Name, value: String): Boolean =
        prefs(context).edit().putString(name.key, value).commit()

    fun remove(context: Context, name: Name): Boolean =
        prefs(context).edit().remove(name.key).commit()
}
