package com.stardive.android.data

import com.stardive.android.actionmodels.ActionPreset
import com.stardive.android.speech.OpenRouterSpeechRecognizer

sealed class ActionChoice {
    data object Automatic : ActionChoice()
    data class Model(val id: String) : ActionChoice()

    val primaryId: String
        get() = when (this) {
            Automatic -> ActionPreset.DEEP_SEEK.modelId
            is Model -> id
        }

    val rawValue: String
        get() = when (this) {
            Automatic -> "automatic"
            is Model -> id
        }

    companion object {
        fun fromRaw(raw: String?): ActionChoice = when (raw) {
            null, "", "automatic" -> Automatic
            "deepSeek" -> Model(ActionPreset.DEEP_SEEK.modelId)
            "terra" -> Model(ActionPreset.TERRA.modelId)
            "gemini" -> Model(ActionPreset.GEMINI.modelId)
            "opus" -> Model(ActionPreset.OPUS.modelId)
            else -> if (raw.contains('/')) Model(raw) else Automatic
        }
    }
}

sealed class VoiceChoice {
    data object Automatic : VoiceChoice()
    data object Soniox : VoiceChoice()
    data object AndroidSpeech : VoiceChoice()
    data class OpenRouter(val model: OpenRouterSpeechRecognizer.Model) : VoiceChoice()

    val rawValue: String
        get() = when (this) {
            Automatic -> "automatic"
            Soniox -> "soniox"
            AndroidSpeech -> "android"
            is OpenRouter -> model.modelId
        }

    val title: String
        get() = when (this) {
            Automatic -> "Automatic"
            Soniox -> "Soniox Realtime"
            AndroidSpeech -> "Android Speech"
            is OpenRouter -> model.title
        }

    val hint: String
        get() = when (this) {
            Automatic -> "Uses Soniox when a key is saved, otherwise Android Speech."
            Soniox -> "Live streaming transcription with your Soniox key."
            AndroidSpeech -> "Uses on-device Android Speech recognition when available."
            is OpenRouter -> if (model.isLive) {
                "Live audio goes to OpenRouter. Requires Realtime access and bills while connected."
            } else {
                "OpenRouter transcribes each command after a pause. Use Stop for an immediate stop."
            }
        }

    companion object {
        fun fromRaw(raw: String?): VoiceChoice = when (raw) {
            null, "", "automatic" -> Automatic
            "soniox" -> Soniox
            "android", "apple" -> AndroidSpeech
            else -> OpenRouterSpeechRecognizer.Model.fromId(raw)?.let { OpenRouter(it) } ?: Automatic
        }

        val allChoices: List<VoiceChoice>
            get() = listOf(Automatic, Soniox, AndroidSpeech) +
                OpenRouterSpeechRecognizer.Model.entries.map { OpenRouter(it) }
    }
}
