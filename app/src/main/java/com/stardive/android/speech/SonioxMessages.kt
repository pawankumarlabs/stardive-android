package com.stardive.android.speech

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

object SonioxRequest {
    const val URL = "wss://stt-rt.soniox.com/transcribe-websocket"
    const val FINALIZE = """{"type":"finalize"}"""
    const val END_OF_STREAM = ""

    fun startJson(
        model: String = "stt-rt-v4",
        languageHints: List<String> = emptyList(),
        sampleRate: Int = 16000,
        endpoint: SonioxEndpointSettings = SonioxEndpointSettings(),
    ): String = buildJsonObject {
        put("model", model)
        put("audio_format", "pcm_s16le")
        put("sample_rate", sampleRate)
        put("num_channels", 1)
        if (languageHints.isNotEmpty()) {
            put("language_hints", buildJsonArray { languageHints.forEach { add(JsonPrimitive(it)) } })
        }
        put("enable_endpoint_detection", true)
        put("max_endpoint_delay_ms", endpoint.maxDelayMs)
        put("endpoint_sensitivity", endpoint.sensitivity)
        put("endpoint_latency_adjustment_level", endpoint.latencyAdjustmentLevel)
    }.toString()

    fun ping(id: Int): String = """{"type":"ping","id":$id}"""
}

data class SonioxToken(val text: String, val isFinal: Boolean) {
    val isMarker: Boolean get() = text == ENDPOINT_MARKER || text == FINALIZE_MARKER

    companion object {
        const val ENDPOINT_MARKER = "<end>"
        const val FINALIZE_MARKER = "<fin>"
    }
}

data class SonioxTranscript(
    val tokens: List<SonioxToken>,
    val finalAudioMs: Double,
    val totalAudioMs: Double,
    val finished: Boolean,
)

data class SonioxServiceError(val code: Int, val message: String) {
    val isRetryable: Boolean get() = code !in 400..403
}

sealed class SonioxServerMessage {
    data class Transcript(val value: SonioxTranscript) : SonioxServerMessage()
    data class Pong(val id: Int?) : SonioxServerMessage()
    data class Error(val value: SonioxServiceError) : SonioxServerMessage()

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): SonioxServerMessage? {
            val root = json.parseToJsonElement(text).jsonObject
            root["error_code"]?.jsonPrimitive?.intOrNull?.let { code ->
                val msg = root["error_message"]?.jsonPrimitive?.contentOrNull.orEmpty()
                return Error(SonioxServiceError(code, msg))
            }
            root["type"]?.jsonPrimitive?.contentOrNull?.let { type ->
                return if (type == "pong") Pong(root["id"]?.jsonPrimitive?.intOrNull) else null
            }
            val tokens = runCatching { root["tokens"]?.jsonArray }.getOrNull()?.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val t = obj["text"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val f = obj["is_final"]?.jsonPrimitive?.booleanOrNull ?: false
                SonioxToken(t, f)
            }.orEmpty()
            val finalMs = root["final_audio_proc_ms"]?.jsonPrimitive?.doubleOrNull ?: 0.0
            val totalMs = root["total_audio_proc_ms"]?.jsonPrimitive?.doubleOrNull ?: finalMs
            val finished = root["finished"]?.jsonPrimitive?.booleanOrNull ?: false
            return Transcript(SonioxTranscript(tokens, finalMs, totalMs, finished))
        }
    }
}
