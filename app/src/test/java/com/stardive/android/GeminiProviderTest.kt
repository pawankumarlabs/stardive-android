package com.stardive.android

import com.stardive.android.actionmodels.ActionModelPresets
import com.stardive.android.actionmodels.GeminiPreset
import com.stardive.android.actionmodels.ModelCoordinates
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
    fun geminiPresetBuildsDirectEndpointAndNormalizedCoordinates() {
        val model = ActionModelPresets.geminiModel(
            id = "google/gemini-2.5-flash",
            apiKey = "AIzaTestKey",
            turboMode = true,
        )
        assertEquals(ActionModelPresets.GEMINI_OPENAI_ENDPOINT, model.configuration.endpoint)
        assertEquals("gemini-2.5-flash", model.configuration.model)
        assertEquals(ModelCoordinates.NORMALIZED_1000, model.configuration.coordinates)
        assertEquals(256, model.configuration.extraBody["max_tokens"]?.jsonPrimitive?.int)
        assertEquals(GeminiPreset.FLASH.modelId, "gemini-2.5-flash")
    }
}
