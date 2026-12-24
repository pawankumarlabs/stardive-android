package com.stardive.android.actionmodels

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

enum class OpenRouterRouting(val wireName: String, val title: String) {
    RECOMMENDED("recommended", "Recommended"),
    ULTRAFAST("ultrafast", "Ultra Fast"),
    LATENCY("latency", "Fastest response"),
    THROUGHPUT("throughput", "Fastest generation"),
    PRICE("price", "Cheapest");

    companion object {
        fun fromWire(value: String?): OpenRouterRouting =
            entries.firstOrNull { it.wireName == value } ?: RECOMMENDED
    }
}

enum class ActionPreset(val modelId: String, val title: String) {
    DEEP_SEEK("deepseek/deepseek-v4.1-flash-1214", "DeepSeek V4.1 Flash"),
    TERRA("openai/gpt-6.1-terra", "GPT-6.1 Terra"),
    GEMINI("google/gemini-3.5-flash", "Gemini 3.5 Flash"),
    OPUS("anthropic/claude-opus-5.5", "Claude Opus 5.5");

    companion object {
        fun fromId(id: String): ActionPreset? = entries.firstOrNull { it.modelId == id }
    }
}

enum class GeminiPreset(val modelId: String, val title: String) {
    FLASH_LITE("gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite (Direct)"),
    HELIUM("gemini-helium", "Gemini Helium (Free Tier)"),
    FLASH("gemini-3.8-flash", "Gemini 3.8 Flash"),
    FLASH_25_LITE("gemini-2.5-flash-lite", "Gemini 2.5 Flash-Lite");

    companion object {
        fun fromId(id: String): GeminiPreset? = entries.firstOrNull { it.modelId == id }
    }
}

object ActionModelPresets {
    const val OPEN_ROUTER_ENDPOINT = "https://openrouter.ai/api/v1/chat/completions"
    const val GEMINI_OPENAI_ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"

    fun geminiModel(
        id: String = GeminiPreset.FLASH_LITE.modelId,
        apiKey: String,
        turboMode: Boolean = true,
    ): ChatCompletionsActionModel {
        val cleanId = id.removePrefix("google/").removePrefix("models/")
        val extraBody = mutableMapOf<String, JsonElement>(
            "max_tokens" to JsonPrimitive(if (turboMode) 256 else 512),
        )
        return ChatCompletionsActionModel(
            ChatCompletionsActionModel.Configuration(
                endpoint = GEMINI_OPENAI_ENDPOINT,
                apiKey = apiKey,
                model = cleanId,
                name = GeminiPreset.fromId(cleanId)?.title ?: cleanId,
                extraBody = extraBody,
                timeoutSeconds = if (turboMode) 10L else 20L,
                coordinates = ModelCoordinates.NORMALIZED_1000,
            )
        )
    }

    fun openRouterModel(
        id: String,
        apiKey: String,
        routing: OpenRouterRouting? = null,
        effort: String? = null,
        providerTag: String? = null,
        turboMode: Boolean = true,
    ): ChatCompletionsActionModel {
        val extraBody = mutableMapOf<String, JsonElement>(
            "max_tokens" to JsonPrimitive(if (turboMode) 220 else 400),
            "usage" to buildJsonObject { put("include", true) },
        )
        var name = id
        var timeoutSec = if (turboMode) 12L else 30L
        var coordinates = ModelCoordinates.POINTS

        when (ActionPreset.fromId(id)) {
            ActionPreset.DEEP_SEEK -> {
                name = "deepseek-v4.1-flash"
                timeoutSec = if (turboMode) 6L else 8L
                extraBody["provider"] = buildJsonObject {
                    put("order", buildJsonArray {
                        add(JsonPrimitive("modal/fast"))
                        add(JsonPrimitive("fireworks/ultrafast"))
                        add(JsonPrimitive("particle-ai/us/fast"))
                    })
                    put("sort", "latency")
                    // Always allow fallbacks so unavailable fast tags never stall "Thinking..."
                    put("allow_fallbacks", true)
                }
            }
            ActionPreset.TERRA -> {
                name = "gpt-6.1-terra"
                timeoutSec = if (turboMode) 10L else 15L
                extraBody["provider"] = buildJsonObject {
                    put("order", buildJsonArray {
                        add(JsonPrimitive("openai/fast"))
                        add(JsonPrimitive("openai"))
                    })
                    put("sort", "latency")
                    put("allow_fallbacks", true)
                }
            }
            ActionPreset.GEMINI -> {
                name = "gemini-3.5-flash"
                timeoutSec = if (turboMode) 10L else 15L
                coordinates = ModelCoordinates.NORMALIZED_1000
            }
            ActionPreset.OPUS -> {
                name = "claude-opus-5.5"
                timeoutSec = if (turboMode) 15L else 30L
            }
            null -> {
                if (id.startsWith("google/gemini-")) {
                    coordinates = ModelCoordinates.NORMALIZED_1000
                }
            }
        }

        if (providerTag != null) {
            extraBody["provider"] = JsonObject(
                mapOf(
                    "order" to JsonArray(listOf(JsonPrimitive(providerTag))),
                    "allow_fallbacks" to JsonPrimitive(false),
                )
            )
        } else if (routing != null && (routing != OpenRouterRouting.RECOMMENDED || !extraBody.containsKey("provider"))) {
            val sort = when (routing) {
                OpenRouterRouting.ULTRAFAST -> {
                    extraBody["service_tier"] = JsonPrimitive("ultrafast")
                    "latency"
                }
                OpenRouterRouting.RECOMMENDED, OpenRouterRouting.LATENCY -> "latency"
                OpenRouterRouting.THROUGHPUT, OpenRouterRouting.PRICE -> routing.wireName
            }
            extraBody["provider"] = buildJsonObject {
                put("sort", sort)
                put("allow_fallbacks", true)
            }
        }

        if (effort != null) {
            extraBody["reasoning"] = buildJsonObject { put("effort", effort) }
        } else if (turboMode && ActionPreset.fromId(id) == ActionPreset.GEMINI) {
            extraBody["reasoning"] = buildJsonObject { put("effort", "minimal") }
        }

        return ChatCompletionsActionModel(
            ChatCompletionsActionModel.Configuration(
                endpoint = OPEN_ROUTER_ENDPOINT,
                apiKey = apiKey,
                model = id,
                name = name,
                extraBody = extraBody,
                timeoutSeconds = timeoutSec,
                coordinates = coordinates,
            )
        )
    }
}
