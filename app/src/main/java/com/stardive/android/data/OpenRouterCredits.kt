package com.stardive.android.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.TimeUnit

data class CreditsSnapshot(
    val remainingUsd: Double? = null,
    val usedUsd: Double? = null,
    val totalUsd: Double? = null,
    val isFreeTier: Boolean? = null,
    val error: String? = null,
    val updatedAtMs: Long = System.currentTimeMillis(),
) {
    val isLow: Boolean get() = remainingUsd != null && remainingUsd <= 0.15
    val isEmpty: Boolean get() = remainingUsd != null && remainingUsd <= 0.0001
}

/**
 * Queries OpenRouter's /api/v1/credits (and falls back to /api/v1/key)
 * so users can see their exact remaining balance, usage, and Free/Paid tier in Settings.
 */
object OpenRouterCredits {
    private val json = Json { ignoreUnknownKeys = true }
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    suspend fun fetch(apiKey: String): CreditsSnapshot = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext CreditsSnapshot(error = "Add OpenRouter API key first")
        }
        val creditsSnap = runCatching { fetchCreditsEndpoint(apiKey) }.getOrNull()
        val keySnap = runCatching { fetchKeyEndpoint(apiKey) }.getOrNull()

        if (creditsSnap != null) {
            return@withContext creditsSnap.copy(
                isFreeTier = keySnap?.isFreeTier ?: creditsSnap.isFreeTier,
                remainingUsd = creditsSnap.remainingUsd ?: keySnap?.remainingUsd,
                usedUsd = creditsSnap.usedUsd ?: keySnap?.usedUsd,
            )
        }
        if (keySnap != null) return@withContext keySnap
        CreditsSnapshot(error = "Could not fetch balance. Check internet or API key.")
    }

    private fun fetchCreditsEndpoint(apiKey: String): CreditsSnapshot? {
        val req = Request.Builder()
            .url("https://openrouter.ai/api/v1/credits")
            .header("Authorization", "Bearer $apiKey")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val raw = resp.body?.string().orEmpty()
            return parseCreditsJson(raw)
        }
    }

    private fun fetchKeyEndpoint(apiKey: String): CreditsSnapshot? {
        val req = Request.Builder()
            .url("https://openrouter.ai/api/v1/key")
            .header("Authorization", "Bearer $apiKey")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val raw = resp.body?.string().orEmpty()
            return parseKeyJson(raw)
        }
    }

    internal fun parseCreditsJson(raw: String): CreditsSnapshot? {
        val data = runCatching { json.parseToJsonElement(raw).jsonObject["data"]?.jsonObject }.getOrNull()
            ?: return null
        val total = data["total_credits"]?.jsonPrimitive?.doubleOrNull
        val used = data["total_usage"]?.jsonPrimitive?.doubleOrNull
        val remaining = if (total != null && used != null) (total - used).coerceAtLeast(0.0) else null
        return CreditsSnapshot(
            remainingUsd = remaining,
            usedUsd = used,
            totalUsd = total,
        )
    }

    internal fun parseKeyJson(raw: String): CreditsSnapshot? {
        val data = runCatching { json.parseToJsonElement(raw).jsonObject["data"]?.jsonObject }.getOrNull()
            ?: return null
        val limit = data["limit"]?.jsonPrimitive?.doubleOrNull
        val remaining = data["limit_remaining"]?.jsonPrimitive?.doubleOrNull
        val used = data["usage"]?.jsonPrimitive?.doubleOrNull
        val isFreeTier = data["is_free_tier"]?.jsonPrimitive?.booleanOrNull
        return CreditsSnapshot(
            remainingUsd = remaining,
            usedUsd = used,
            totalUsd = limit,
            isFreeTier = isFreeTier,
        )
    }

    fun formatUsd(value: Double?): String {
        if (value == null || !value.isFinite()) return "—"
        return if (value > 0.0 && value < 0.01) {
            String.format(Locale.US, "$%.4f", value)
        } else {
            String.format(Locale.US, "$%.2f", value)
        }
    }
}
