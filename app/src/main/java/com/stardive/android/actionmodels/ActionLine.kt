package com.stardive.android.actionmodels

import com.stardive.android.protocol.Action
import com.stardive.android.protocol.SwipeDirection
import kotlin.math.abs
import kotlin.math.round

/**
 * Reads and writes one action in the line format documented on [Action].
 * Tolerant of case, leading bullets/numbering, Markdown backticks/asterisks,
 * trailing punctuation, `tap #12`, `tap(12)`, `tap_xy(376, 870)`, `type: ...`,
 * straight/typographic quotes, and backslash escapes.
 */
object ActionLine {
    private val doubleQuotes = setOf('"', '\u201C', '\u201D', '\u201E')
    private val singleQuotes = setOf('\'', '\u2018', '\u2019')
    private val bulletRegex = Regex("""^(?:[-*•‣◦·–—>]+|(?:step\s*)?\(?\d{1,3}\s*[.):]\)?)\s*""", RegexOption.IGNORE_CASE)
    private val elementRegex = Regex("""^[#\[<]?\s*(\d+)\s*[\]>]?(.*)$""")
    private val pointRegex = Regex(
        """^\[?\s*(?:x\s*[:=]\s*)?(-?\d+(?:\.\d+)?)\s*(?:,\s*|\s+)(?:y\s*[:=]\s*)?(-?\d+(?:\.\d+)?)\s*[\])]?(.*)$""",
        RegexOption.IGNORE_CASE
    )
    private val secondsRegex = Regex("""^(\d+(?:\.\d+)?)\s*(?:seconds|second|secs|sec|s)?(.*)$""", RegexOption.IGNORE_CASE)

    fun parse(line: String): Action? {
        var text = stripDecorations(line)
        val keyword = text.takeWhile { it.code < 128 && (it.isLetter() || it == '_' || it == '-') }
        text = text.drop(keyword.length)
        if (keyword.isEmpty() || !startsWithSeparator(text)) return null
        var argument = text.dropWhile { it.isWhitespace() }
        if (argument.startsWith(':')) {
            argument = argument.drop(1).dropWhile { it.isWhitespace() }
        }
        argument = unwrapParentheses(argument)

        return when (keyword.lowercase()) {
            "tap" -> parseTap(argument)
            "tap_xy", "tap-xy", "tapxy" -> parsePoint(argument)?.let { Action.TapPoint(it.first, it.second) }
            "type" -> parseQuoted(argument)?.let { Action.Type(it) }
            "enter" -> if (isNote(argument)) Action.Enter else null
            "home" -> if (isNote(argument)) Action.Home else null
            "back" -> if (isNote(argument)) Action.Back else null
            "swipe" -> parseSwipe(argument)
            "open" -> parseTextArgument(argument)?.takeIf { it.isNotEmpty() }?.let { Action.Open(it) }
            "volume", "vol" -> parseToken(argument)?.let { Action.Volume(it) }
            "brightness" -> parseToken(argument)?.let { Action.Brightness(it) }
            "torch", "flashlight" -> parseBoolState(argument)?.let { Action.Torch(it) }
            "media" -> parseToken(argument)?.let { Action.Media(it) }
            "quick_settings", "quick-settings", "quicksettings" -> if (isNote(argument)) Action.QuickSettings else null
            "notifications", "notification_shade" -> if (isNote(argument)) Action.Notifications else null
            "recents", "recent_apps" -> if (isNote(argument)) Action.Recents else null
            "split_screen", "split-screen" -> if (isNote(argument)) Action.SplitScreen else null
            "screenshot" -> if (isNote(argument)) Action.Screenshot else null
            "lock_screen", "lock-screen", "lockscreen" -> if (isNote(argument)) Action.LockScreen else null
            "show_numbers", "show-numbers" -> if (isNote(argument)) Action.ShowNumbers else null
            "hide_numbers", "hide-numbers" -> if (isNote(argument)) Action.HideNumbers else null
            "dial" -> parseTextArgument(argument)?.takeIf { it.any(Char::isDigit) }?.let { Action.Dial(it) }
            "url" -> parseTextArgument(argument)?.takeIf { it.isNotEmpty() }?.let { Action.OpenUrl(it) }
            "timer" -> parseToken(argument)?.toIntOrNull()?.takeIf { it > 0 }?.let { Action.SetTimer(it) }
            "panel" -> parseToken(argument)?.let { Action.SystemPanel(it) }
            "plan" -> parseTextArgument(argument)?.takeIf { it.isNotEmpty() }?.let { raw ->
                val steps = raw.split('|', ';').map { it.trim() }.filter { it.isNotEmpty() }.take(8)
                if (steps.isNotEmpty()) Action.Plan(steps) else null
            }
            "verify" -> parseTextArgument(argument)?.takeIf { it.isNotEmpty() }?.let { Action.Verify(it) }
            "list_dir", "listdir", "ls" -> parseTextArgument(argument)?.let { Action.ListDir(it.ifEmpty { "downloads" }) }
            "inspect_file", "inspect" -> parseTextArgument(argument)?.takeIf { it.isNotEmpty() }?.let { Action.InspectFile(it) }
            "mkdir", "make_dir" -> parseTextArgument(argument)?.takeIf { it.isNotEmpty() }?.let { Action.MakeDir(it) }
            "move_file", "mv" -> parseTwoArgs(argument)?.let { Action.MoveFile(it.first, it.second) }
            "rename_file", "rename" -> parseTwoArgs(argument)?.let { Action.RenameFile(it.first, it.second) }
            "organize_dir", "organize" -> parseTextArgument(argument)?.let { Action.OrganizeDir(it.ifEmpty { "downloads" }) }
            "rollback", "undo" -> if (isNote(argument)) Action.Rollback else null
            "shell", "sh" -> parseTextArgument(argument)?.takeIf { it.isNotEmpty() }?.let { Action.Shell(it) }
            "wait" -> parseWait(argument)
            "confirm" -> parseTextArgument(argument)?.let { Action.Confirm(it) }
            "say" -> parseTextArgument(argument)?.takeIf { it.isNotEmpty() }?.let { Action.Say(it) }
            "done" -> parseTextArgument(argument)?.let { Action.Done(it) }
            else -> null
        }
    }

    fun format(action: Action): String = when (action) {
        is Action.Tap -> "tap ${action.element}"
        is Action.TapPoint -> "tap_xy ${formatNumber(action.x)} ${formatNumber(action.y)}"
        is Action.Type -> "type ${quote(action.text)}"
        is Action.Enter -> "enter"
        is Action.Swipe -> "swipe ${action.direction.wireName}"
        is Action.Home -> "home"
        is Action.Back -> "back"
        is Action.Open -> "open ${quote(action.app)}"
        is Action.Volume -> "volume ${action.mode}"
        is Action.Brightness -> "brightness ${action.mode}"
        is Action.Torch -> "torch ${if (action.on) "on" else "off"}"
        is Action.Media -> "media ${action.command}"
        is Action.QuickSettings -> "quick_settings"
        is Action.Notifications -> "notifications"
        is Action.Recents -> "recents"
        is Action.SplitScreen -> "split_screen"
        is Action.Screenshot -> "screenshot"
        is Action.LockScreen -> "lock_screen"
        is Action.ShowNumbers -> "show_numbers"
        is Action.HideNumbers -> "hide_numbers"
        is Action.SetAlarm -> "alarm ${String.format(java.util.Locale.US, "%02d:%02d", action.hour, action.minute)}"
        is Action.SetTimer -> "timer ${action.seconds}"
        is Action.Dial -> "dial ${quote(action.number)}"
        is Action.OpenUrl -> "url ${quote(action.url)}"
        is Action.SearchInApp -> "search ${quote(action.app)} ${quote(action.query)}"
        is Action.SystemPanel -> "panel ${action.panel}"
        is Action.Plan -> "plan ${quote(action.steps.joinToString(" | "))}"
        is Action.Verify -> "verify ${quote(action.check)}"
        is Action.ListDir -> "list_dir ${quote(action.path)}"
        is Action.InspectFile -> "inspect_file ${quote(action.path)}"
        is Action.MakeDir -> "mkdir ${quote(action.path)}"
        is Action.MoveFile -> "move_file ${quote(action.from)} ${quote(action.to)}"
        is Action.RenameFile -> "rename_file ${quote(action.path)} ${quote(action.newName)}"
        is Action.OrganizeDir -> "organize_dir ${quote(action.path)}"
        is Action.Rollback -> "rollback"
        is Action.Shell -> "shell ${quote(action.command)}"
        is Action.Wait -> "wait ${formatNumber(action.seconds)}"
        is Action.Confirm -> "confirm ${quote(action.what)}"
        is Action.Say -> "say ${quote(action.text)}"
        is Action.Done -> if (action.summary.isEmpty()) "done" else "done ${quote(action.summary)}"
    }

    private fun parseTwoArgs(argument: String): Pair<String, String>? {
        val trimmed = argument.trim()
        if (trimmed.isEmpty()) return null
        val first: String
        val rest: String
        if (isQuote(trimmed[0])) {
            val opener = trimmed[0]
            val closers = if (opener in doubleQuotes) doubleQuotes else singleQuotes
            var closeIdx = -1
            var escaped = false
            for (i in 1 until trimmed.length) {
                val ch = trimmed[i]
                if (escaped) {
                    escaped = false
                    continue
                }
                if (ch == '\\') escaped = true
                else if (ch in closers) {
                    closeIdx = i
                    break
                }
            }
            if (closeIdx <= 1) return null
            first = unescape(trimmed.substring(1, closeIdx))
            rest = trimmed.substring(closeIdx + 1).trim()
        } else {
            val spaceIdx = trimmed.indexOfFirst { it.isWhitespace() }
            if (spaceIdx <= 0) return null
            first = trimmed.substring(0, spaceIdx)
            rest = trimmed.substring(spaceIdx + 1).trim()
        }
        val second = parseTextArgument(rest)?.trim().orEmpty()
        if (first.isEmpty() || second.isEmpty()) return null
        return Pair(first, second)
    }

    private fun parseToken(argument: String): String? {
        val raw = parseTextArgument(argument)?.trim()?.lowercase() ?: return null
        val token = raw.takeWhile { it.isLetterOrDigit() || it == '_' || it == '-' || it == '%' || it == '+' }.removeSuffix("%")
        return token.ifEmpty { null }
    }

    private fun parseBoolState(argument: String): Boolean? = when (parseToken(argument)) {
        "on", "enable", "true", "1" -> true
        "off", "disable", "false", "0" -> false
        else -> null
    }

    private fun parseTap(argument: String): Action? {
        parsePoint(argument)?.let { return Action.TapPoint(it.first, it.second) }
        val match = elementRegex.matchEntire(argument) ?: return null
        if (!isNote(match.groupValues[2])) return null
        val element = match.groupValues[1].toIntOrNull() ?: return null
        return if (element >= 1) Action.Tap(element) else null
    }

    private fun parsePoint(argument: String): Pair<Double, Double>? {
        val match = pointRegex.matchEntire(argument) ?: return null
        if (!isNote(match.groupValues[3])) return null
        val x = match.groupValues[1].toDoubleOrNull() ?: return null
        val y = match.groupValues[2].toDoubleOrNull() ?: return null
        return Pair(x, y)
    }

    private fun parseSwipe(argument: String): Action? {
        val trimmed = argument.dropWhile { isQuote(it) }
        val word = trimmed.takeWhile { it.isLetter() }
        val direction = SwipeDirection.fromWire(word) ?: return null
        val rest = trimmed.drop(word.length).dropWhile { isQuote(it) }
        return if (isNote(rest)) Action.Swipe(direction) else null
    }

    private fun parseWait(argument: String): Action? {
        if (isNote(argument)) return Action.Wait(1.0)
        val match = secondsRegex.matchEntire(argument) ?: return null
        if (!isNote(match.groupValues[2])) return null
        val seconds = match.groupValues[1].toDoubleOrNull() ?: return null
        return Action.Wait(seconds)
    }

    private fun parseTextArgument(argument: String): String? {
        if (argument.isNotEmpty() && isQuote(argument[0])) return parseQuoted(argument)
        return argument.trimEnd { it.isWhitespace() || it in ".,;:!" }
    }

    private fun parseQuoted(argument: String): String? {
        val opening = argument.firstOrNull() ?: return null
        if (!isQuote(opening)) return null
        val closers = if (opening in doubleQuotes) doubleQuotes else singleQuotes
        val body = argument.drop(1)
        var end = body.length
        var escaped = false
        for (i in body.indices) {
            val ch = body[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (ch == '\\') {
                escaped = true
            } else if (ch in closers) {
                end = i
            }
        }
        if (end == body.length) {
            val lastNonWs = body.indexOfLast { !it.isWhitespace() }
            end = if (lastNonWs >= 0) lastNonWs + 1 else body.length
        }
        return unescape(body.substring(0, end))
    }

    private fun unescape(text: String): String {
        val sb = StringBuilder(text.length)
        var escaped = false
        for (ch in text) {
            if (!escaped) {
                if (ch == '\\') escaped = true else sb.append(ch)
                continue
            }
            escaped = false
            when {
                ch == 'n' -> sb.append('\n')
                ch == '\\' -> sb.append('\\')
                isQuote(ch) -> sb.append(ch)
                else -> sb.append('\\').append(ch)
            }
        }
        if (escaped) sb.append('\\')
        return sb.toString()
    }

    private fun isQuote(ch: Char): Boolean = ch in doubleQuotes || ch in singleQuotes

    private fun stripDecorations(line: String): String {
        var text = line.trim()
        while (true) {
            val before = text.length
            val bullet = bulletRegex.find(text)
            if (bullet != null && bullet.range.first == 0) {
                text = text.substring(bullet.range.last + 1)
            }
            text = text.trimStart { it == '`' || it == '*' || it.isWhitespace() }
            text = text.trimEnd { it == '`' || it == '*' || it.isWhitespace() }
            if (text.length == before) return text
        }
    }

    private fun startsWithSeparator(text: String): Boolean {
        val first = text.firstOrNull() ?: return true
        return !(first.isLetter() || first.isDigit() || first == '_')
    }

    private fun unwrapParentheses(argument: String): String {
        if (!argument.startsWith('(')) return argument
        val close = argument.lastIndexOf(')')
        if (close <= 0) return argument
        return argument.substring(1, close).trim()
    }

    private fun isNote(rest: String): Boolean {
        val first = rest.firstOrNull { !it.isWhitespace() } ?: return true
        return !(first.isLetter() || first.isDigit())
    }

    private fun formatNumber(value: Double): String {
        return if (value == round(value) && abs(value) < 1e15) {
            value.toLong().toString()
        } else {
            value.toString()
        }
    }

    private fun quote(text: String): String {
        val sb = StringBuilder(text.length + 2)
        sb.append('"')
        for (ch in text) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                else -> sb.append(ch)
            }
        }
        sb.append('"')
        return sb.toString()
    }
}
