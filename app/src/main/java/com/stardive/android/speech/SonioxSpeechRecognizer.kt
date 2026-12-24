package com.stardive.android.speech

import com.stardive.android.protocol.SpeechEvent
import com.stardive.android.protocol.SpeechRecognizing
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString.Companion.toByteString
import java.util.ArrayDeque
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class SonioxSpeechRecognizer(
    private val apiKey: String,
    private val model: String = "stt-rt-v4",
    private val languageHints: List<String> = emptyList(),
    private val endpoint: SonioxEndpointSettings = SonioxEndpointSettings(),
) : SpeechRecognizing {

    private val _events = MutableSharedFlow<SpeechEvent>(extraBufferCapacity = 64)
    override val events: Flow<SpeechEvent> = _events.asSharedFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .connectTimeout(10, TimeUnit.SECONDS)
        .build()

    private val sendLock = Any()
    private val pendingAudio = ArrayDeque<ByteArray>()
    private val startSent = AtomicBoolean(false)
    private val stopped = AtomicBoolean(false)
    private val pingCounter = AtomicInteger(0)

    @Volatile
    private var webSocket: WebSocket? = null
    private var assembler = UtteranceAssembler(endpoint.fallbackDelayMs)
    private var timerJob: Job? = null
    private var sampleRate = 16000
    private var lastAttemptedReconnect = 0L

    override suspend fun start(sampleRate: Int) {
        this.sampleRate = sampleRate
        stopped.set(false)
        synchronized(sendLock) {
            startSent.set(false)
            pendingAudio.clear()
        }
        assembler = UtteranceAssembler(endpoint.fallbackDelayMs)
        openSocket(isRestart = false)
        timerJob?.cancel()
        timerJob = scope.launch {
            var lastPingMs = System.currentTimeMillis()
            while (isActive && !stopped.get()) {
                delay(200L)
                if (!startSent.get()) continue
                val now = System.currentTimeMillis()
                val fallback = synchronized(this@SonioxSpeechRecognizer) { assembler.expireFallback(now) }
                if (fallback != null) {
                    synchronized(sendLock) {
                        if (startSent.get()) webSocket?.send(SonioxRequest.FINALIZE)
                    }
                    _events.tryEmit(fallback)
                }
                if (now - lastPingMs >= 10_000L) {
                    lastPingMs = now
                    synchronized(sendLock) {
                        if (startSent.get()) webSocket?.send(SonioxRequest.ping(pingCounter.incrementAndGet()))
                    }
                }
            }
        }
    }

    private fun openSocket(isRestart: Boolean) {
        synchronized(sendLock) {
            startSent.set(false)
            webSocket?.cancel()
            webSocket = null
        }
        val request = Request.Builder()
            .url(SonioxRequest.URL)
            .header("Authorization", "Bearer $apiKey")
            .build()
        val socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (stopped.get()) {
                    webSocket.close(1000, "stopped")
                    return
                }
                val startFrame = SonioxRequest.startJson(model, languageHints, sampleRate, endpoint)
                synchronized(sendLock) {
                    if (this@SonioxSpeechRecognizer.webSocket !== webSocket || stopped.get()) return
                    // Guarantee the JSON start request is ALWAYS frame #1 before any binary PCM frame.
                    webSocket.send(startFrame)
                    startSent.set(true)
                    flushPendingLocked(webSocket)
                }
                if (isRestart) {
                    synchronized(this@SonioxSpeechRecognizer) {
                        assembler.streamRestarted(System.currentTimeMillis())
                    }
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (stopped.get()) return
                val message = runCatching { SonioxServerMessage.parse(text) }.getOrNull() ?: return
                when (message) {
                    is SonioxServerMessage.Error -> {
                        val err = message.value
                        if (err.isRetryable && canReconnect()) {
                            reconnect()
                        } else {
                            _events.tryEmit(SpeechEvent.Failed("Soniox error (${err.code}): ${err.message}"))
                            stopped.set(true)
                        }
                    }
                    is SonioxServerMessage.Pong -> Unit
                    is SonioxServerMessage.Transcript -> {
                        val emitted = synchronized(this@SonioxSpeechRecognizer) {
                            assembler.consume(message.value.tokens, System.currentTimeMillis())
                        }
                        emitted.forEach { _events.tryEmit(it) }
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (stopped.get()) return
                synchronized(sendLock) {
                    if (this@SonioxSpeechRecognizer.webSocket === webSocket) {
                        startSent.set(false)
                    }
                }
                val code = response?.code
                if (code in 400..403) {
                    _events.tryEmit(SpeechEvent.Failed("Soniox rejected the key or request (HTTP $code)."))
                    stopped.set(true)
                } else if (canReconnect()) {
                    reconnect()
                } else {
                    _events.tryEmit(SpeechEvent.Failed("Soniox disconnected: ${t.message ?: "network error"}"))
                    stopped.set(true)
                }
            }
        })
        synchronized(sendLock) {
            if (!stopped.get()) {
                webSocket = socket
            } else {
                socket.cancel()
            }
        }
    }

    private fun flushPendingLocked(socket: WebSocket) {
        while (pendingAudio.isNotEmpty()) {
            val chunk = pendingAudio.removeFirst()
            socket.send(chunk.toByteString())
        }
    }

    private fun canReconnect(): Boolean {
        val now = System.currentTimeMillis()
        return now - lastAttemptedReconnect > 3000L
    }

    private fun reconnect() {
        lastAttemptedReconnect = System.currentTimeMillis()
        synchronized(sendLock) { startSent.set(false) }
        scope.launch {
            delay(400L)
            if (!stopped.get()) openSocket(isRestart = true)
        }
    }

    override fun append(pcm16: ByteArray) {
        if (stopped.get() || pcm16.isEmpty()) return
        synchronized(sendLock) {
            val ws = webSocket
            if (startSent.get() && ws != null) {
                ws.send(pcm16.toByteString())
            } else {
                // Buffer audio until the text start frame is actually sent on WebSocket.onOpen()
                if (pendingAudio.size >= MAX_PENDING_CHUNKS) {
                    pendingAudio.removeFirst()
                }
                pendingAudio.addLast(pcm16)
            }
        }
    }

    override suspend fun stop() {
        if (stopped.getAndSet(true)) return
        timerJob?.cancel()
        synchronized(sendLock) {
            val ws = webSocket
            if (ws != null) {
                if (startSent.get()) {
                    ws.send(SonioxRequest.END_OF_STREAM)
                }
                ws.close(1000, "done")
            }
            webSocket = null
            startSent.set(false)
            pendingAudio.clear()
        }
        synchronized(this) { assembler.finish() }?.let { _events.tryEmit(it) }
        scope.cancel()
    }

    companion object {
        private const val MAX_PENDING_CHUNKS = 64

        /**
         * Pure helper useful for testing strict text-first frame ordering.
         */
        internal fun buildOrderedFrames(
            startFrame: String,
            bufferedChunks: List<ByteArray>,
        ): List<Pair<Boolean, Any>> {
            val frames = mutableListOf<Pair<Boolean, Any>>()
            frames.add(Pair(true, startFrame)) // isText = true MUST be first
            for (chunk in bufferedChunks) {
                frames.add(Pair(false, chunk))
            }
            return frames
        }
    }
}
