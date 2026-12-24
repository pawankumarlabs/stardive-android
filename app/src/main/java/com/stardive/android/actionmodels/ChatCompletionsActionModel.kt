package com.stardive.android.actionmodels

import android.util.Base64
import com.stardive.android.protocol.ActionModel
import com.stardive.android.protocol.ModelEvent
import com.stardive.android.protocol.ModelRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit

class ChatCompletionsActionModel(
    val configuration: Configuration,
    private val baseClient: OkHttpClient = sharedClient,
) : ActionModel {

    data class Configuration(
        val endpoint: String,
        val apiKey: String,
        val model: String,
        val name: String = model,
        val extraBody: Map<String, JsonElement> = emptyMap(),
        val timeoutSeconds: Long = 30L,
        val sendsScreenshot: Boolean = true,
        val coordinates: ModelCoordinates = ModelCoordinates.POINTS,
    ) {
        override fun toString(): String =
            "$name ($model at $endpoint, timeout ${timeoutSeconds}s, screenshot ${if (sendsScreenshot) "on" else "off"}, $coordinates)"
    }

    override val name: String get() = configuration.name

    private val client: OkHttpClient = baseClient.newBuilder()
        .readTimeout(configuration.timeoutSeconds, TimeUnit.SECONDS)
        .callTimeout(configuration.timeoutSeconds, TimeUnit.SECONDS)
        .build()

    override fun actions(forRequest: ModelRequest): Flow<ModelEvent> = callbackFlow {
        val httpRequest = buildRequest(forRequest)
        val call: Call = client.newCall(httpRequest)
        val startNanos = System.nanoTime()
        val width = forRequest.observation.width
        val height = forRequest.observation.height

        try {
            var activeCall = call
            var response = activeCall.execute()
            if (!response.isSuccessful && response.code == 402) {
                val firstBody = response.body?.string()?.take(2048).orEmpty()
                response.close()
                if (firstBody.contains("max_tokens", ignoreCase = true) || firstBody.contains("maximum cost", ignoreCase = true)) {
                    val fallbackReq = buildRequest(forRequest, maxTokensOverride = LOW_CREDIT_MAX_TOKENS)
                    activeCall = client.newCall(fallbackReq)
                    response = activeCall.execute()
                } else {
                    val msg = parseServerMessage(firstBody) ?: "Insufficient OpenRouter credits"
                    throw redactKey(configuration.apiKey, ActionModelError.Http(402, friendly402(msg)))
                }
            }
            response.use { resp ->
                if (!resp.isSuccessful) {
                    val bodyText = resp.body?.string()?.take(8192).orEmpty()
                    val rawMessage = parseServerMessage(bodyText) ?: resp.message.ifEmpty { "HTTP ${resp.code}" }
                    val message = if (resp.code == 402) friendly402(rawMessage) else rawMessage
                    val err = if (resp.code == 429) {
                        val retryAfter = resp.header("Retry-After")?.trim()?.toDoubleOrNull()
                        ActionModelError.RateLimited(retryAfter, message)
                    } else {
                        ActionModelError.Http(resp.code, message)
                    }
                    throw redactKey(configuration.apiKey, err)
                }

                val stream = resp.body?.byteStream()
                    ?: throw ActionModelError.BadReply("empty response body")
                val decoder = ServerSentEventDecoder()
                val reply = ChatCompletionsReply()
                val buffer = ByteArray(4096)

                loop@ while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = stream.read(buffer)
                    if (read < 0) break
                    val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000.0
                    for (i in 0 until read) {
                        val payload = decoder.push(buffer[i].toInt()) ?: continue
                        val actions = reply.receive(payload, elapsedMs)
                        for (action in actions) {
                            trySend(ModelEvent.ActionEvent(configuration.coordinates.toScreen(action, width, height)))
                        }
                        if (reply.isComplete) break@loop
                    }
                }
                currentCoroutineContext().ensureActive()
                val finalElapsed = (System.nanoTime() - startNanos) / 1_000_000.0
                val (tailActions, timing) = reply.finish(finalElapsed)
                for (action in tailActions) {
                    trySend(ModelEvent.ActionEvent(configuration.coordinates.toScreen(action, width, height)))
                }
                trySend(ModelEvent.Finished(timing))
                close()
            }
        } catch (ce: CancellationException) {
            call.cancel()
            throw ce
        } catch (e: Throwable) {
            if (call.isCanceled()) {
                close()
                return@callbackFlow
            }
            val mapped = when (e) {
                is ActionModelError -> e
                is InterruptedIOException -> ActionModelError.TimedOut(configuration.timeoutSeconds)
                is IOException -> ActionModelError.Network(e.message ?: e.javaClass.simpleName)
                else -> ActionModelError.Network(e.message ?: e.javaClass.simpleName)
            }
            close(redactKey(configuration.apiKey, mapped))
        }

        awaitClose { call.cancel() }
    }.flowOn(Dispatchers.IO)

    internal fun buildRequest(request: ModelRequest, maxTokensOverride: Int? = null): Request {
        val text = ActionPrompt.userText(request, configuration.coordinates)
        val jpeg = request.observation.jpeg
        val userContent: JsonElement = if (configuration.sendsScreenshot && jpeg != null && jpeg.isNotEmpty()) {
            val encoded = try {
                Base64.encodeToString(jpeg, Base64.NO_WRAP)
            } catch (_: RuntimeException) {
                java.util.Base64.getEncoder().encodeToString(jpeg)
            }
            buildJsonArray {
                add(buildJsonObject {
                    put("type", "text")
                    put("text", text)
                })
                add(buildJsonObject {
                    put("type", "image_url")
                    put("image_url", buildJsonObject {
                        put("url", "data:image/jpeg;base64,$encoded")
                    })
                })
            }
        } else {
            JsonPrimitive(text)
        }

        val bodyMap = mutableMapOf<String, JsonElement>(
            "model" to JsonPrimitive(configuration.model),
            "stream" to JsonPrimitive(true),
            "messages" to buildJsonArray {
                add(buildJsonObject {
                    put("role", "system")
                    put("content", ActionPrompt.system(configuration.coordinates))
                })
                add(buildJsonObject {
                    put("role", "user")
                    put("content", userContent)
                })
            },
        )
        bodyMap.putAll(configuration.extraBody)
        if (maxTokensOverride != null) {
            bodyMap["max_tokens"] = JsonPrimitive(maxTokensOverride)
        }
        val bodyJson = JsonObject(bodyMap).toString()

        return Request.Builder()
            .url(configuration.endpoint)
            .header("Authorization", "Bearer ${configuration.apiKey}")
            .header("Content-Type", "application/json")
            .header("Accept", "text/event-stream")
            .header("HTTP-Referer", "https://github.com/DanielOu1208/stardive")
            .header("X-Title", "Stardive Android")
            .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
            .build()
    }

    companion object {
        private const val LOW_CREDIT_MAX_TOKENS = 96
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val json = Json { ignoreUnknownKeys = true }

        internal fun friendly402(raw: String): String =
            "OpenRouter credits low (402). Add credits at openrouter.ai/credits or switch to a cheaper model in Settings. ($raw)"

        val sharedClient: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .connectionPool(okhttp3.ConnectionPool(5, 5, TimeUnit.MINUTES))
            .protocols(listOf(okhttp3.Protocol.HTTP_2, okhttp3.Protocol.HTTP_1_1))
            .retryOnConnectionFailure(true)
            .build()

        /**
         * Opens DNS/TCP/TLS/HTTP2 connection to OpenRouter before the user finishes speaking
         * so the first action request skips the cold handshake (~300-600ms saved).
         */
        fun prewarm(apiKey: String) {
            val req = Request.Builder()
                .url("https://openrouter.ai/api/v1/key")
                .header("Authorization", "Bearer $apiKey")
                .get()
                .build()
            sharedClient.newCall(req).enqueue(object : okhttp3.Callback {
                override fun onFailure(call: Call, e: IOException) = Unit
                override fun onResponse(call: Call, response: okhttp3.Response) {
                    response.close()
                }
            })
        }

        internal fun parseServerMessage(body: String): String? {
            if (body.isBlank()) return null
            return try {
                val parsed = json.parseToJsonElement(body)
                val obj = when (parsed) {
                    is JsonObject -> parsed
                    is kotlinx.serialization.json.JsonArray -> parsed.firstOrNull() as? JsonObject
                    else -> null
                } ?: return body.trim().take(500).ifEmpty { null }
                val errObj = obj["error"] as? JsonObject
                errObj?.get("message")?.jsonPrimitive?.contentOrNull
                    ?: obj["message"]?.jsonPrimitive?.contentOrNull
                    ?: (obj["error"] as? JsonPrimitive)?.contentOrNull
                    ?: obj["detail"]?.jsonPrimitive?.contentOrNull
            } catch (_: Exception) {
                body.trim().take(500).ifEmpty { null }
            }
        }

        internal fun redactKey(key: String, error: ActionModelError): ActionModelError {
            fun redact(text: String): String {
                if (key.isEmpty()) return text
                if (key.length < 12) return text.replace(key, "[key]")
                return listOf(key, key.take(8), key.takeLast(4)).fold(text) { acc, secret ->
                    acc.replace(secret, "[key]")
                }
            }
            return when (error) {
                is ActionModelError.RateLimited -> error.copy(reason = redact(error.reason))
                is ActionModelError.Http -> error.copy(reason = redact(error.reason))
                is ActionModelError.Network -> error.copy(reason = redact(error.reason))
                is ActionModelError.BadReply -> error.copy(reason = redact(error.reason))
                is ActionModelError.TimedOut -> error
            }
        }
    }
}
