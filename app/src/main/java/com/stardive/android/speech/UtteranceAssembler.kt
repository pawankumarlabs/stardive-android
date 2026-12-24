package com.stardive.android.speech

import com.stardive.android.protocol.SpeechEvent

/**
 * Turns Soniox's token stream into partial and finished utterance events.
 */
class UtteranceAssembler(private val fallbackDelayMs: Long?) {
    private var finalText = ""
    private var provisionalText = ""
    private var shownText = ""
    private var lastChangeMs: Long? = null
    private var discardingUntilFinalized = false
    private var regrowing = false
    private var separateNextWord = false

    val text: String get() = (finalText + provisionalText).trim()

    fun fallbackDeadlineMs(): Long? {
        val delay = fallbackDelayMs ?: return null
        val changed = lastChangeMs ?: return null
        return if (text.isEmpty()) null else changed + delay
    }

    fun consume(tokens: List<SonioxToken>, nowMs: Long): List<SpeechEvent> {
        val events = mutableListOf<SpeechEvent>()
        val before = text
        provisionalText = ""
        for (token in tokens) {
            if (discardingUntilFinalized) {
                if (token.isFinal && token.text == SonioxToken.FINALIZE_MARKER) {
                    discardingUntilFinalized = false
                }
                continue
            }
            if (token.isMarker) {
                if (token.isFinal) {
                    endUtterance(includingProvisional = false)?.let { events.add(it) }
                }
            } else if (token.isFinal) {
                finalText += separated(token.text)
                if (token.text.isNotEmpty()) separateNextWord = false
            } else {
                provisionalText += if (provisionalText.isEmpty()) separated(token.text) else token.text
            }
        }
        val current = text
        if (current != before || lastChangeMs == null) lastChangeMs = nowMs
        if (current != shownText && !(regrowing && shownText.startsWith(current))) {
            regrowing = false
            shownText = current
            events.add(SpeechEvent.Partial(current))
        }
        return events
    }

    fun expireFallback(nowMs: Long): SpeechEvent? {
        val deadline = fallbackDeadlineMs() ?: return null
        if (nowMs < deadline) return null
        discardingUntilFinalized = true
        return endUtterance(includingProvisional = true)
    }

    fun streamRestarted(nowMs: Long) {
        provisionalText = ""
        discardingUntilFinalized = false
        regrowing = true
        separateNextWord = finalText.lastOrNull()?.let { !it.isWhitespace() } == true
        lastChangeMs = nowMs
    }

    fun finish(): SpeechEvent? = endUtterance(includingProvisional = true)

    private fun endUtterance(includingProvisional: Boolean): SpeechEvent? {
        val utterance = (if (includingProvisional) finalText + provisionalText else finalText).trim()
        finalText = ""
        provisionalText = ""
        shownText = ""
        regrowing = false
        separateNextWord = false
        lastChangeMs = null
        if (!utterance.any { it.isLetterOrDigit() }) return null
        return SpeechEvent.Utterance(utterance)
    }

    private fun separated(text: String): String {
        val first = text.firstOrNull() ?: return text
        return if (separateNextWord && first.isLetterOrDigit()) " $text" else text
    }
}
