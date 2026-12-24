package com.stardive.android.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

enum class KeyProvider(val title: String, val account: SecretStore.Name, val dashboardUrl: String) {
    GEMINI("Google Gemini", SecretStore.Name.GEMINI, "https://aistudio.google.com/apikey"),
    OPEN_ROUTER("OpenRouter", SecretStore.Name.OPENROUTER, "https://openrouter.ai/settings/keys"),
    SONIOX("Soniox", SecretStore.Name.SONIOX, "https://console.soniox.com/");

    enum class Check(val message: String) {
        ACCEPTED("Connection successful. Key accepted."),
        REJECTED("Access denied. Check the key and its permissions."),
        LIMITED("Too many requests. Try again later."),
        UNAVAILABLE("Couldn't verify this key. Try again later."),
        OFFLINE("Couldn't connect. Check your internet connection."),
    }

    suspend fun check(key: String): Check = withContext(Dispatchers.IO) {
        val req = when (this@KeyProvider) {
            GEMINI -> Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models?pageSize=5&key=$key")
                .get()
                .build()
            OPEN_ROUTER -> Request.Builder()
                .url("https://openrouter.ai/api/v1/key")
                .header("Authorization", "Bearer $key")
                .build()
            SONIOX -> Request.Builder()
                .url("https://api.soniox.com/v1/models")
                .header("Authorization", "Bearer $key")
                .build()
        }
        try {
            client.newCall(req).execute().use { resp ->
                when (resp.code) {
                    400, 401, 403 -> Check.REJECTED
                    429 -> Check.LIMITED
                    200 -> {
                        val body = resp.body?.string().orEmpty()
                        val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
                        val valid = when (this@KeyProvider) {
                            GEMINI -> obj?.get("models") is JsonArray
                            OPEN_ROUTER -> obj?.get("data") is JsonObject
                            SONIOX -> obj?.get("models") is JsonArray
                        }
                        if (valid) Check.ACCEPTED else Check.UNAVAILABLE
                    }
                    else -> Check.UNAVAILABLE
                }
            }
        } catch (_: Exception) {
            Check.OFFLINE
        }
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private val client = OkHttpClient.Builder()
            .followRedirects(false)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()

        fun cleaned(input: String): String? {
            val value = input.trim()
            if (value.isEmpty()) return null
            return if (value.all { it.code in 33..126 }) value else null
        }
    }
}
