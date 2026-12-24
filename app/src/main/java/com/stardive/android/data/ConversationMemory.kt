package com.stardive.android.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Serializable
data class MemoryEntry(
    val timestampMs: Long,
    val userSaid: String,
    val summary: String = "",
    val app: String = "",
)

/**
 * Persistent on-device conversation memory backed by SharedPreferences JSON.
 * Survives Stop/Talk sessions, app switching, and full app restarts so Stardive
 * always remembers what you previously asked and did.
 */
class ConversationMemory(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("stardive_memory", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val timeFormat = SimpleDateFormat("HH:mm", Locale.US)

    private val _entries = MutableStateFlow(loadEntries())
    val entries: StateFlow<List<MemoryEntry>> = _entries.asStateFlow()

    private val _enabled = MutableStateFlow(prefs.getBoolean(KEY_ENABLED, true))
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    @Synchronized
    fun setEnabled(value: Boolean) {
        _enabled.value = value
        prefs.edit().putBoolean(KEY_ENABLED, value).apply()
    }

    @Synchronized
    fun record(userSaid: String, summary: String = "", app: String = "") {
        if (!_enabled.value) return
        val cleanUser = userSaid.trim().take(240)
        if (cleanUser.isEmpty()) return
        val cleanSummary = summary.trim().take(180)
        val entry = MemoryEntry(
            timestampMs = System.currentTimeMillis(),
            userSaid = cleanUser,
            summary = cleanSummary,
            app = app.trim().take(64),
        )
        val updated = (_entries.value + entry).takeLast(MAX_ENTRIES)
        _entries.value = updated
        saveEntries(updated)
    }

    @Synchronized
    fun updateLastSummary(summary: String, app: String = "") {
        if (!_enabled.value) return
        val current = _entries.value
        if (current.isEmpty()) return
        val last = current.last()
        val updatedLast = last.copy(
            summary = summary.trim().take(180).ifEmpty { last.summary },
            app = app.trim().take(64).ifEmpty { last.app },
        )
        val updated = current.dropLast(1) + updatedLast
        _entries.value = updated
        saveEntries(updated)
    }

    @Synchronized
    fun clear() {
        _entries.value = emptyList()
        prefs.edit().remove(KEY_ENTRIES).apply()
    }

    /**
     * Compact text block injected into [ActionPrompt] so the model remembers recent
     * turns across Stop/Talk pauses and app restarts without wasting tokens.
     */
    fun promptSummary(maxItems: Int = 8): String {
        if (!_enabled.value) return ""
        val recent = _entries.value.takeLast(maxItems)
        if (recent.isEmpty()) return ""
        return recent.joinToString("\n") { e ->
            formatEntryForPrompt(e, timeFormat.format(Date(e.timestampMs)))
        }
    }

    /** Last utterances for displaying on the MainScreen immediately after reopening the app. */
    fun recentUtterances(maxItems: Int = 12): List<String> =
        if (!_enabled.value) emptyList() else _entries.value.takeLast(maxItems).map { it.userSaid }

    private fun loadEntries(): List<MemoryEntry> {
        val raw = prefs.getString(KEY_ENTRIES, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<MemoryEntry>>(raw) }.getOrDefault(emptyList())
    }

    private fun saveEntries(list: List<MemoryEntry>) {
        runCatching {
            prefs.edit().putString(KEY_ENTRIES, json.encodeToString(list)).apply()
        }
    }

    companion object {
        private const val KEY_ENTRIES = "memory_entries_json"
        private const val KEY_ENABLED = "memory_enabled"
        private const val MAX_ENTRIES = 30

        internal fun formatEntryForPrompt(entry: MemoryEntry, hhmm: String): String = buildString {
            append("- [").append(hhmm).append("] User: ").append(entry.userSaid)
            if (entry.app.isNotEmpty()) append(" (app: ").append(entry.app).append(')')
            if (entry.summary.isNotEmpty()) append(" -> ").append(entry.summary)
        }
    }
}
