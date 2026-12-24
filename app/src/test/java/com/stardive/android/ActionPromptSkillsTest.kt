package com.stardive.android

import com.stardive.android.actionmodels.ActionPrompt
import com.stardive.android.actionmodels.ModelCoordinates
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionPromptSkillsTest {

    @Test
    fun systemPromptContainsIdentityPurposeAndAutonomousSkillsPlaybook() {
        val sys = ActionPrompt.system(ModelCoordinates.NORMALIZED_1000)
        assertTrue(sys.contains("IDENTITY & PURPOSE"))
        assertTrue(sys.contains("Stardive"))
        assertTrue(sys.contains("Pawan Kumar Bhagaus"))
        assertTrue(sys.contains("AUTONOMOUS SKILLS PLAYBOOK"))
        assertTrue(sys.contains("1. Goal-Driven Planning:"))
        assertTrue(sys.contains("2. Structured Tools First:"))
        assertTrue(sys.contains("3. File Organization Autonomy:"))
        assertTrue(sys.contains("4. System Controls:"))
        assertTrue(sys.contains("5. App Switching:"))
        assertTrue(sys.contains("6. In-App Search & Typing:"))
        assertTrue(sys.contains("7. Direct Answers (Voice Reply):"))
        assertTrue(sys.contains("8. Hinglish & STT Tolerance:"))
        assertTrue(sys.contains("9. Conversation Memory:"))
        assertTrue(sys.contains("10. Error Recovery & Anti-Loop:"))
        assertTrue(sys.contains("11. Permission Policy:"))
        assertTrue(sys.contains("12. Verify Before Done:"))
        assertTrue(sys.contains("0-1000"))
    }
}
