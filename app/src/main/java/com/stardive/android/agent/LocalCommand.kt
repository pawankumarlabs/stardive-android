package com.stardive.android.agent

/**
 * An utterance the loop acts on immediately (<30ms, zero LLM) without calling the action model.
 * Covers English & Hinglish navigation, direct app launches, compound app search collapse,
 * direct domains, Show Numbers, split screen, alarms, timers, safe dial, trailing `likho` typing,
 * volume, brightness, flashlight, Quick Settings, notifications, media controls, and Settings Panels.
 *
 * Also supplies [isCorrectionCue] and [shouldStartEarly] so the AgentLoop never bleeds a
 * previous finished task into a brand-new command.
 */
sealed class LocalCommand {
    data object Stop : LocalCommand()
    data object Home : LocalCommand()
    data object Back : LocalCommand()
    data object ScrollDown : LocalCommand()
    data object ScrollUp : LocalCommand()
    data object SwipeLeft : LocalCommand()
    data object SwipeRight : LocalCommand()
    data class OpenApp(val appName: String) : LocalCommand()
    data class Volume(val mode: String) : LocalCommand()
    data class Brightness(val mode: String) : LocalCommand()
    data class Torch(val on: Boolean) : LocalCommand()
    data class Media(val command: String) : LocalCommand()
    data object QuickSettings : LocalCommand()
    data object Notifications : LocalCommand()
    data object Recents : LocalCommand()
    data object SplitScreen : LocalCommand()
    data object Screenshot : LocalCommand()
    data object LockScreen : LocalCommand()
    data object ShowNumbers : LocalCommand()
    data object HideNumbers : LocalCommand()
    data class TapNumber(val number: Int) : LocalCommand()
    data class TypeText(val text: String) : LocalCommand()
    data class SetAlarm(val hour: Int, val minute: Int, val label: String = "") : LocalCommand()
    data class SetTimer(val seconds: Int, val label: String = "") : LocalCommand()
    data class Dial(val number: String) : LocalCommand()
    data class OpenUrl(val url: String) : LocalCommand()
    data class SearchInApp(val app: String, val query: String) : LocalCommand()
    data class SystemPanel(val panel: String) : LocalCommand()

    companion object {
        private val filler = setOf(
            "please", "plz", "ok", "okay", "now", "just", "um", "uh", "bhai", "yaar", "zara",
            "thoda", "ek", "baar", "mera", "meri", "mere", "hey", "stardive", "hi", "hello", "ab",
        )

        private val openPrefixes = listOf("open ", "opne ", "launch ", "start ", "run ", "kholo ", "khol ", "kholna ", "dikhao ")
        private val openSuffixes = listOf(
            " open karo", " open kar do", " open kardo", " open kar", " open kr", " open krdo", " open",
            " kholo", " khol do", " kholdo", " khol de", " kholiye", " kholna", " khol",
            " launch karo", " start karo", " chalu karo", " chalu kar", " chalao", " chala do", " on karo",
        )
        private val compoundSeparators = listOf(
            " and then ", " then ", " and ", " aur phir ", " aur fir ", " phir ", " fir ", " aur ",
        )
        private val correctionCues = listOf(
            "no ", "no", "nahi ", "nahi", "nahin ", "nahin", "wait ", "wait", "instead",
            "try again", "phir se", "fir se", "dobara", "not that", "wo nahi", "woh nahi",
            "wrong", "galat", "actually ", "sorry ", "change to", "uski jagah", "i meant",
            "mera matlab", "dusra", "doosra", "other one", "that one", "retry", "again",
        )
        private val earlyActionVerbs = setOf(
            "open", "launch", "start", "search", "find", "tap", "click", "press",
            "scroll", "swipe", "type", "write", "send", "play", "call", "message",
            "go", "turn", "set", "show", "tell", "what", "how", "who", "check",
            "create", "make", "take", "volume", "brightness", "torch", "flashlight",
            "wifi", "bluetooth", "mute", "unmute", "pause", "next", "previous",
        )

        private val searchableApps = setOf(
            "youtube", "yt", "maps", "google maps", "google", "chrome", "play store",
            "playstore", "spotify", "amazon", "flipkart",
        )

        private val volumePercentRegex = Regex("""^(?:set |make )?(?:the )?(?:volume|vol|sound|awaz|awaaz|aawaz)(?: ko| level| to)? (\d{1,3})(?: percent| pct)?(?: kar(?:o| do|do)| kr)?$""")
        private val brightnessPercentRegex = Regex("""^(?:set |make )?(?:the )?(?:brightness|light)(?: ko| level| to)? (\d{1,3})(?: percent| pct)?(?: kar(?:o| do|do)| kr)?$""")
        private val tapNumberRegex = Regex("""^(?:(?:tap|click|press|hit|number|num|no) (\d{1,2})|(\d{1,2}) (?:dabao|tap karo|click karo|press karo|daba do))$""")
        private val domainRegex = Regex("""^(?:(?:open|launch|go to|visit) )?([a-z0-9-]+\.(?:com|in|org|net|io|dev|co|ai|gov|edu)(?:/\S*)?)(?: open karo| kholo| khol)?$""")
        private val alarmRegex = Regex("""^(?:set (?:an )?alarm(?: for| at)? )?(\d{1,2})(?:[:\s](\d{2}))?\s*(am|pm)?(?: ka)?(?: alarm(?: lagao| set karo| laga do)?)?$""")
        private val timerRegex = Regex("""^(?:set (?:a )?timer(?: for)? )?(\d{1,3})\s*(second|seconds|sec|secs|minute|minutes|min|mins|hour|hours|hr|hrs)(?: ka)?(?: timer(?: lagao| set karo| laga do)?)?$""")
        private val dialRegex = Regex("""^(?:dial|call) (\+?[\d\s-]{3,16})$""")
        private val correctionOpenRegex = Regex("""^[a-z0-9\s]{2,20} (?:nahi|nahin|not) ([a-z0-9\s]{2,24}?)(?: open karo| kholo| open| launch karo)?$""")
        private val searchOnAppRegex = Regex("""^(?:search|find|dhundo|khojo) (?:for )?(.+?) (?:on|in|pe|par|mein|me) (youtube|yt|maps|google maps|google|chrome|play store|playstore|spotify|amazon|flipkart)$""")
        private val appPeSearchRegex = Regex("""^(youtube|yt|maps|google maps|google|chrome|play store|playstore|spotify|amazon|flipkart) (?:pe|par|mein|me|on|in) (.+?) (?:search karo|search|dhundo|khojo|find)$""")
        private val compoundSearchRegex = Regex("""^(?:open |launch )?(youtube|yt|maps|google maps|google|chrome|play store|playstore|spotify|amazon|flipkart)(?: kholo| open karo| open)? (?:and|aur|then|phir|fir) (?:search|find|dhundo|khojo) (?:for )?(.+)$""")
        private val compoundSearchTrailingRegex = Regex("""^(?:open |launch )?(youtube|yt|maps|google maps|google|chrome|play store|playstore|spotify|amazon|flipkart)(?: kholo| open karo| open)? (?:and|aur|then|phir|fir) (.+?) (?:search karo|search|dhundo|khojo)$""")
        private val negationRegex = Regex("""\b(?:mat|dont|do not|never|nako)\b""")

        fun fromUtterance(utterance: String): LocalCommand? {
            val rawLower = utterance.trim().lowercase().replace("\u2019", "'")
            if (rawLower.isEmpty()) return null

            // 1. Handle trailing "likho" / "type karo" using raw text (preserves punctuation/words)
            parseTrailingType(rawLower)?.let { return it }

            // 2. Handle explicit colon/dot patterns BEFORE punctuation stripping (alarm 7:30, domain github.com)
            val rawClean = rawLower.trim().trimEnd('!', '?', '.', ',')
            parseDomain(rawClean)?.let { return it }
            parseAlarm(rawClean)?.let { return it }
            parseTimer(rawClean)?.let { return it }
            parseDial(rawClean)?.let { return it }

            val norm = normalised(utterance)
            if (norm.isEmpty()) return null

            // 3. Respect explicit negations ("torch mat jalao", "don't open chrome") except Stop
            if (negationRegex.containsMatchIn(rawLower) && !norm.startsWith("stop") && norm != "mat karo") {
                return null
            }

            // 4. Correction shortcut: "chrome nahi youtube kholo" -> opens youtube immediately
            correctionOpenRegex.matchEntire(norm)?.let { m ->
                val target = cleanAppName(m.groupValues[1])
                if (target.isNotEmpty() && isValidAppCandidate(target, blockedOpenTargets)) {
                    return OpenApp(target)
                }
            }

            // 5. Compound search collapse: "YouTube kholo aur lo-fi search karo"
            parseCompoundSearch(norm)?.let { return it }

            // 6. Tap by number when Show Numbers badges are active
            tapNumberRegex.matchEntire(norm)?.let { m ->
                val numStr = m.groupValues[1].ifEmpty { m.groupValues[2] }
                val num = numStr.toIntOrNull()
                if (num != null && num in 1..48) return TapNumber(num)
            }

            return parseSystemControl(norm) ?: when (norm) {
                "stop", "stop it", "cancel", "cancel it", "cancel that", "never mind", "nevermind",
                "ruko", "ruk jao", "band karo", "band kr", "chhod do", "rehne do", "mat karo",
                -> Stop

                "home", "go home", "home screen", "go to home", "home pe jao", "home jao", "main screen",
                -> Home

                "back", "go back", "peeche", "piche", "peeche jao", "piche jao", "wapas", "wapas jao",
                "back jao", "back karo", "back kar do", "back kardo", "back kar", "back kr", "back krdo",
                "back kar de", "peeche kar do", "piche kar do", "wapas kar do", "pack kar do", "pack karo",
                -> Back

                "scroll down", "page down", "down scroll", "neeche scroll", "niche scroll",
                "neeche jao", "niche jao", "neeche karo", "niche karo", "scroll niche", "scroll neeche",
                "scroll karo", "scroll kar do", "scroll kardo", "scroll karo sa app ko", "scroll karo app ko",
                "scroll sa", "thoda scroll", "thoda scroll karo", "sa scroll karo", "app scroll karo",
                "aur", "aur neeche", "aur niche", "thoda aur", "thoda neeche", "thoda niche",
                "aadha page neeche", "zyada neeche", "zyada niche",
                -> ScrollDown

                "scroll up", "page up", "up scroll", "upar scroll", "upar jao", "upar karo", "scroll upar",
                "thoda upar", "aur upar", "aadha page upar", "zyada upar", "upar scroll karo", "upar scroll kar",
                -> ScrollUp

                "swipe left", "left swipe", "go left", "left jao", "baye jao",
                -> SwipeLeft

                "swipe right", "right swipe", "go right", "right jao", "daye jao",
                -> SwipeRight

                "show numbers", "numbers dikhao", "number dikhao", "show number", "numbers on",
                -> ShowNumbers

                "hide numbers", "numbers hatao", "number hatao", "hide number", "numbers off", "numbers band karo",
                -> HideNumbers

                "split screen", "split screen karo", "open split screen", "split view",
                -> SplitScreen

                else -> parseDirectOpen(norm)
            }
        }

        private fun parseTrailingType(rawLower: String): TypeText? {
            val suffixes = listOf(" likho", " likh do", " likhdo", " type karo", " type kar do")
            for (suffix in suffixes) {
                if (rawLower.endsWith(suffix)) {
                    val content = rawLower.removeSuffix(suffix).trim().trim('"', '\'')
                    if (content.isNotEmpty() && content.length <= 160) {
                        return TypeText(content)
                    }
                }
            }
            return null
        }

        private fun parseDomain(rawClean: String): OpenUrl? {
            val m = domainRegex.matchEntire(rawClean) ?: return null
            val domain = m.groupValues[1].trim()
            return if (domain.contains('.')) OpenUrl(domain) else null
        }

        private fun parseAlarm(rawClean: String): SetAlarm? {
            if (!rawClean.contains("alarm")) return null
            val m = alarmRegex.matchEntire(rawClean) ?: return null
            var hour = m.groupValues[1].toIntOrNull() ?: return null
            val minute = m.groupValues[2].toIntOrNull() ?: 0
            val ampm = m.groupValues[3]
            if (ampm == "pm" && hour in 1..11) hour += 12
            if (ampm == "am" && hour == 12) hour = 0
            if (hour !in 0..23 || minute !in 0..59) return null
            return SetAlarm(hour, minute)
        }

        private fun parseTimer(rawClean: String): SetTimer? {
            if (!rawClean.contains("timer")) return null
            val m = timerRegex.matchEntire(rawClean) ?: return null
            val value = m.groupValues[1].toIntOrNull() ?: return null
            val unit = m.groupValues[2]
            val seconds = when {
                unit.startsWith("sec") -> value
                unit.startsWith("min") -> value * 60
                unit.startsWith("h") -> value * 3600
                else -> return null
            }
            return if (seconds > 0) SetTimer(seconds) else null
        }

        private fun parseDial(rawClean: String): Dial? {
            val m = dialRegex.matchEntire(rawClean) ?: return null
            val digits = m.groupValues[1].filter { it.isDigit() || it == '+' }
            return if (digits.count(Char::isDigit) >= 3) Dial(digits) else null
        }

        private fun parseCompoundSearch(norm: String): SearchInApp? {
            compoundSearchTrailingRegex.matchEntire(norm)?.let { m ->
                val app = m.groupValues[1].trim()
                val query = m.groupValues[2].trim()
                if (app in searchableApps && query.isNotEmpty()) return SearchInApp(app, query)
            }
            compoundSearchRegex.matchEntire(norm)?.let { m ->
                val app = m.groupValues[1].trim()
                val query = m.groupValues[2].trim()
                if (app in searchableApps && query.isNotEmpty()) return SearchInApp(app, query)
            }
            searchOnAppRegex.matchEntire(norm)?.let { m ->
                val query = m.groupValues[1].trim()
                val app = m.groupValues[2].trim()
                if (app in searchableApps && query.isNotEmpty()) return SearchInApp(app, query)
            }
            appPeSearchRegex.matchEntire(norm)?.let { m ->
                val app = m.groupValues[1].trim()
                val query = m.groupValues[2].trim()
                if (app in searchableApps && query.isNotEmpty()) return SearchInApp(app, query)
            }
            return null
        }

        private fun parseSystemControl(norm: String): LocalCommand? {
            volumePercentRegex.matchEntire(norm)?.let { m ->
                val pct = m.groupValues[1].toIntOrNull()?.coerceIn(0, 100)
                if (pct != null) return Volume(if (pct == 0) "mute" else pct.toString())
            }
            brightnessPercentRegex.matchEntire(norm)?.let { m ->
                val pct = m.groupValues[1].toIntOrNull()?.coerceIn(5, 100)
                if (pct != null) return Brightness(pct.toString())
            }

            return when (norm) {
                "volume up", "increase volume", "turn up volume", "turn up the volume", "louder",
                "volume high", "volume plus", "volume badhao", "volume badao", "volume tez",
                "volume tez karo", "volume badha do", "volume upar karo", "awaz badhao", "awaaz badhao",
                "aawaz badhao", "awaz badao", "awaz tez karo", "sound up", "sound badhao", "sound increase",
                "volume increase", "volume increase karo", "raise volume",
                -> Volume("up")

                "volume down", "decrease volume", "turn down volume", "turn down the volume", "lower volume",
                "quieter", "volume low", "volume less", "volume minus", "volume kam", "volume kam karo",
                "volume kam kr", "volume kam kardo", "volume kam kar do", "volume dheere", "volume dheere karo",
                "volume slow karo", "volume decrease", "volume decrease karo", "awaz kam", "awaz kam karo",
                "awaaz kam karo", "aawaz kam karo", "awaz kam kar do", "awaz dheere karo", "sound down",
                "sound kam", "sound kam karo", "sound decrease", "dheere karo", "kam volume",
                -> Volume("down")

                "volume max", "max volume", "full volume", "volume full", "volume hundred", "volume 100",
                "full awaz", "awaz full", "awaz full karo", "volume full karo", "sound full",
                -> Volume("max")

                "mute", "mute phone", "mute volume", "volume mute", "mute karo", "mute kar",
                "silent", "silent mode", "volume zero", "volume 0", "sound off", "awaz band",
                "awaz band karo", "awaaz band karo", "aawaz band karo", "volume off", "volume band karo",
                -> Volume("mute")

                "unmute", "unmute phone", "unmute volume", "volume unmute", "unmute karo",
                "sound on", "awaz chalu karo", "awaz on karo", "volume on", "volume chalu karo",
                -> Volume("unmute")

                "brightness up", "increase brightness", "brightness badhao", "brightness badao",
                "brightness badha do", "brightness tez karo", "brightness increase", "screen brighter",
                "roshni badhao",
                -> Brightness("up")

                "brightness down", "decrease brightness", "brightness kam", "brightness kam karo",
                "brightness kam kardo", "brightness kam kar do", "brightness decrease", "dim screen",
                "roshni kam karo",
                -> Brightness("down")

                "brightness max", "full brightness", "max brightness", "brightness full", "brightness 100",
                -> Brightness("max")

                "brightness low", "min brightness", "lowest brightness", "dim",
                -> Brightness("low")

                "torch on", "turn on torch", "flashlight on", "turn on flashlight", "flash on",
                "torch jalao", "torch chalu karo", "torch on karo", "light jalao", "flashlight chalu karo",
                "flashlight jalao", "light on",
                -> Torch(true)

                "torch off", "turn off torch", "flashlight off", "turn off flashlight", "flash off",
                "torch band karo", "torch off karo", "torch bujhao", "light band karo", "flashlight band karo",
                "light off",
                -> Torch(false)

                "quick settings", "quick setting", "open quick settings", "open quick setting",
                "quick settings kholo", "quick setting kholo", "control center", "control panel",
                "status bar", "shade", "pull down quick settings",
                -> QuickSettings

                "notifications", "notification", "open notifications", "open notification",
                "notification panel", "notification shade", "notifications kholo", "notification kholo",
                "notification dikhao", "notifications dikhao",
                -> Notifications

                "recents", "recent apps", "open recents", "open recent apps", "recent apps kholo",
                "pichla app", "app switcher", "switch app", "recent",
                -> Recents

                "screenshot", "take screenshot", "take a screenshot", "capture screen",
                "screenshot lo", "screenshot le lo", "screenshot kardo",
                -> Screenshot

                "lock screen", "lock phone", "lock the phone", "screen lock", "phone lock",
                "phone lock karo", "screen lock karo", "lock karo",
                -> LockScreen

                "wifi", "wi fi", "wifi on", "wifi off", "turn on wifi", "turn off wifi",
                "wifi settings", "open wifi", "wifi kholo", "wifi chalu karo", "wifi band karo",
                "wifi panel",
                -> SystemPanel("wifi")

                "internet", "mobile data", "data on", "data off", "turn on data", "turn off data",
                "net on", "net off", "internet on", "internet off", "data chalu karo", "data band karo",
                "net chalu karo", "net band karo", "internet panel",
                -> SystemPanel("internet")

                "volume panel", "sound panel", "volume bar", "volume slider", "volume settings",
                -> SystemPanel("volume")

                "bluetooth", "bluetooth on", "bluetooth off", "turn on bluetooth", "turn off bluetooth",
                "bluetooth chalu karo", "bluetooth band karo", "bluetooth kholo", "bluetooth settings",
                -> SystemPanel("bluetooth")

                "hotspot", "hotspot on", "hotspot off", "hotspot chalu karo", "hotspot band karo",
                -> SystemPanel("hotspot")

                "nfc", "nfc on", "nfc off", "nfc settings",
                -> SystemPanel("nfc")

                "play", "resume", "play music", "resume music", "gaana chalao", "song play",
                "music play", "video chalao", "video play karo",
                -> Media("play")

                "pause", "pause music", "pause video", "video pause karo", "stop music", "stop song",
                "gaana roko", "gaana band karo", "video roko", "music pause",
                -> Media("pause")

                "next song", "next track", "skip song", "skip track", "agla gaana", "next music",
                -> Media("next")

                "previous song", "previous track", "last song", "pichla gaana", "prev song",
                -> Media("prev")

                else -> when {
                    (norm.contains("volume") || norm.contains("awaz") || norm.contains("awaaz") || norm.contains("aawaz") || norm.contains("sound")) &&
                        (norm.contains("kam") || norm.contains("down") || norm.contains("low") || norm.contains("decrease") || norm.contains("dheere") || norm.contains("slow")) ->
                        Volume("down")
                    (norm.contains("volume") || norm.contains("awaz") || norm.contains("awaaz") || norm.contains("aawaz") || norm.contains("sound")) &&
                        (norm.contains("badha") || norm.contains("bada") || norm.contains("up") || norm.contains("increase") || norm.contains("tez") || norm.contains("high") || norm.contains("louder")) ->
                        Volume("up")
                    (norm.contains("brightness") || norm.contains("roshni")) &&
                        (norm.contains("kam") || norm.contains("down") || norm.contains("low") || norm.contains("decrease") || norm.contains("dim")) ->
                        Brightness("down")
                    (norm.contains("brightness") || norm.contains("roshni")) &&
                        (norm.contains("badha") || norm.contains("bada") || norm.contains("up") || norm.contains("increase") || norm.contains("high")) ->
                        Brightness("up")
                    else -> null
                }
            }
        }

        fun isCorrectionCue(utterance: String): Boolean {
            val norm = normalised(utterance)
            if (norm.isEmpty()) return false
            if (fromUtterance(utterance) != null) return false
            if (extractLeadingOpenApp(utterance) != null) return false
            return correctionCues.any { cue ->
                norm == cue || norm.startsWith(cue) || (cue.length >= 5 && norm.contains(cue))
            }
        }

        fun shouldStartEarly(partial: String): Boolean {
            if (fromUtterance(partial) != null) return false
            val norm = normalised(partial)
            val words = norm.split(' ').filter { it.isNotEmpty() }
            if (words.size < 2) return false
            if (words.size >= 4) return true
            return words.first() in earlyActionVerbs
        }

        fun extractLeadingOpenApp(utterance: String): String? {
            val norm = normalised(utterance)
            if (norm.isEmpty()) return null
            for (sep in compoundSeparators) {
                val idx = norm.indexOf(sep)
                if (idx > 0) {
                    val head = norm.substring(0, idx).trim()
                    val tail = norm.substring(idx + sep.length).trim()
                    if (tail.isNotEmpty()) {
                        val open = parseDirectOpen(head)
                        if (open != null) return open.appName
                    }
                }
            }
            return null
        }

        private val blockedOpenTargets = setOf(
            "it", "this", "that", "composer", "post composer", "new post", "the composer",
            "menu", "tab", "chat", "message", "link", "app", "video", "song", "photo",
            "image", "email", "mail", "comment", "reply", "profile", "page", "account",
            "notification", "notifications", "quick settings", "quick setting",
            "wifi", "bluetooth", "recent", "recents",
        )

        private fun parseDirectOpen(norm: String): OpenApp? {
            for (prefix in openPrefixes) {
                if (norm.startsWith(prefix)) {
                    val candidate = cleanAppName(norm.removePrefix(prefix))
                    if (isValidAppCandidate(candidate, blockedOpenTargets)) return OpenApp(candidate)
                }
            }
            for (suffix in openSuffixes) {
                if (norm.endsWith(suffix)) {
                    val candidate = cleanAppName(norm.removeSuffix(suffix))
                    if (isValidAppCandidate(candidate, blockedOpenTargets)) return OpenApp(candidate)
                }
            }
            return null
        }

        private fun cleanAppName(raw: String): String =
            raw.trim()
                .removePrefix("the ")
                .removePrefix("my ")
                .removeSuffix(" app")
                .removeSuffix(" wala")
                .trim()

        private fun isValidAppCandidate(candidate: String, blocked: Set<String>): Boolean {
            if (candidate.isEmpty() || candidate in blocked) return false
            val words = candidate.split(' ').filter { it.isNotEmpty() }
            if (words.size > 3) return false
            if (words.any { it in setOf("and", "then", "aur", "phir", "fir", "to", "for", "with", "in", "on", "ko", "mein", "me", "pe", "ke", "ka", "ki") }) {
                return false
            }
            return true
        }

        fun normalised(utterance: String): String {
            val words = mutableListOf<String>()
            val cleaned = utterance.lowercase()
                .replace("'", "")
                .replace("\u2019", "")
            val tokens = cleaned.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
            for (word in tokens) {
                if (word !in filler && word != words.lastOrNull()) {
                    words.add(word)
                }
            }
            return words.joinToString(" ")
        }
    }
}
