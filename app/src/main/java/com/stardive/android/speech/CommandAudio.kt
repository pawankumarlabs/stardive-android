package com.stardive.android.speech

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.sqrt

/**
 * VAD + WAV encoder for non-live OpenRouter STT models.
 * At 16 kHz mono 16-bit PCM, each 20 ms frame is 640 bytes (320 samples).
 */
class CommandAudio {
    class TooLongException : Exception("No pause detected for 30 seconds. Try a shorter command in a quieter place.")

    private var pending = ByteArray(0)
    private var samples = ByteArrayOutputStream()
    private var voicedFrames = 0
    private var quietFrames = 0
    private var noiseFloor = 60.0

    fun append(chunk: ByteArray): List<ByteArray> {
        val clips = mutableListOf<ByteArray>()
        pending += chunk
        var offset = 0
        while (pending.size - offset >= FRAME_SIZE) {
            val energy = frameRms(pending, offset)
            samples.write(pending, offset, FRAME_SIZE)
            offset += FRAME_SIZE

            if (energy > max(160.0, noiseFloor * 3.0)) {
                voicedFrames++
                quietFrames = 0
            } else if (voicedFrames == 0) {
                noiseFloor += (energy - noiseFloor) * 0.05
                val arr = samples.toByteArray()
                val keepBytes = FRAME_SIZE * 10 // 200 ms leading audio
                if (arr.size > keepBytes) {
                    samples = ByteArrayOutputStream()
                    samples.write(arr, arr.size - keepBytes, keepBytes)
                }
            } else {
                quietFrames++
                if (quietFrames == 25) { // 500 ms silence
                    if (voicedFrames >= 5) {
                        clips.add(wrapWav(samples.toByteArray()))
                    }
                    samples = ByteArrayOutputStream()
                    voicedFrames = 0
                    quietFrames = 0
                }
            }
            if (samples.size() > 30 * 32_000) {
                throw TooLongException()
            }
        }
        if (offset > 0) {
            pending = pending.copyOfRange(offset, pending.size)
        }
        return clips
    }

    private fun frameRms(bytes: ByteArray, offset: Int): Double {
        var total = 0.0
        var i = 0
        while (i < FRAME_SIZE) {
            val lo = bytes[offset + i].toInt() and 0xFF
            val hi = bytes[offset + i + 1].toInt()
            val sample = ((hi shl 8) or lo).toShort().toDouble()
            total += sample * sample
            i += 2
        }
        return sqrt(total / 320.0)
    }

    companion object {
        const val FRAME_SIZE = 640

        fun wrapWav(pcm16: ByteArray, sampleRate: Int = 16_000): ByteArray {
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            header.put("RIFF".toByteArray(Charsets.US_ASCII))
            header.putInt(36 + pcm16.size)
            header.put("WAVEfmt ".toByteArray(Charsets.US_ASCII))
            header.putInt(16)
            header.putShort(1) // PCM
            header.putShort(1) // mono
            header.putInt(sampleRate)
            header.putInt(sampleRate * 2)
            header.putShort(2) // block align
            header.putShort(16) // bits per sample
            header.put("data".toByteArray(Charsets.US_ASCII))
            header.putInt(pcm16.size)
            return header.array() + pcm16
        }
    }
}
