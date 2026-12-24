package com.stardive.android.speech

import android.content.Context
import android.os.Build
import android.speech.tts.TextToSpeech
import com.stardive.android.accessibility.DiagLog
import java.util.Locale

/**
 * On-device TextToSpeech speaker so Stardive can verbally acknowledge commands,
 * answer questions directly, and report task status without extra API cost.
 *
 * Respects the user's Settings toggle ([enabled]); when disabled it stays completely silent.
 */
class VoiceSpeaker(context: Context) {

    private val appContext = context.applicationContext
    private var tts: TextToSpeech? = null
    @Volatile
    private var ready = false

    @Volatile
    var enabled: Boolean = true
        set(value) {
            field = value
            if (!value) stop()
        }

    private var lastSpokenText = ""
    private var lastSpokenAtMs = 0L

    init {
        runCatching {
            tts = TextToSpeech(appContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    configureVoice()
                    ready = true
                    DiagLog.log("SYS", "VoiceSpeaker TTS ready")
                } else {
                    ready = false
                    DiagLog.log("ERR", "VoiceSpeaker TTS init failed (status=$status)")
                }
            }
        }.onFailure {
            DiagLog.log("ERR", "VoiceSpeaker init error: ${it.message}")
        }
    }

    private fun configureVoice() {
        val engine = tts ?: return
        val preferred = listOf(Locale("hi", "IN"), Locale("en", "IN"), Locale.US)
        for (loc in preferred) {
            val res = engine.isLanguageAvailable(loc)
            if (res >= TextToSpeech.LANG_AVAILABLE) {
                engine.language = loc
                break
            }
        }
        engine.setSpeechRate(1.06f)
        engine.setPitch(1.0f)
    }

    fun speak(rawText: String, interrupt: Boolean = true) {
        if (!enabled) return
        val clean = sanitizeForSpeech(rawText)
        if (clean.isEmpty()) return

        val now = System.currentTimeMillis()
        if (clean.equals(lastSpokenText, ignoreCase = true) && now - lastSpokenAtMs < 2000L) {
            return
        }
        lastSpokenText = clean
        lastSpokenAtMs = now

        val engine = tts ?: return
        if (!ready) return
        val queueMode = if (interrupt) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                engine.speak(clean, queueMode, null, "stardive_$now")
            } else {
                @Suppress("DEPRECATION")
                engine.speak(clean, queueMode, null)
            }
        }
    }

    fun stop() {
        runCatching { tts?.stop() }
    }

    fun shutdown() {
        ready = false
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
    }

    companion object {
        internal fun sanitizeForSpeech(text: String): String {
            return text
                .replace(Regex("""https?://\S+"""), "")
                .replace(Regex("""[*_`#~]+"""), "")
                .replace(Regex("""\s+"""), " ")
                .trim()
                .take(260)
        }
    }
}
