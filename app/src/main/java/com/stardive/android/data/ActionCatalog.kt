package com.stardive.android.data

import android.content.Context
import com.stardive.android.actionmodels.ActionModelPresets
import com.stardive.android.actionmodels.ActionPreset
import com.stardive.android.actionmodels.ChatCompletionsActionModel
import com.stardive.android.actionmodels.OpenRouterRouting
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.text.NumberFormat
import java.util.Locale
import java.util.concurrent.TimeUnit

@Serializable
data class CatalogModel(
    val id: String,
    val name: String,
    val provider: String,
    val inputPrice: String,
    val outputPrice: String,
    val efforts: List<String> = emptyList(),
    val defaultEffort: String? = null,
) {
    val isFree: Boolean
        get() = id.endsWith(":free", ignoreCase = true) || (inputPrice == "$0" && outputPrice == "$0")

    fun matches(query: String): Boolean {
        val terms = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (terms.isEmpty()) return true
        val haystack = "$provider $name $id ${if (isFree) "free" else "paid"}".lowercase()
        return terms.all { haystack.contains(it.lowercase()) }
    }

    companion object {
        private val allLevels = listOf("none", "minimal", "low", "medium", "high", "xhigh", "max")

        fun placeholder(id: String): CatalogModel {
            val author = id.substringBefore('/')
            val title = ActionPreset.fromId(id)?.title ?: id.substringAfter('/')
            return CatalogModel(
                id = id,
                name = title,
                provider = author.replaceFirstChar { it.uppercase() },
                inputPrice = "—",
                outputPrice = "—",
            )
        }

        fun formatPrice(value: String?): String {
            val price = value?.toDoubleOrNull() ?: return "—"
            if (!price.isFinite()) return "—"
            if (price < 0) return "Varies"
            val perMillion = price * 1_000_000.0
            if (perMillion > 0 && perMillion < 0.0001) return "<$0.0001"
            val nf = NumberFormat.getNumberInstance(Locale.US).apply {
                minimumFractionDigits = 0
                maximumFractionDigits = 4
            }
            return "$${nf.format(perMillion)}"
        }

        fun decode(rawJson: String): List<CatalogModel> {
            val json = Json { ignoreUnknownKeys = true }
            val root = json.parseToJsonElement(rawJson).jsonObject
            val rows = root["data"]?.jsonArray ?: return emptyList()
            val seen = HashSet<String>()
            val result = mutableListOf<CatalogModel>()
            for (rowEl in rows) {
                val row = rowEl as? JsonObject ?: continue
                val id = row["id"]?.jsonPrimitive?.contentOrNull ?: continue
                if (!id.contains('/') || id.endsWith(":batch")) continue
                val arch = row["architecture"] as? JsonObject ?: continue
                val inputs = (arch["input_modalities"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
                val outputs = (arch["output_modalities"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
                if ("image" !in inputs || "text" !in inputs || "text" !in outputs) continue
                val endpoints = (row["endpoints"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }
                if (endpoints != null && "/api/v1/chat/completions" !in endpoints) continue
                if (!seen.add(id)) continue

                val label = row["name"]?.jsonPrimitive?.contentOrNull
                val parts = label?.split(": ", limit = 2).orEmpty()
                val author = id.substringBefore('/')
                val provider = if (parts.size > 1) parts[0] else author.replaceFirstChar { it.uppercase() }
                val title = ActionPreset.fromId(id)?.title
                    ?: if (parts.size > 1) parts[1] else (label ?: id.substringAfter('/'))

                val prices = row["pricing"] as? JsonObject
                val reasoning = row["reasoning"] as? JsonObject
                val supportedEl = reasoning?.get("supported_efforts")
                val listed = when (supportedEl) {
                    is JsonNull -> allLevels
                    is JsonArray -> supportedEl.mapNotNull { it.jsonPrimitive.contentOrNull }
                    else -> emptyList()
                }
                val mandatory = reasoning?.get("mandatory")?.jsonPrimitive?.booleanOrNull == true
                val efforts = allLevels.filter { it in listed && (it != "none" || !mandatory) }
                val defaultEffort = reasoning?.get("default_effort")?.jsonPrimitive?.contentOrNull

                result.add(
                    CatalogModel(
                        id = id,
                        name = title,
                        provider = provider,
                        inputPrice = formatPrice(prices?.get("prompt")?.jsonPrimitive?.contentOrNull),
                        outputPrice = formatPrice(prices?.get("completion")?.jsonPrimitive?.contentOrNull),
                        efforts = efforts,
                        defaultEffort = defaultEffort,
                    )
                )
            }
            return result
        }
    }
}

data class ProviderEndpoint(
    val id: String,
    val name: String,
    val tier: String,
    val rates: String,
) {
    companion object {
        private val client = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .build()
        private val json = Json { ignoreUnknownKeys = true }

        suspend fun fetch(modelId: String): List<ProviderEndpoint> = withContext(Dispatchers.IO) {
            val req = Request.Builder()
                .url("https://openrouter.ai/api/v1/models/$modelId/endpoints")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                val raw = resp.body?.string().orEmpty()
                val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return@withContext emptyList()
                val data = root["data"] as? JsonObject ?: return@withContext emptyList()
                val rows = data["endpoints"] as? JsonArray ?: return@withContext emptyList()
                val seen = HashSet<String>()
                rows.mapNotNull { el ->
                    val row = el as? JsonObject ?: return@mapNotNull null
                    val tag = row["tag"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                    if (tag.isEmpty() || !seen.add(tag)) return@mapNotNull null
                    val providerName = row["provider_name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                    val prices = row["pricing"] as? JsonObject
                    val input = CatalogModel.formatPrice(prices?.get("prompt")?.jsonPrimitive?.contentOrNull)
                    val output = CatalogModel.formatPrice(prices?.get("completion")?.jsonPrimitive?.contentOrNull)
                    val tier = row["service_tier"]?.jsonPrimitive?.contentOrNull ?: "default"
                    ProviderEndpoint(tag, providerName, tier, "$input in  /  $output out")
                }.sortedBy { it.id }
            }
        }
    }
}

class ActionCatalog(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("stardive_prefs", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val _routing = MutableStateFlow(OpenRouterRouting.fromWire(prefs.getString("actionRouting", null)))
    val routing: StateFlow<OpenRouterRouting> = _routing.asStateFlow()

    private val _favorites = MutableStateFlow(
        prefs.getString("favoriteActions", null)
            ?.split(',')
            ?.filter { it.isNotBlank() }
            .orEmpty()
    )
    val favorites: StateFlow<List<String>> = _favorites.asStateFlow()

    private val _models = MutableStateFlow(loadCachedModels())
    val models: StateFlow<List<CatalogModel>> = _models.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private val _failed = MutableStateFlow(false)
    val failed: StateFlow<Boolean> = _failed.asStateFlow()

    private val _efforts = MutableStateFlow(loadMap("actionEfforts"))
    private val _providers = MutableStateFlow(loadMap("actionProviders"))

    private fun loadCachedModels(): List<CatalogModel> {
        val raw = prefs.getString("actionCatalog", null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<CatalogModel>>(raw) }.getOrDefault(emptyList())
    }

    private fun loadMap(key: String): Map<String, String> {
        val raw = prefs.getString(key, null) ?: return emptyMap()
        return runCatching { json.decodeFromString<Map<String, String>>(raw) }.getOrDefault(emptyMap())
    }

    private fun saveMap(key: String, map: Map<String, String>) {
        prefs.edit().putString(key, json.encodeToString(map)).apply()
    }

    fun model(id: String): CatalogModel =
        _models.value.firstOrNull { it.id == id } ?: CatalogModel.placeholder(id)

    fun setRouting(value: OpenRouterRouting) {
        _routing.value = value
        prefs.edit().putString("actionRouting", value.wireName).apply()
    }

    fun effortFor(choice: ActionChoice): String? {
        val value = _efforts.value[choice.rawValue] ?: return null
        return if (value in model(choice.primaryId).efforts) value else null
    }

    fun setEffort(value: String?, forChoice: ActionChoice) {
        val updated = _efforts.value.toMutableMap()
        if (value == null) updated.remove(forChoice.rawValue) else updated[forChoice.rawValue] = value
        _efforts.value = updated
        saveMap("actionEfforts", updated)
    }

    fun providerFor(choice: ActionChoice): String? = _providers.value[choice.rawValue]

    fun setProvider(tag: String?, forChoice: ActionChoice) {
        val updated = _providers.value.toMutableMap()
        if (tag == null) updated.remove(forChoice.rawValue) else updated[forChoice.rawValue] = tag
        _providers.value = updated
        saveMap("actionProviders", updated)
    }

    fun toggleFavorite(id: String) {
        val current = _favorites.value.toMutableList()
        if (id in current) current.remove(id) else current.add(0, id)
        _favorites.value = current
        prefs.edit().putString("favoriteActions", current.joinToString(",")).apply()
    }

    fun actionModels(
        choice: ActionChoice,
        apiKey: String,
        turboMode: Boolean = true,
    ): Pair<ChatCompletionsActionModel, ChatCompletionsActionModel?> {
        val r = _routing.value
        val primary = ActionModelPresets.openRouterModel(
            id = choice.primaryId,
            apiKey = apiKey,
            routing = r,
            effort = effortFor(choice),
            providerTag = providerFor(choice),
            turboMode = turboMode,
        )
        if (choice != ActionChoice.Automatic) return Pair(primary, null)
        val fallback = ActionModelPresets.openRouterModel(
            id = ActionPreset.TERRA.modelId,
            apiKey = apiKey,
            routing = r,
            turboMode = turboMode,
        )
        return Pair(primary, fallback)
    }

    suspend fun refresh() {
        if (_loading.value) return
        _loading.value = true
        _failed.value = false
        try {
            val fresh = withContext(Dispatchers.IO) {
                val req = Request.Builder()
                    .url("https://openrouter.ai/api/v1/models")
                    .header("Cache-Control", "no-cache")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    val body = resp.body?.string().orEmpty()
                    CatalogModel.decode(body)
                }
            }
            if (fresh.isNotEmpty()) {
                _models.value = fresh
                prefs.edit().putString("actionCatalog", json.encodeToString(fresh)).apply()
            } else {
                _failed.value = true
            }
        } catch (_: Exception) {
            _failed.value = true
        } finally {
            _loading.value = false
        }
    }
}
