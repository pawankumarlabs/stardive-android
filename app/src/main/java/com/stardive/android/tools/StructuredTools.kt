package com.stardive.android.tools

import com.stardive.android.agent.PermissionDecision
import com.stardive.android.agent.PermissionPolicyEngine
import com.stardive.android.agent.ToolResult
import com.stardive.android.agent.UntrustedContentGuard
import com.stardive.android.protocol.Action
import com.stardive.android.protocol.Observation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

@Serializable
data class RollbackRecord(
    val kind: String, // "MOVE", "RENAME", "MKDIR"
    val primaryPath: String,
    val secondaryPath: String = "",
)

/**
 * Reliable, conflict-safe file & directory management engine with integrity verification
 * and an undo/rollback ledger.
 *
 * Implements the full 10-step autonomous organization workflow:
 * 1. Inspect target directory
 * 2. Analyze filenames, extensions, metadata
 * 3. Identify logical categories
 * 4. Generate meaningful folder names
 * 5. Build a safe organization plan
 * 6. Normalize/preserve meaningful names
 * 7. Prevent naming conflicts and accidental overwrites
 * 8. Move files into category folders
 * 9. Verify file existence & byte size integrity
 * 10. Return a structured completion report + full rollback support
 */
class FileSystemToolEngine(
    private val defaultRoot: File = File("/sdcard/Download"),
) {
    private val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
    private val rollbackStack = ArrayDeque<List<RollbackRecord>>()

    fun canRollback(): Boolean = rollbackStack.isNotEmpty()
    fun rollbackDepth(): Int = rollbackStack.size

    fun resolvePath(raw: String): File {
        val trimmed = raw.trim().ifEmpty { return defaultRoot }
        val expanded = when {
            trimmed.equals("downloads", ignoreCase = true) || trimmed.equals("download", ignoreCase = true) ->
                File(defaultRoot.parentFile ?: File("/sdcard"), "Download").path
            trimmed.equals("documents", ignoreCase = true) || trimmed.equals("docs", ignoreCase = true) ->
                File(defaultRoot.parentFile ?: File("/sdcard"), "Documents").path
            trimmed.equals("pictures", ignoreCase = true) || trimmed.equals("photos", ignoreCase = true) ->
                File(defaultRoot.parentFile ?: File("/sdcard"), "Pictures").path
            trimmed.startsWith("~/") ->
                File(defaultRoot.parentFile ?: File("/sdcard"), trimmed.removePrefix("~/")).path
            else -> trimmed
        }
        val f = File(expanded)
        return if (f.isAbsolute) f else File(defaultRoot, expanded)
    }

    fun listDir(path: String): ToolResult {
        val dir = resolvePath(path)
        if (!dir.exists()) return ToolResult(false, "Directory does not exist: ${dir.path}")
        if (!dir.isDirectory) return ToolResult(false, "Not a directory: ${dir.path}")
        val children = dir.listFiles()?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
            ?: return ToolResult(false, "Cannot read directory (storage permission may be needed): ${dir.path}")
        val lines = children.take(80).map { f ->
            val kind = if (f.isDirectory) "DIR" else "FILE"
            val ext = if (f.isFile && f.extension.isNotEmpty()) ".${f.extension.lowercase()}" else ""
            val modified = dateFmt.format(Date(f.lastModified()))
            "$kind | ${f.name} | ${formatBytes(f.length())} | $ext | $modified"
        }
        val extra = if (children.size > 80) "\n... (${children.size - 80} more items)" else ""
        val raw = "Path: ${dir.path}\nTotal: ${children.size} items\n" + lines.joinToString("\n") + extra
        return ToolResult(
            ok = true,
            summary = "Listed ${children.size} items in ${dir.name}",
            rawOutput = UntrustedContentGuard.fence("list_dir:${dir.path}", raw),
        )
    }

    fun inspectFile(path: String): ToolResult {
        val file = resolvePath(path)
        if (!file.exists()) return ToolResult(false, "File does not exist: ${file.path}")
        if (file.isDirectory) return listDir(file.path)
        val preview = if (isTextExtension(file.extension.lowercase())) {
            runCatching {
                file.bufferedReader().use { r ->
                    val buf = CharArray(800)
                    val n = r.read(buf)
                    if (n > 0) String(buf, 0, n) else "(empty)"
                }
            }.getOrDefault("(unreadable)")
        } else {
            "(binary ${file.extension.ifEmpty { "file" }})"
        }
        val raw = buildString {
            appendLine("Name: ${file.name}")
            appendLine("Path: ${file.path}")
            appendLine("Size: ${formatBytes(file.length())} (${file.length()} bytes)")
            appendLine("Modified: ${dateFmt.format(Date(file.lastModified()))}")
            appendLine("Preview:")
            append(preview)
        }
        return ToolResult(
            ok = true,
            summary = "Inspected ${file.name} (${formatBytes(file.length())})",
            rawOutput = UntrustedContentGuard.fence("inspect_file:${file.path}", raw),
        )
    }

    @Synchronized
    fun makeDir(path: String): ToolResult {
        val dir = resolvePath(path)
        if (dir.exists()) {
            return if (dir.isDirectory) ToolResult(true, "Directory already exists: ${dir.name}")
            else ToolResult(false, "A file with this name already exists: ${dir.path}")
        }
        val created = runCatching { dir.mkdirs() }.getOrDefault(false)
        if (!created || !dir.isDirectory) {
            return ToolResult(false, "Failed to create directory: ${dir.path}")
        }
        rollbackStack.addLast(listOf(RollbackRecord("MKDIR", dir.path)))
        return ToolResult(true, "Created directory ${dir.path}", reversible = true)
    }

    @Synchronized
    fun moveFile(fromPath: String, toPath: String): ToolResult {
        val src = resolvePath(fromPath)
        if (!src.exists()) return ToolResult(false, "Source not found: ${src.path}")
        val targetHint = resolvePath(toPath)
        val destRaw = if (targetHint.isDirectory || toPath.endsWith("/")) {
            targetHint.mkdirs()
            File(targetHint, src.name)
        } else {
            targetHint.parentFile?.mkdirs()
            targetHint
        }
        val safeDest = uniqueNonConflictingFile(destRaw)
        val originalSize = if (src.isFile) src.length() else -1L
        val moved = moveVerified(src, safeDest, originalSize)
        if (!moved) return ToolResult(false, "Move failed or integrity check failed: ${src.name} -> ${safeDest.path}")
        rollbackStack.addLast(listOf(RollbackRecord("MOVE", safeDest.path, src.path)))
        val note = if (safeDest.name != destRaw.name) " (renamed to ${safeDest.name} to avoid overwrite)" else ""
        return ToolResult(true, "Moved ${src.name} -> ${safeDest.parentFile?.name}/${safeDest.name}$note", reversible = true)
    }

    @Synchronized
    fun renameFile(path: String, newName: String): ToolResult {
        val src = resolvePath(path)
        if (!src.exists()) return ToolResult(false, "File not found: ${src.path}")
        val sanitized = newName.trim().replace(Regex("[/\\\\:*?\"<>|]"), "_")
        if (sanitized.isEmpty()) return ToolResult(false, "Invalid new filename")
        val targetRaw = File(src.parentFile, sanitized)
        if (src.absolutePath == targetRaw.absolutePath) return ToolResult(true, "Filename unchanged: ${src.name}")
        val safeDest = uniqueNonConflictingFile(targetRaw)
        val originalSize = if (src.isFile) src.length() else -1L
        val ok = moveVerified(src, safeDest, originalSize)
        if (!ok) return ToolResult(false, "Rename failed for ${src.name}")
        rollbackStack.addLast(listOf(RollbackRecord("RENAME", safeDest.path, src.path)))
        return ToolResult(true, "Renamed ${src.name} -> ${safeDest.name}", reversible = true)
    }

    @Synchronized
    fun organizeDirectory(path: String): ToolResult {
        val dir = resolvePath(path)
        if (!dir.exists() || !dir.isDirectory) {
            return ToolResult(false, "Target directory not found: ${dir.path}")
        }
        val files = dir.listFiles()?.filter { it.isFile && !it.name.startsWith(".") }.orEmpty()
        if (files.isEmpty()) {
            return ToolResult(true, "No loose files to organize in ${dir.name}")
        }

        val rollbackBatch = mutableListOf<RollbackRecord>()
        val createdDirs = mutableSetOf<String>()
        val categoryCounts = linkedMapOf<String, Int>()
        val failures = mutableListOf<String>()
        var verifiedMoves = 0

        for (file in files.sortedBy { it.name.lowercase() }) {
            val category = categorize(file)
            val catDir = File(dir, category)
            if (!catDir.exists()) {
                if (catDir.mkdirs()) {
                    createdDirs.add(catDir.path)
                    rollbackBatch.add(RollbackRecord("MKDIR", catDir.path))
                } else {
                    failures.add("${file.name}: could not create $category")
                    continue
                }
            }
            val dest = uniqueNonConflictingFile(File(catDir, file.name))
            val origSize = file.length()
            if (moveVerified(file, dest, origSize)) {
                rollbackBatch.add(RollbackRecord("MOVE", dest.path, file.path))
                categoryCounts[category] = (categoryCounts[category] ?: 0) + 1
                verifiedMoves++
            } else {
                failures.add("${file.name}: move/verify failed")
            }
        }

        if (rollbackBatch.isNotEmpty()) {
            rollbackStack.addLast(rollbackBatch)
        }

        val breakdown = categoryCounts.entries.joinToString(", ") { "${it.key}: ${it.value}" }
        val report = buildString {
            appendLine("Organized & verified $verifiedMoves/${files.size} files in ${dir.path}")
            if (breakdown.isNotEmpty()) appendLine("Categories: $breakdown")
            if (createdDirs.isNotEmpty()) appendLine("Folders created: ${createdDirs.size}")
            if (failures.isNotEmpty()) appendLine("Issues (${failures.size}): ${failures.joinToString("; ")}")
            appendLine("Rollback available: use 'rollback' or Undo to revert.")
        }.trimEnd()

        return ToolResult(
            ok = failures.isEmpty(),
            summary = "Organized $verifiedMoves/${files.size} files ($breakdown)",
            rawOutput = report,
            reversible = rollbackBatch.isNotEmpty(),
        )
    }

    @Synchronized
    fun rollbackLast(): ToolResult {
        val batch = rollbackStack.removeLastOrNull()
            ?: return ToolResult(false, "Nothing to roll back.")
        var reverted = 0
        val errors = mutableListOf<String>()
        for (rec in batch.asReversed()) {
            runCatching {
                when (rec.kind) {
                    "MOVE", "RENAME" -> {
                        val current = File(rec.primaryPath)
                        val original = File(rec.secondaryPath)
                        if (current.exists()) {
                            original.parentFile?.mkdirs()
                            val ok = moveVerified(current, uniqueNonConflictingFile(original), if (current.isFile) current.length() else -1L)
                            if (ok) reverted++ else errors.add("Could not restore ${original.name}")
                        }
                    }
                    "MKDIR" -> {
                        val dir = File(rec.primaryPath)
                        if (dir.isDirectory && dir.list().isNullOrEmpty()) {
                            if (dir.delete()) reverted++
                        }
                    }
                }
            }.onFailure { errors.add(it.message ?: "rollback error") }
        }
        return ToolResult(
            ok = errors.isEmpty(),
            summary = "Rolled back $reverted action(s)" + if (errors.isNotEmpty()) " (${errors.size} issue(s))" else "",
            rawOutput = errors.joinToString("\n"),
        )
    }

    private fun moveVerified(src: File, dest: File, originalSize: Long): Boolean {
        val renamed = runCatching { src.renameTo(dest) }.getOrDefault(false)
        if (!renamed) {
            val copied = runCatching {
                src.copyTo(dest, overwrite = false)
                true
            }.getOrDefault(false)
            if (!copied) return false
            if (originalSize >= 0 && dest.length() != originalSize) {
                runCatching { dest.delete() }
                return false
            }
            if (src.isFile) runCatching { src.delete() }
        }
        if (!dest.exists()) return false
        if (originalSize >= 0 && dest.isFile && dest.length() != originalSize) return false
        return true
    }

    companion object {
        fun categorize(file: File): String {
            val ext = file.extension.lowercase(Locale.US)
            val name = file.name.lowercase(Locale.US)
            return when {
                name.contains("screenshot") || ext in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "svg") -> "Images"
                ext in setOf("mp4", "mkv", "mov", "avi", "webm", "3gp") -> "Videos"
                ext in setOf("mp3", "wav", "m4a", "flac", "ogg", "aac", "opus") -> "Audio"
                ext in setOf("pdf", "doc", "docx", "txt", "md", "rtf", "xls", "xlsx", "csv", "ppt", "pptx") -> "Documents"
                ext in setOf("zip", "rar", "7z", "tar", "gz", "bz2") -> "Archives"
                ext in setOf("apk", "xapk", "aab", "exe", "dmg", "deb") -> "Apps"
                ext in setOf("kt", "java", "py", "js", "ts", "json", "xml", "yaml", "yml", "html", "css", "sh", "c", "cpp") -> "Code"
                else -> "Others"
            }
        }

        fun uniqueNonConflictingFile(candidate: File): File {
            if (!candidate.exists()) return candidate
            val parent = candidate.parentFile
            val base = candidate.nameWithoutExtension
            val ext = candidate.extension
            var idx = 1
            while (idx <= 500) {
                val nextName = if (ext.isNotEmpty()) "${base}_$idx.$ext" else "${base}_$idx"
                val next = File(parent, nextName)
                if (!next.exists()) return next
                idx++
            }
            return File(parent, "${base}_${System.currentTimeMillis()}${if (ext.isNotEmpty()) ".$ext" else ""}")
        }

        private fun isTextExtension(ext: String): Boolean = ext in setOf(
            "txt", "md", "json", "xml", "csv", "log", "kt", "java", "py", "js", "ts", "html", "css", "yaml", "yml", "sh", "ini", "conf",
        )

        private fun formatBytes(bytes: Long): String = when {
            bytes < 1024L -> "${bytes}B"
            bytes < 1024L * 1024L -> String.format(Locale.US, "%.1fKB", bytes / 1024.0)
            else -> String.format(Locale.US, "%.1fMB", bytes / (1024.0 * 1024.0))
        }
    }
}

/**
 * Bounded, policy-checked terminal executor. Blocks destructive/privileged commands,
 * enforces a strict timeout, caps output, and fences stdout/stderr as untrusted data.
 */
class TerminalToolEngine(
    private val timeoutSeconds: Long = 8L,
    private val maxOutputChars: Int = 1800,
) {
    suspend fun execute(command: String): ToolResult = withContext(Dispatchers.IO) {
        val dummyObs = Observation(null, 0.0, 0.0, emptyList())
        val verdict = PermissionPolicyEngine.evaluate(Action.Shell(command), dummyObs)
        if (verdict.decision == PermissionDecision.BLOCK_DANGEROUS) {
            return@withContext ToolResult(false, "Blocked: ${verdict.reason}")
        }
        runCatching {
            val process = ProcessBuilder("/system/bin/sh", "-c", command)
                .redirectErrorStream(true)
                .start()
            val finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                return@withContext ToolResult(false, "Shell command timed out after ${timeoutSeconds}s")
            }
            val output = process.inputStream.bufferedReader().readText().take(maxOutputChars)
            val exit = process.exitValue()
            ToolResult(
                ok = exit == 0,
                summary = if (exit == 0) "Shell exited 0" else "Shell exited with code $exit",
                rawOutput = UntrustedContentGuard.fence("shell", output),
            )
        }.getOrElse { err ->
            // Fallback to /bin/sh on Linux JVM unit tests
            runCatching {
                val process = ProcessBuilder("/bin/sh", "-c", command)
                    .redirectErrorStream(true)
                    .start()
                val finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
                if (!finished) {
                    process.destroyForcibly()
                    return@withContext ToolResult(false, "Shell command timed out after ${timeoutSeconds}s")
                }
                val output = process.inputStream.bufferedReader().readText().take(maxOutputChars)
                val exit = process.exitValue()
                ToolResult(
                    ok = exit == 0,
                    summary = if (exit == 0) "Shell exited 0" else "Shell exited with code $exit",
                    rawOutput = UntrustedContentGuard.fence("shell", output),
                )
            }.getOrElse { ToolResult(false, "Shell unavailable: ${err.message}") }
        }
    }
}
