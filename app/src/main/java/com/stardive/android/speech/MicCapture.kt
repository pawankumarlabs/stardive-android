package com.stardive.android.speech

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.math.sqrt

/**
 * Captures 16 kHz mono 16-bit little-endian PCM from the microphone and reports a normalized RMS level (0..1).
 */
class MicCapture(
    private val sampleRate: Int = 16_000,
    private val onAudio: (ByteArray) -> Unit,
    private val onLevel: (Float) -> Unit,
) {
    private val active = AtomicBoolean(false)
    private var recorder: AudioRecord? = null
    private var captureThread: Thread? = null

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (active.getAndSet(true)) return true
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuf <= 0) {
            active.set(false)
            return false
        }
        val bufferSize = maxOf(minBuf * 2, 4096)
        val ar = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize,
            )
        } catch (_: Exception) {
            active.set(false)
            return false
        }
        if (ar.state != AudioRecord.STATE_INITIALIZED) {
            ar.release()
            active.set(false)
            return false
        }
        recorder = ar
        ar.startRecording()
        captureThread = thread(name = "stardive-mic", isDaemon = true) {
            val frame = ByteArray(1280) // 40 ms @ 16kHz PCM16
            while (active.get()) {
                val read = ar.read(frame, 0, frame.size)
                if (read > 0) {
                    val chunk = frame.copyOf(read)
                    onAudio(chunk)
                    onLevel(computeLevel(chunk))
                } else if (read < 0) {
                    break
                }
            }
        }
        return true
    }

    fun stop() {
        if (!active.getAndSet(false)) return
        val ar = recorder
        recorder = null
        runCatching { ar?.stop() }
        runCatching { captureThread?.join(300) }
        captureThread = null
        runCatching { ar?.release() }
        onLevel(0f)
    }

    private fun computeLevel(pcm16: ByteArray): Float {
        if (pcm16.size < 2) return 0f
        var sumSq = 0.0
        val count = pcm16.size / 2
        var i = 0
        while (i + 1 < pcm16.size) {
            val lo = pcm16[i].toInt() and 0xFF
            val hi = pcm16[i + 1].toInt()
            val sample = ((hi shl 8) or lo).toShort() / 32768.0
            sumSq += sample * sample
            i += 2
        }
        val rms = sqrt(sumSq / count)
        // Map roughly -50 dB..0 dB feel to 0..1 smoothly
        return (rms * 5.0).coerceIn(0.0, 1.0).toFloat()
    }
}
