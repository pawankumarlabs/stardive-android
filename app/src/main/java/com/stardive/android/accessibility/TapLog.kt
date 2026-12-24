package com.stardive.android.accessibility

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * In-memory ring buffer storing up to 20 recent tap attempts (newest first) for Settings -> Diagnostics.
 */
object TapLog {
    private const val MAX_ENTRIES = 20
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val _entries = MutableStateFlow<List<String>>(emptyList())
    val entries: StateFlow<List<String>> = _entries.asStateFlow()

    @Synchronized
    fun record(targetLabel: String, x: Double, y: Double, screenAgeMs: Long) {
        val stamp = timeFormat.format(Date())
        val name = targetLabel.ifBlank { "point" }
        val ageSec = String.format(Locale.US, "%.1fs", screenAgeMs / 1000.0)
        val line = "$stamp  $name  (${x.roundToInt()}, ${y.roundToInt()})  age $ageSec"
        val updated = (listOf(line) + _entries.value).take(MAX_ENTRIES)
        _entries.value = updated
    }

    @Synchronized
    fun clear() {
        _entries.value = emptyList()
    }
}
