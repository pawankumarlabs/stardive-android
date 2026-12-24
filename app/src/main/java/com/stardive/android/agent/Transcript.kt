package com.stardive.android.agent

object Transcript {
    fun words(text: String): List<String> =
        text.lowercase()
            .replace("'", "")
            .replace("\u2019", "")
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.isNotEmpty() }

    fun sameWords(one: String, other: String): Boolean = words(one) == words(other)

    fun extends(later: String, earlier: String): Boolean {
        val e = words(earlier)
        val l = words(later)
        val cutOff = e.lastOrNull() ?: return true
        if (l.size < e.size || !l[e.size - 1].startsWith(cutOff)) return false
        return l.subList(0, e.size - 1) == e.subList(0, e.size - 1)
    }

    fun endsInside(transcript: String, name: String): Boolean {
        val last = words(transcript).lastOrNull() ?: return false
        return words(name).any { it.startsWith(last) || last.startsWith(it) }
    }
}
