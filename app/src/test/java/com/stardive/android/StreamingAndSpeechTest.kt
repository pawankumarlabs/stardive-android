package com.stardive.android

import com.stardive.android.actionmodels.ChatCompletionsReply
import com.stardive.android.actionmodels.ServerSentEventDecoder
import com.stardive.android.protocol.Action
import com.stardive.android.protocol.SpeechEvent
import com.stardive.android.speech.CommandAudio
import com.stardive.android.speech.SonioxToken
import com.stardive.android.speech.UtteranceAssembler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingAndSpeechTest {
    @Test
    fun sseDecoderHandlesCrLfAndComments() {
        val raw = ": ping\r\ndata: {\"a\":1}\r\n\ndata: [DONE]\n"
        val decoder = ServerSentEventDecoder()
        val payloads = raw.toByteArray(Charsets.UTF_8).toList().mapNotNull { decoder.push(it.toInt()) }
        assertEquals(listOf("{\"a\":1}", "[DONE]"), payloads)
    }

    @Test
    fun chatCompletionsReplyStreamsActionsAndIgnoresReasoning() {
        val reply = ChatCompletionsReply()
        val r1 = reply.receive("""{"choices":[{"delta":{"reasoning":"thinking..."}}]}""", 100.0)
        assertTrue(r1.isEmpty())
        val r2 = reply.receive("""{"choices":[{"delta":{"content":"open \"Maps\"\n"}}]}""", 250.0)
        assertEquals(listOf(Action.Open("Maps")), r2)
        val r3 = reply.receive("""{"choices":[{"delta":{"content":"done \"Opened\""},"finish_reason":"stop"}],"usage":{"prompt_tokens":50,"completion_tokens":8}}""", 400.0)
        assertTrue(r3.isEmpty())
        reply.receive("[DONE]", 410.0)
        val (tail, timing) = reply.finish(410.0)
        assertEquals(listOf(Action.Done("Opened")), tail)
        assertEquals(100.0, timing.firstTokenMs, 0.01)
        assertEquals(250.0, timing.firstActionMs, 0.01)
        assertEquals(50, timing.promptTokens)
        assertEquals(8, timing.completionTokens)
    }

    @Test
    fun utteranceAssemblerHandlesPartialsAndEndpoint() {
        val asm = UtteranceAssembler(fallbackDelayMs = 2000L)
        val e1 = asm.consume(listOf(SonioxToken("open ", isFinal = true), SonioxToken("ma", isFinal = false)), 1000L)
        assertEquals(listOf(SpeechEvent.Partial("open ma")), e1)
        val e2 = asm.consume(listOf(SonioxToken("Maps", isFinal = true), SonioxToken("<end>", isFinal = true)), 1300L)
        assertTrue(e2.contains(SpeechEvent.Utterance("open Maps")))
    }

    @Test
    fun commandAudioProducesValidWavAfterSilence() {
        val vad = CommandAudio()
        val loudFrame = ByteArray(CommandAudio.FRAME_SIZE) { idx -> if (idx % 2 == 0) 0 else 10 }
        val quietFrame = ByteArray(CommandAudio.FRAME_SIZE)
        var clips = emptyList<ByteArray>()
        repeat(10) { vad.append(loudFrame) }
        repeat(26) {
            val out = vad.append(quietFrame)
            if (out.isNotEmpty()) clips = out
        }
        assertEquals(1, clips.size)
        val header = String(clips[0], 0, 4, Charsets.US_ASCII)
        assertEquals("RIFF", header)
    }

    @Test
    fun sonioxStartFrameAlwaysPrecedesBufferedAudio() {
        val startJson = com.stardive.android.speech.SonioxRequest.startJson()
        val pcm1 = byteArrayOf(1, 2, 3, 4)
        val pcm2 = byteArrayOf(5, 6, 7, 8)
        val ordered = com.stardive.android.speech.SonioxSpeechRecognizer.buildOrderedFrames(
            startFrame = startJson,
            bufferedChunks = listOf(pcm1, pcm2),
        )
        assertEquals(3, ordered.size)
        assertTrue(ordered[0].first) // text frame FIRST
        assertTrue((ordered[0].second as String).contains("\"audio_format\":\"pcm_s16le\""))
        assertTrue(!ordered[1].first) // binary PCM after
        assertTrue(!ordered[2].first)
    }
}
