package com.stardive.android.actionmodels

import com.stardive.android.protocol.Action
import com.stardive.android.protocol.ModelTiming
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * One streamed chat-completions reply, assembled from its SSE `data:` payloads.
 * Actions emit as soon as their lines complete; reasoning tokens count as first token
 * but are never parsed as actions.
 */
class ChatCompletionsReply {
    private val json = Json { ignoreUnknownKeys = true }
    private val parser = ActionLineParser()
    private var receivedPayload = false
    private var firstTokenMs: Double? = null
    private var firstActionMs: Double? = null
    private var promptTokens = 0
    private var completionTokens = 0
    private var finishReason: String? = null
    private val answerStart = StringBuilder()

    var isComplete: Boolean = false
        private set

    fun receive(payload: String, elapsedMs: Double): List<Action> {
        receivedPayload = true
        if (payload.trim() == "[DONE]") {
            isComplete = true
            return emptyList()
        }
        val root = try {
            json.parseToJsonElement(payload).jsonObject
        } catch (_: Exception) {
            throw ActionModelError.BadReply(
                "the stream sent something that is not a chat-completions chunk: ${payload.take(200)}"
            )
        }

        root["error"]?.let { errEl ->
            val (code, message) = parseStreamError(errEl)
            if (code == 429) {
                throw ActionModelError.RateLimited(retryAfterSeconds = null, reason = message)
            }
            throw ActionModelError.BadReply("the endpoint reported an error in the stream: $message")
        }

        root["usage"]?.let { usageEl ->
            val usage = usageEl as? JsonObject
            usage?.get("prompt_tokens")?.jsonPrimitive?.intOrNull?.let { promptTokens = it }
            usage?.get("completion_tokens")?.jsonPrimitive?.intOrNull?.let { completionTokens = it }
        }

        val actions = mutableListOf<Action>()
        val choices = runCatching { root["choices"]?.jsonArray }.getOrNull() ?: emptyList()
        for (choiceEl in choices) {
            val choice = choiceEl as? JsonObject ?: continue
            choice["finish_reason"]?.jsonPrimitive?.contentOrNull?.let {
                if (it != "null") finishReason = it
            }
            val delta = choice["delta"] as? JsonObject ?: continue
            val content = delta["content"]?.jsonPrimitive?.contentOrNull ?: ""
            val reasoning = delta["reasoning"]?.jsonPrimitive?.contentOrNull
                ?: delta["reasoning_content"]?.jsonPrimitive?.contentOrNull
                ?: ""
            if (firstTokenMs == null && (content.isNotEmpty() || reasoning.isNotEmpty())) {
                firstTokenMs = elapsedMs
            }
            if (answerStart.length < 200 && content.isNotEmpty()) {
                val room = 200 - answerStart.length
                answerStart.append(content.take(room))
            }
            if (content.isNotEmpty()) {
                actions += parser.feed(content)
            }
        }
        if (firstActionMs == null && actions.isNotEmpty()) {
            firstActionMs = elapsedMs
        }
        return actions
    }

    fun finish(elapsedMs: Double): Pair<List<Action>, ModelTiming> {
        if (!receivedPayload) {
            throw ActionModelError.BadReply("the endpoint closed the stream without sending any data")
        }
        var actions: List<Action> = emptyList()
        if (finishReason == "length") {
            if (firstActionMs == null) {
                throw ActionModelError.BadReply("the token limit (max_tokens) ended the reply before any action")
            }
        } else {
            if (!isComplete && finishReason == null) {
                throw ActionModelError.BadReply("the stream ended before the reply was complete")
            }
            actions = parser.finish()
            if (actions.isNotEmpty() && firstActionMs == null) {
                firstActionMs = elapsedMs
            }
            if (firstActionMs == null) {
                val answer = answerStart.toString().trim()
                throw ActionModelError.BadReply(
                    if (answer.isEmpty()) "the model's answer was empty"
                    else "the model's answer held no action: $answer"
                )
            }
        }
        val timing = ModelTiming(
            firstTokenMs = firstTokenMs ?: elapsedMs,
            firstActionMs = firstActionMs ?: elapsedMs,
            totalMs = elapsedMs,
            promptTokens = promptTokens,
            completionTokens = completionTokens,
        )
        return Pair(actions, timing)
    }

    private fun parseStreamError(el: kotlinx.serialization.json.JsonElement): Pair<Int?, String> {
        if (el is JsonPrimitive) return Pair(null, el.contentOrNull ?: "no message")
        val obj = el as? JsonObject ?: return Pair(null, "no message")
        val msg = obj["message"]?.jsonPrimitive?.contentOrNull ?: "no message"
        val codePrim = obj["code"] as? JsonPrimitive
        val code = codePrim?.intOrNull ?: codePrim?.contentOrNull?.toIntOrNull()
        return Pair(code, msg)
    }
}
