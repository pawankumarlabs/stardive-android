package com.stardive.android.agent

import com.stardive.android.protocol.Action
import com.stardive.android.protocol.Observation
import com.stardive.android.protocol.ScreenElement

/**
 * Deterministic check outside the model for actions that send, post, pay, buy or delete.
 */
object RiskGate {
    const val LONGEST_CONTROL_NAME = 6

    private val committing: List<List<String>> = listOf(
        listOf("send"), listOf("resend"), listOf("post"), listOf("repost"),
        listOf("reply"), listOf("tweet"), listOf("retweet"), listOf("publish"),
        listOf("submit"), listOf("pay"), listOf("buy"), listOf("purchase"),
        listOf("subscribe"), listOf("donate"), listOf("checkout"), listOf("transfer"),
        listOf("confirm"), listOf("place", "order"), listOf("order", "now"),
        listOf("complete", "order"),
    )

    private val deleting: List<List<String>> = listOf(
        listOf("delete"), listOf("remove"), listOf("erase"), listOf("trash")
    )

    private val messaging: List<List<String>> = listOf(
        listOf("message"), listOf("imessage"), listOf("reply"), listOf("comment"),
        listOf("chat"), listOf("send"), listOf("post"), listOf("tweet")
    )

    fun risk(of: Action, inObs: Observation): String? {
        return when (of) {
            is Action.Tap, is Action.TapPoint -> {
                val target = inObs.targetOf(of) ?: return null
                if (isNeverRisky(target)) return null
                val (px, py) = inObs.pointOf(of) ?: return null
                val risky = inObs.elementsAt(px, py).firstOrNull { el ->
                    !isNeverRisky(el) && namesOf(el).any { mentions(it, committing) || mentions(it, deleting) }
                } ?: return null
                "Tap ${risky.label.ifEmpty { risky.identifier }}"
            }
            is Action.Enter -> if (commitsOnReturn(inObs)) "Send with the Return key" else null
            else -> null
        }
    }

    private fun isNeverRisky(el: ScreenElement): Boolean = el.isKey || el.isTextInput || el.isToggle

    private fun commitsOnReturn(obs: Observation): Boolean = obs.elements.any { el ->
        val vocab = if (el.isTextInput) messaging else committing
        !el.isToggle && namesOf(el).any { mentions(it, vocab) }
    }

    private fun namesOf(el: ScreenElement): List<List<String>> {
        val labelWords = words(el.label)
        val labelIsAName = labelWords.size <= LONGEST_CONTROL_NAME || el.isTextInput
        return listOf(if (labelIsAName) labelWords else emptyList(), words(el.identifier))
    }

    private fun mentions(words: List<String>, phrases: List<List<String>>): Boolean =
        phrases.any { phrase ->
            if (words.size < phrase.size) false
            else (0..(words.size - phrase.size)).any { i ->
                words.subList(i, i + phrase.size) == phrase
            }
        }

    /**
     * Lower-case words of a label or identifier, split at punctuation, spaces and camel-case humps:
     * "sendButton" -> ["send", "button"].
     */
    fun words(text: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var prevLower = false
        for (ch in text) {
            val isWordChar = ch.isLetterOrDigit()
            if (current.isNotEmpty() && (!isWordChar || (ch.isUpperCase() && prevLower))) {
                result.add(current.toString())
                current.setLength(0)
            }
            if (isWordChar) current.append(ch.lowercaseChar())
            prevLower = ch.isLowerCase()
        }
        if (current.isNotEmpty()) result.add(current.toString())
        return result
    }
}
