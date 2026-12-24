package com.stardive.android

import com.stardive.android.overlay.AgentCursorOverlay
import com.stardive.android.speech.VoiceSpeaker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceAndCursorTest {

    @Test
    fun sanitizeForSpeechStripsMarkdownAndUrls() {
        val raw = "Haan **YouTube** khol raha hoon! Check https://example.com/foo  #ok"
        assertEquals("Haan YouTube khol raha hoon! Check ok", VoiceSpeaker.sanitizeForSpeech(raw))
    }

    @Test
    fun smootherStepIsMonotonicAndSmoothAtEndpoints() {
        assertEquals(0f, AgentCursorOverlay.smootherStep(-0.2f), 0.0001f)
        assertEquals(0f, AgentCursorOverlay.smootherStep(0f), 0.0001f)
        assertEquals(0.5f, AgentCursorOverlay.smootherStep(0.5f), 0.0001f)
        assertEquals(1f, AgentCursorOverlay.smootherStep(1f), 0.0001f)
        assertEquals(1f, AgentCursorOverlay.smootherStep(1.5f), 0.0001f)
        val p1 = AgentCursorOverlay.smootherStep(0.1f)
        val p2 = AgentCursorOverlay.smootherStep(0.5f)
        val p3 = AgentCursorOverlay.smootherStep(0.9f)
        // Quintic S-curve accelerates gently near 0 and decelerates gently near 1
        assertTrue(p1 < 0.02f)
        assertTrue(p2 > p1 && p3 > p2)
        assertTrue(p3 > 0.98f)
    }
}
