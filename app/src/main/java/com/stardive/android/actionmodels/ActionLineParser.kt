package com.stardive.android.actionmodels

import com.stardive.android.protocol.Action

/**
 * Turns streamed model text into actions as soon as each line is complete.
 * Handles run-together actions after digits ("tap 38tap_xy 376 905") and
 * comma/semicolon-separated actions ("tap 37, tap 40").
 */
class ActionLineParser {
    private val pending = StringBuilder()

    fun feed(delta: String): List<Action> {
        pending.append(delta)
        val actions = mutableListOf<Action>()
        while (true) {
            val nl = pending.indexOfFirst { it == '\n' || it == '\r' }
            if (nl < 0) break
            val line = pending.substring(0, nl)
            // Handle \r\n as a single newline
            val dropEnd = if (pending[nl] == '\r' && nl + 1 < pending.length && pending[nl + 1] == '\n') nl + 2 else nl + 1
            pending.delete(0, dropEnd)
            actions += parseLine(line)
        }
        return actions
    }

    fun finish(): List<Action> {
        val line = pending.toString()
        pending.setLength(0)
        return parseLine(line)
    }

    companion object {
        private val keywords = setOf(
            "tap", "type", "enter", "swipe", "home", "back", "open",
            "volume", "vol", "brightness", "torch", "flashlight", "media",
            "quick_settings", "notifications", "recents", "screenshot", "lock_screen", "panel",
            "plan", "verify", "list_dir", "inspect_file", "mkdir", "move_file",
            "rename_file", "organize_dir", "rollback", "shell",
            "wait", "confirm", "say", "done",
        )

        private fun parseLine(line: String): List<Action> {
            val whole = ActionLine.parse(line)
            if (whole != null && carriesText(whole)) return listOf(whole)
            val pieces = split(line)
            if (pieces.size > 1) {
                val parsed = pieces.mapNotNull { ActionLine.parse(it) }
                if (parsed.size == pieces.size) return parsed
            }
            return whole?.let { listOf(it) } ?: emptyList()
        }

        private fun split(line: String): List<String> {
            val pieces = mutableListOf<String>()
            var start = 0
            var i = 0
            while (i < line.length) {
                val ch = line[i]
                var next = i + 1
                if (ch == ',' || ch == ';') {
                    while (next < line.length && line[next].isWhitespace()) next++
                } else if (!ch.isDigit()) {
                    i = next
                    continue
                }
                if (next < line.length && startsWithKeyword(line.substring(next))) {
                    pieces.add(line.substring(start, next))
                    start = next
                }
                i = next
            }
            pieces.add(line.substring(start))
            return pieces
        }

        private fun carriesText(action: Action): Boolean = when (action) {
            is Action.Type, is Action.Say, is Action.Open, is Action.Confirm, is Action.Done,
            is Action.Plan, is Action.Verify, is Action.ListDir, is Action.InspectFile,
            is Action.MakeDir, is Action.MoveFile, is Action.RenameFile, is Action.OrganizeDir,
            is Action.Shell,
            -> true
            else -> false
        }

        private fun startsWithKeyword(text: String): Boolean {
            val word = text.takeWhile { it.isLetter() }.lowercase()
            return word in keywords
        }
    }
}
