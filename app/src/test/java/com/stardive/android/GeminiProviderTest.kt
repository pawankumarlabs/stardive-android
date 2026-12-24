package com.stardive.android

import com.stardive.android.actionmodels.ActionModelPresets
import com.stardive.android.actionmodels.ChatCompletionsActionModel
import com.stardive.android.actionmodels.GeminiPreset
import com.stardive.android.actionmodels.ModelCoordinates
import com.stardive.android.agent.LocalCommand
import com.stardive.android.data.KeyProvider
import com.stardive.android.data.SecretStore
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiProviderTest {

    @Test
    fun geminiProviderConfiguredProperly() {
        assertEquals("Google Gemini", KeyProvider.GEMINI.title)
        assertEquals(SecretStore.Name.GEMINI, KeyProvider.GEMINI.account)
        assertTrue(KeyProvider.GEMINI.dashboardUrl.contains("aistudio.google.com"))
    }

    @Test
    fun geminiPresetUsesActiveDec2026Models() {
        val model = ActionModelPresets.geminiModel(
            id = "google/gemini-3.5-flash-lite",
            apiKey = "AIzaTestKey",
            turboMode = true,
        )
        assertEquals(ActionModelPresets.GEMINI_OPENAI_ENDPOINT, model.configuration.endpoint)
        assertEquals("gemini-3.5-flash-lite", model.configuration.model)
        assertEquals(ModelCoordinates.NORMALIZED_1000, model.configuration.coordinates)
        assertEquals(256, model.configuration.extraBody["max_tokens"]?.jsonPrimitive?.int)
        assertEquals("gemini-3.5-flash-lite", GeminiPreset.FLASH_LITE.modelId)
        assertEquals("gemini-helium", GeminiPreset.HELIUM.modelId)
    }

    @Test
    fun parsesGoogleJsonArrayErrorMessages() {
        val body = """[{"error":{"code":404,"message":"models/gemini-2.5-flash is not found for API version v1beta","status":"NOT_FOUND"}}]"""
        val msg = ChatCompletionsActionModel.parseServerMessage(body)
        assertEquals("models/gemini-2.5-flash is not found for API version v1beta", msg)
    }

    @Test
    fun catchesHinglishBackPhrasesLocally() {
        assertEquals(LocalCommand.Back, LocalCommand.fromUtterance("back kar do"))
        assertEquals(LocalCommand.Back, LocalCommand.fromUtterance("back kardo"))
        assertEquals(LocalCommand.Back, LocalCommand.fromUtterance("pack kar do"))
    }
}
