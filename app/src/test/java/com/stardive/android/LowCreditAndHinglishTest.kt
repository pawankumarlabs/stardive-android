package com.stardive.android

import com.stardive.android.actionmodels.ActionModelPresets
import com.stardive.android.actionmodels.ChatCompletionsActionModel
import com.stardive.android.agent.LocalCommand
import com.stardive.android.protocol.Action
import com.stardive.android.protocol.ModelEvent
import com.stardive.android.protocol.ModelRequest
import com.stardive.android.protocol.Observation
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LowCreditAndHinglishTest {

    @Test
    fun presetsUseCompactMaxTokens() {
        val turboModel = ActionModelPresets.openRouterModel("deepseek/deepseek-v4.1-flash-1214", "sk-test", turboMode = true)
        val normalModel = ActionModelPresets.openRouterModel("deepseek/deepseek-v4.1-flash-1214", "sk-test", turboMode = false)
        assertEquals(220, turboModel.configuration.extraBody["max_tokens"]?.jsonPrimitive?.int)
        assertEquals(400, normalModel.configuration.extraBody["max_tokens"]?.jsonPrimitive?.int)
    }

    @Test
    fun retriesOnceWithLowerMaxTokensOnHttp402() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse()
                    .setResponseCode(402)
                    .setBody("""{"error":{"message":"This request's maximum cost exceeds your available credits. Add credits, or lower max_tokens or prompt size."}}""")
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "text/event-stream")
                    .setBody("data: {\"choices\":[{\"delta\":{\"content\":\"done \\\"ok\\\"\\n\"}}]}\n\ndata: [DONE]\n\n")
            )
            val model = ChatCompletionsActionModel(
                ChatCompletionsActionModel.Configuration(
                    endpoint = server.url("/chat/completions").toString(),
                    apiKey = "sk-test",
                    model = "test/model",
                    sendsScreenshot = false,
                )
            )
            val obs = Observation(jpeg = null, width = 1080.0, height = 2400.0, elements = emptyList())
            val events = model.actions(ModelRequest("open settings", obs)).toList()
            assertEquals(2, server.requestCount)
            server.takeRequest() // first 402 request
            val retryBody = server.takeRequest().body.readUtf8()
            assertTrue(retryBody.contains("\"max_tokens\":96"))
            assertTrue(events.any { it is ModelEvent.ActionEvent && it.action is Action.Done })
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun catchesHinglishScrollPhraseLocally() {
        assertEquals(LocalCommand.ScrollDown, LocalCommand.fromUtterance("scroll karo thoda sa app ko"))
        assertEquals(LocalCommand.ScrollDown, LocalCommand.fromUtterance("scroll karo"))
        assertEquals(LocalCommand.ScrollUp, LocalCommand.fromUtterance("upar scroll karo"))
    }
}
