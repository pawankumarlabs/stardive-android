package com.stardive.android.accessibility

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * In-memory live diagnostic log ring buffer (newest first, max 100 entries)
 * for tracing voice commands, fast-path actions, LLM turns, and errors.
 */
object DiagLog {
    private const val MAX_ENTRIES = 100
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    private val _entries = MutableStateFlow<List<String>>(emptyList())
    val entries: StateFlow<List<String>> = _entries.asStateFlow()

    @Synchronized
    fun log(tag: String, message: String) {
        val stamp = timeFormat.format(Date())
        val line = "$stamp [$tag] ${message.replace('\n', ' ').take(180)}"
        _entries.value = (listOf(line) + _entries.value).take(MAX_ENTRIES)
    }

    @Synchronized
    fun clear() {
        _entries.value = emptyList()
    }
}
