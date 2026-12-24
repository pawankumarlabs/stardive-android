package com.stardive.android.actionmodels

import java.io.ByteArrayOutputStream

/**
 * Splits a server-sent-events byte stream into `data:` payloads.
 * Decodes UTF-8 only once a line is complete so multi-byte characters split across reads stay intact.
 */
class ServerSentEventDecoder {
    private val line = ByteArrayOutputStream(256)
    private var afterCarriageReturn = false

    fun push(byte: Int): String? {
        val b = byte and 0xFF
        val wasAfterCr = afterCarriageReturn
        afterCarriageReturn = b == 0x0D
        return when {
            b == 0x0A && wasAfterCr -> null
            b == 0x0A || b == 0x0D -> endLine()
            else -> {
                line.write(b)
                null
            }
        }
    }

    private fun endLine(): String? {
        val bytes = line.toByteArray()
        line.reset()
        if (bytes.size < DATA_PREFIX.size) return null
        for (i in DATA_PREFIX.indices) {
            if (bytes[i] != DATA_PREFIX[i]) return null
        }
        var start = DATA_PREFIX.size
        if (start < bytes.size && bytes[start] == 0x20.toByte()) start++
        return String(bytes, start, bytes.size - start, Charsets.UTF_8)
    }

    companion object {
        private val DATA_PREFIX = "data:".toByteArray(Charsets.UTF_8)
    }
}
