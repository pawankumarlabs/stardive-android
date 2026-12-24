package com.stardive.android

import com.stardive.android.data.CatalogModel
import com.stardive.android.data.OpenRouterCredits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CreditsAndModelPlanTest {

    @Test
    fun parsesCreditsAndKeyJson() {
        val creditsJson = """{"data":{"total_credits":5.0,"total_usage":3.58}}"""
        val snap = OpenRouterCredits.parseCreditsJson(creditsJson)!!
        assertEquals(1.42, snap.remainingUsd!!, 0.001)
        assertEquals(3.58, snap.usedUsd!!, 0.001)
        assertEquals(5.0, snap.totalUsd!!, 0.001)
        assertEquals("$1.42", OpenRouterCredits.formatUsd(snap.remainingUsd))
        assertEquals("$0.0042", OpenRouterCredits.formatUsd(0.0042))

        val keyJson = """{"data":{"limit":2.0,"limit_remaining":0.05,"usage":1.95,"is_free_tier":false}}"""
        val k = OpenRouterCredits.parseKeyJson(keyJson)!!
        assertEquals(0.05, k.remainingUsd!!, 0.001)
        assertTrue(k.isLow)
        assertFalse(k.isEmpty)
        assertEquals(false, k.isFreeTier)
    }

    @Test
    fun distinguishesFreeAndPaidCatalogModels() {
        val freeBySuffix = CatalogModel(
            id = "google/gemini-2.0-flash-exp:free",
            name = "Gemini 2.0 Flash",
            provider = "Google",
            inputPrice = "—",
            outputPrice = "—",
        )
        val freeByPrice = CatalogModel(
            id = "meta-llama/llama-4-vision",
            name = "Llama 4 Vision",
            provider = "Meta",
            inputPrice = "$0",
            outputPrice = "$0",
        )
        val paid = CatalogModel(
            id = "deepseek/deepseek-v4.1-flash-1214",
            name = "DeepSeek V4.1 Flash",
            provider = "DeepSeek",
            inputPrice = "$0.14",
            outputPrice = "$0.28",
        )
        assertTrue(freeBySuffix.isFree)
        assertTrue(freeByPrice.isFree)
        assertFalse(paid.isFree)
        assertTrue(freeBySuffix.matches("free"))
        assertTrue(paid.matches("paid"))
    }
}
