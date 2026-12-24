package com.stardive.android

import com.stardive.android.actionmodels.ActionPrompt
import com.stardive.android.data.ConversationMemory
import com.stardive.android.data.MemoryEntry
import com.stardive.android.protocol.ModelRequest
import com.stardive.android.protocol.Observation
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationMemoryTest {

    @Test
    fun formatEntryIncludesAppAndSummaryWhenPresent() {
        val entry = MemoryEntry(
            timestampMs = 0L,
            userSaid = "YouTube kholo aur lo-fi search karo",
            summary = "Searching lo-fi in YouTube",
            app = "YouTube",
        )
        val line = ConversationMemory.formatEntryForPrompt(entry, "14:25")
        assertTrue(line.contains("[14:25]"))
        assertTrue(line.contains("User: YouTube kholo aur lo-fi search karo"))
        assertTrue(line.contains("(app: YouTube)"))
        assertTrue(line.contains("-> Searching lo-fi in YouTube"))
    }

    @Test
    fun formatEntryOmitsEmptyAppAndSummary() {
        val entry = MemoryEntry(timestampMs = 0L, userSaid = "volume kam karo")
        val line = ConversationMemory.formatEntryForPrompt(entry, "09:05")
        assertTrue(line.contains("[09:05] User: volume kam karo"))
        assertFalse(line.contains("(app:"))
        assertFalse(line.contains("->"))
    }

    @Test
    fun actionPromptInjectsMemoryOnlyWhenNonBlank() {
        val obs = Observation(jpeg = null, width = 1080.0, height = 2400.0, elements = emptyList())
        val withMemory = ModelRequest(
            instruction = "wohi phir se kholo",
            observation = obs,
            memoryContext = "- [14:25] User: open File Manager (app: File Manager) -> Opened File Manager",
        )
        val textWith = ActionPrompt.userText(withMemory)
        assertTrue(textWith.contains("Recent conversation memory"))
        assertTrue(textWith.contains("open File Manager"))
        assertTrue(textWith.contains("Instruction: wohi phir se kholo"))

        val withoutMemory = ModelRequest(
            instruction = "open Settings",
            observation = obs,
            memoryContext = "   ",
        )
        val textWithout = ActionPrompt.userText(withoutMemory)
        assertFalse(textWithout.contains("Recent conversation memory"))
        assertTrue(textWithout.startsWith("Instruction: open Settings"))
    }

    @Test
    fun systemPromptExplainsConversationMemory() {
        val sys = ActionPrompt.system()
        assertTrue(sys.contains("conversation memory", ignoreCase = true))
    }
}
