package com.stardive.android

import com.stardive.android.actionmodels.ActionPrompt
import com.stardive.android.actionmodels.ModelCoordinates
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionPromptSkillsTest {

    @Test
    fun systemPromptContainsIdentityPurposeAndSkillsPlaybook() {
        val sys = ActionPrompt.system(ModelCoordinates.NORMALIZED_1000)
        assertTrue(sys.contains("IDENTITY & PURPOSE"))
        assertTrue(sys.contains("Stardive"))
        assertTrue(sys.contains("Pawan Kumar Bhagaus"))
        assertTrue(sys.contains("SKILLS PLAYBOOK"))
        assertTrue(sys.contains("1. System Controls:"))
        assertTrue(sys.contains("2. App Switching:"))
        assertTrue(sys.contains("3. In-App Search & Typing:"))
        assertTrue(sys.contains("4. Navigation & Scrolling:"))
        assertTrue(sys.contains("5. Direct Answers (Voice Reply):"))
        assertTrue(sys.contains("6. Hinglish & Voice-Typo Tolerance:"))
        assertTrue(sys.contains("7. CONVERSATION MEMORY:"))
        assertTrue(sys.contains("8. Safety & Stuck Guard:"))
        assertTrue(sys.contains("0-1000"))
    }
}
