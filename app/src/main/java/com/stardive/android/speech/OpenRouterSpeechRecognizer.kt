package com.stardive.android.speech

import android.util.Base64
import com.stardive.android.protocol.SpeechEvent
import com.stardive.android.protocol.SpeechRecognizing
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Speech recognition via OpenRouter's live realtime WebSocket or batch WAV transcription API.
 * Waits for WebSocket handshake / session_started before forwarding audio chunks.
 */
class OpenRouterSpeechRecognizer(
    private val openRouterKey: String,
    private val selectedModel: Model,
) : SpeechRecognizing {

    enum class Model(val modelId: String, val title: String, val isLive: Boolean) {
        SCRIBE_LIVE("elevenlabs/scribe-v3-live", "Scribe v3 Live", true),
        SCRIBE_REALTIME("elevenlabs/scribe-v2-realtime", "Scribe v2 Realtime", true),
        WHISPER_TURBO("openai/whisper-large-v3-turbo", "Whisper v3 Turbo", false),
        TRANSCRIBE_MINI("openai/gpt-4o-mini-transcribe", "GPT-4o Mini Transcribe", false),
        NOVA("deepgram/nova-3", "Nova-3", false),
        SCRIBE("elevenlabs/scribe-v2", "Scribe v2", false);

        companion object {
            fun fromId(id: String): Model? = entries.firstOrNull { it.modelId == id }
        }
    }

    private val eventBus = MutableSharedFlow<SpeechEvent>(extraBufferCapacity = 64)
    override val events: Flow<SpeechEvent> = eventBus.asSharedFlow()

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pcmQueue = Channel<ByteArray>(capacity = Channel.BUFFERED)
    private val isClosed = AtomicBoolean(false)
    private val sessionReady = CompletableDeferred<Boolean>()
    private val parser = Json { ignoreUnknownKeys = true }
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var liveSocket: WebSocket? = null

    override suspend fun start(sampleRate: Int) {
        require(sampleRate == TARGET_SAMPLE_RATE) {
            "OpenRouter speech requires 16 kHz PCM audio."
        }
        isClosed.set(false)
        if (selectedModel.isLive) {
            connectRealtimeStream()
        } else {
            runBatchClipLoop()
        }
    }

    override fun append(pcm16: ByteArray) {
        if (isClosed.get() || pcm16.isEmpty()) return
        // Silently drop if full/closed while switching voice models instead of throwing an error.
        pcmQueue.trySend(pcm16)
    }

    override suspend fun stop() {
        if (isClosed.getAndSet(true)) return
        sessionReady.complete(false)
        pcmQueue.close()
        liveSocket?.close(1000, "session ended")
        liveSocket = null
        ioScope.cancel()
    }

    private fun connectRealtimeStream() {
        val modelParam = URLEncoder.encode(selectedModel.modelId, Charsets.UTF_8.name())
        val wsUrl = buildString {
            append("wss://openrouter.ai/api/alpha/realtime")
            append("?model=").append(modelParam)
            append("&audio_format=pcm_16000")
            append("&commit_strategy=vad")
            append("&vad_silence_threshold_secs=0.5")
        }
        val req = Request.Builder()
            .url(wsUrl)
            .header("Authorization", "Bearer $openRouterKey")
            .build()

        liveSocket = httpClient.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (isClosed.get()) webSocket.close(1000, "closed")
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (isClosed.get()) return
                handleRealtimeFrame(text)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (isClosed.get()) return
                sessionReady.complete(false)
                val status = response?.code
                val detail = when (status) {
                    403 -> "Realtime speech access denied (HTTP 403). Try a non-live model instead."
                    null -> "Realtime stream disconnected."
                    else -> "Realtime speech request failed (HTTP $status)."
                }
                abortWithError(detail)
            }
        })

        ioScope.launch {
            // Do not send audio chunks until session_started arrives from OpenRouter.
            val ready = withTimeoutOrNull(8_000L) { sessionReady.await() } ?: false
            if (!ready || isClosed.get()) return@launch
            for (pcm in pcmQueue) {
                if (isClosed.get()) break
                val encodedAudio = Base64.encodeToString(pcm, Base64.NO_WRAP)
                val payload = buildJsonObject {
                    put("message_type", "input_audio_chunk")
                    put("audio_base_64", encodedAudio)
                    put("sample_rate", TARGET_SAMPLE_RATE)
                    put("commit", false)
                }.toString()
                liveSocket?.send(payload)
            }
        }
    }

    private fun handleRealtimeFrame(raw: String) {
        val obj = runCatching { parser.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return
        val kind = obj["message_type"]?.jsonPrimitive?.contentOrNull.orEmpty()
        if (kind == "session_started") {
            sessionReady.complete(true)
            return
        }
        val hasError = obj["error"] != null || kind.endsWith("error")
        if (hasError) {
            sessionReady.complete(false)
            abortWithError("OpenRouter returned a realtime transcription error.")
            return
        }
        val text = obj["text"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (text.isEmpty()) return
        when (kind) {
            "partial_transcript" -> eventBus.tryEmit(SpeechEvent.Partial(text))
            "committed_transcript" -> eventBus.tryEmit(SpeechEvent.Utterance(text))
        }
    }

    private fun runBatchClipLoop() {
        ioScope.launch {
            val vad = CommandAudio()
            try {
                for (pcm in pcmQueue) {
                    if (isClosed.get()) break
                    val finishedClips = vad.append(pcm)
                    for (wavBytes in finishedClips) {
                        uploadClipForTranscription(wavBytes)
                    }
                }
            } catch (tooLong: CommandAudio.TooLongException) {
                abortWithError(tooLong.message ?: "Utterance exceeded 30 seconds.")
            } catch (e: Exception) {
                if (!isClosed.get()) {
                    abortWithError(e.message ?: "Batch transcription failed.")
                }
            }
        }
    }

    private fun uploadClipForTranscription(wavBytes: ByteArray) {
        val requestJson = buildJsonObject {
            put("model", selectedModel.modelId)
            put("input_audio", buildJsonObject {
                put("format", "wav")
                put("data", Base64.encodeToString(wavBytes, Base64.NO_WRAP))
            })
        }.toString()

        val httpRequest = Request.Builder()
            .url(TRANSCRIPTIONS_URL)
            .header("Authorization", "Bearer $openRouterKey")
            .post(requestJson.toRequestBody(JSON_TYPE))
            .build()

        httpClient.newCall(httpRequest).execute().use { response ->
            if (!response.isSuccessful) {
                abortWithError("Transcription request failed (HTTP ${response.code}).")
                return
            }
            val body = response.body?.string().orEmpty()
            val text = runCatching {
                parser.parseToJsonElement(body).jsonObject["text"]?.jsonPrimitive?.contentOrNull
            }.getOrNull()?.trim().orEmpty()
            if (!isClosed.get() && text.isNotEmpty()) {
                eventBus.tryEmit(SpeechEvent.Utterance(text))
            }
        }
    }

    private fun abortWithError(message: String) {
        if (isClosed.getAndSet(true)) return
        sessionReady.complete(false)
        pcmQueue.close()
        liveSocket?.close(1000, "error")
        liveSocket = null
        eventBus.tryEmit(SpeechEvent.Failed(message))
    }

    companion object {
        private const val TARGET_SAMPLE_RATE = 16_000
        private const val TRANSCRIPTIONS_URL = "https://openrouter.ai/api/v1/audio/transcriptions"
        private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
