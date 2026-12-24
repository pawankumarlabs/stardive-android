package com.stardive.android.accessibility

import android.content.Context
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Persistent diagnostic log ring buffer (newest first in UI, chronological in export)
 * for tracing voice commands, fast-path actions, AI turns, network events, memory,
 * accessibility state, and uncaught crashes.
 *
 * Persisted to app-internal storage so logs survive restarts and crashes.
 */
object DiagLog {
    private const val MAX_ENTRIES = 400
    private const val MAX_FILE_BYTES = 180_000L
    private const val LOG_FILE_NAME = "stardive_diagnostics.log"

    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private val fileStampFormat = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)

    private val _entries = MutableStateFlow<List<String>>(emptyList())
    val entries: StateFlow<List<String>> = _entries.asStateFlow()

    @Volatile
    private var logFile: File? = null

    @Volatile
    private var initialized = false

    @Synchronized
    fun init(context: Context) {
        if (initialized) return
        initialized = true
        val appContext = context.applicationContext
        val file = File(appContext.filesDir, LOG_FILE_NAME)
        logFile = file
        runCatching {
            if (file.exists()) {
                val lines = file.readLines()
                    .filter { it.isNotBlank() }
                    .takeLast(MAX_ENTRIES)
                    .reversed()
                _entries.value = lines
            }
        }
        installCrashHandler()
    }

    private fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                val stack = sw.toString().replace('\n', ' ').take(480)
                log("CRASH", "Thread=${thread.name} ${throwable::class.java.simpleName}: ${throwable.message} | $stack")
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    @Synchronized
    fun log(tag: String, message: String) {
        val stamp = timeFormat.format(Date())
        val cleanTag = tag.trim().uppercase(Locale.US).ifEmpty { "SYS" }
        val cleanMsg = message.replace('\n', ' ').replace('\r', ' ').trim().take(360)
        val line = "$stamp [$cleanTag] $cleanMsg"
        _entries.value = (listOf(line) + _entries.value).take(MAX_ENTRIES)
        appendToDisk(line)
    }

    private fun appendToDisk(line: String) {
        val file = logFile ?: return
        runCatching {
            if (file.exists() && file.length() > MAX_FILE_BYTES) {
                val keep = file.readLines().takeLast(MAX_ENTRIES / 2)
                file.writeText(keep.joinToString("\n") + "\n")
            }
            file.appendText(line + "\n")
        }
    }

    @Synchronized
    fun clear() {
        _entries.value = emptyList()
        runCatching { logFile?.delete() }
    }

    fun tagOf(line: String): String {
        val start = line.indexOf('[')
        val end = line.indexOf(']', start + 1)
        if (start < 0 || end <= start) return "SYS"
        return line.substring(start + 1, end).uppercase(Locale.US)
    }

    fun isErrorLine(line: String): Boolean {
        val tag = tagOf(line)
        return tag == "ERR" || tag == "ERROR" || tag == "CRASH"
    }

    fun exportReport(
        appVersion: String,
        statusSummary: String = "",
        recentTaps: List<String> = emptyList(),
    ): String {
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US).format(Date())
        val sb = StringBuilder()
        sb.appendLine("=== Stardive Android Diagnostics Report ===")
        sb.appendLine("Generated: $now")
        sb.appendLine("App Version: $appVersion")
        sb.appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, SDK ${Build.VERSION.SDK_INT})")
        if (statusSummary.isNotBlank()) {
            sb.appendLine("Status: $statusSummary")
        }
        val logsChrono = _entries.value.reversed()
        val errorCount = logsChrono.count { isErrorLine(it) }
        sb.appendLine("Logs: ${logsChrono.size} total, $errorCount errors/crashes")
        sb.appendLine()
        sb.appendLine("--- Live Logs (chronological) ---")
        if (logsChrono.isEmpty()) {
            sb.appendLine("(none)")
        } else {
            logsChrono.forEach { sb.appendLine(it) }
        }
        if (recentTaps.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("--- Recent Taps (${recentTaps.size}) ---")
            recentTaps.forEach { sb.appendLine(it) }
        }
        return sb.toString()
    }

    fun writeExportFile(context: Context, reportText: String): File {
        val dir = File(context.cacheDir, "logs").apply { mkdirs() }
        // Clean old temp exports
        dir.listFiles()?.forEach { old ->
            if (System.currentTimeMillis() - old.lastModified() > 24 * 60 * 60 * 1000L) {
                runCatching { old.delete() }
            }
        }
        val file = File(dir, "stardive-log-${fileStampFormat.format(Date())}.txt")
        file.writeText(reportText)
        return file
    }
}
