package com.stardive.android.speech

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.stardive.android.protocol.SpeechEvent
import com.stardive.android.protocol.SpeechRecognizing
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Wraps Android's native [SpeechRecognizer] (preferring on-device recognition on Android 12+)
 * in a continuous listening loop that emits partial and final transcripts.
 */
class AndroidSpeechRecognizer(private val context: Context) : SpeechRecognizing {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val eventFlow = MutableSharedFlow<SpeechEvent>(extraBufferCapacity = 64)
    override val events: Flow<SpeechEvent> = eventFlow.asSharedFlow()

    private val running = AtomicBoolean(false)
    private var recognizer: SpeechRecognizer? = null
    private var lastPartial = ""

    override suspend fun start(sampleRate: Int) {
        if (running.getAndSet(true)) return
        mainHandler.post {
            if (!running.get()) return@post
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                eventFlow.tryEmit(
                    SpeechEvent.Failed("Android Speech recognition is not available on this device. Add a Soniox or OpenRouter key instead.")
                )
                running.set(false)
                return@post
            }
            createRecognizer()
            beginListening()
        }
    }

    // Android SpeechRecognizer manages the microphone internally.
    override fun append(pcm16: ByteArray) = Unit

    override suspend fun stop() {
        if (!running.getAndSet(false)) return
        mainHandler.post {
            runCatching { recognizer?.stopListening() }
            runCatching { recognizer?.cancel() }
            runCatching { recognizer?.destroy() }
            recognizer = null
        }
    }

    private fun createRecognizer() {
        val sr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        ) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        } else {
            SpeechRecognizer.createSpeechRecognizer(context)
        }
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit

            override fun onPartialResults(partialResults: Bundle?) {
                if (!running.get()) return
                val text = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                if (text.isNotEmpty() && text != lastPartial) {
                    lastPartial = text
                    eventFlow.tryEmit(SpeechEvent.Partial(text))
                }
            }

            override fun onResults(results: Bundle?) {
                if (!running.get()) return
                val text = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                lastPartial = ""
                if (text.isNotEmpty()) {
                    eventFlow.tryEmit(SpeechEvent.Utterance(text))
                }
                scheduleRestart(60L)
            }

            override fun onError(error: Int) {
                if (!running.get()) return
                lastPartial = ""
                when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                    SpeechRecognizer.ERROR_CLIENT,
                    -> scheduleRestart(120L)

                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> scheduleRestart(300L)

                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                        eventFlow.tryEmit(SpeechEvent.Failed("Microphone permission is required for voice input."))
                        running.set(false)
                    }

                    else -> scheduleRestart(250L)
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })
        recognizer = sr
    }

    private fun beginListening() {
        if (!running.get()) return
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 350L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 400L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 250L)
        }
        runCatching { recognizer?.startListening(intent) }
    }

    private fun scheduleRestart(delayMs: Long) {
        mainHandler.postDelayed({
            if (running.get()) beginListening()
        }, delayMs)
    }
}
