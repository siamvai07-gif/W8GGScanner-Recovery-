package com.example.data

import com.example.model.AiCompletionResponse
import com.example.model.AiProviderConfig
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Real OkHttp HTTPS client for user-configured OpenAI-compatible AI endpoints.
 * Enforces HTTPS, blocks link-local metadata endpoints, supports ordered fallback models,
 * coroutine cancellation, timeouts, and secret redaction in error messages.
 */
object AiAssistantClient {
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    private const val MAX_RESPONSE_BYTES = 1024 * 1024 // 1 MB safety cap

    fun validateEndpointUrl(rawUrl: String): Result<String> {
        val trimmed = rawUrl.trim()
        val parsed = trimmed.toHttpUrlOrNull()
            ?: return Result.failure(IllegalArgumentException("Enter a valid HTTPS endpoint URL."))
        if (!parsed.isHttps) {
            return Result.failure(IllegalArgumentException("Only HTTPS endpoints are allowed to protect credentials in transit."))
        }
        val host = parsed.host.lowercase()
        if (host == "169.254.169.254" || host.startsWith("169.254.")) {
            return Result.failure(IllegalArgumentException("Link-local metadata addresses are blocked."))
        }
        return Result.success(parsed.toString())
    }

    suspend fun testConnection(
        config: AiProviderConfig,
        apiKey: String
    ): Result<AiCompletionResponse> {
        return sendChat(
            config = config,
            apiKey = apiKey,
            systemPrompt = "You are a connectivity check. Reply strictly with: OK",
            userPrompt = "Reply OK."
        )
    }

    suspend fun sendChat(
        config: AiProviderConfig,
        apiKey: String,
        systemPrompt: String,
        userPrompt: String
    ): Result<AiCompletionResponse> = withContext(Dispatchers.IO) {
        val urlCheck = validateEndpointUrl(config.endpointUrl)
        if (urlCheck.isFailure) return@withContext Result.failure(urlCheck.exceptionOrNull()!!)
        val endpoint = urlCheck.getOrThrow()

        if (apiKey.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("No API key stored. Configure one in Settings."))
        }
        val models = config.orderedModels
        if (models.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Specify a primary model ID in Settings."))
        }

        val timeoutSec = config.timeoutSeconds.coerceIn(10, 120).toLong()
        val client = OkHttpClient.Builder()
            .connectTimeout(timeoutSec, TimeUnit.SECONDS)
            .readTimeout(timeoutSec, TimeUnit.SECONDS)
            .writeTimeout(timeoutSec, TimeUnit.SECONDS)
            .build()

        // Guard against resolving link-local metadata IP via DNS where possible
        runCatching {
            val host = endpoint.toHttpUrlOrNull()?.host.orEmpty()
            val addrs = InetAddress.getAllByName(host)
            if (addrs.any { it.isLinkLocalAddress }) {
                return@withContext Result.failure(IllegalArgumentException("Resolved link-local address blocked for safety."))
            }
        }

        val attempted = mutableListOf<String>()
        var lastError: String = "Request failed."

        for ((idx, model) in models.withIndex()) {
            attempted.add(model)
            val start = System.currentTimeMillis()
            try {
                val bodyJson = JsonObject().apply {
                    addProperty("model", model)
                    addProperty("temperature", 0.2)
                    add("messages", JsonArray().apply {
                        add(JsonObject().apply {
                            addProperty("role", "system")
                            addProperty("content", systemPrompt)
                        })
                        add(JsonObject().apply {
                            addProperty("role", "user")
                            addProperty("content", userPrompt)
                        })
                    })
                }.toString()

                val request = Request.Builder()
                    .url(endpoint)
                    .header("Authorization", "Bearer $apiKey")
                    .header("Content-Type", "application/json")
                    .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
                    .build()

                val responseBody = executeCancellable(client.newCall(request))
                val latency = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                val parsedText = extractAssistantContent(responseBody)
                    ?: throw IOException("Model '$model' returned an unexpected response payload.")

                return@withContext Result.success(
                    AiCompletionResponse(
                        text = parsedText,
                        modelUsed = model,
                        fallbackAttempted = idx > 0,
                        attemptedModels = attempted.toList(),
                        latencyMs = latency
                    )
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                lastError = redactSecrets(e.message ?: e::class.simpleName ?: "Unknown error", apiKey)
            }
        }

        Result.failure(
            IOException(
                "All configured model(s) failed (${attempted.joinToString(" -> ")}): $lastError"
            )
        )
    }

    private suspend fun executeCancellable(call: Call): String =
        suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { res ->
                        val bodyStr = runCatching {
                            val source = res.body?.source() ?: return@runCatching ""
                            source.request(MAX_RESPONSE_BYTES.toLong() + 1L)
                            val buf = source.buffer.readUtf8(
                                source.buffer.size.coerceAtMost(MAX_RESPONSE_BYTES.toLong())
                            )
                            buf
                        }.getOrDefault("")

                        if (!res.isSuccessful) {
                            val snippet = bodyStr.take(240).replace("\n", " ")
                            if (cont.isActive) {
                                cont.resumeWithException(
                                    IOException("HTTP ${res.code}: ${snippet.ifBlank { res.message }}")
                                )
                            }
                            return
                        }
                        if (cont.isActive) cont.resume(bodyStr)
                    }
                }
            })
        }

    internal fun extractAssistantContent(rawJson: String): String? = runCatching {
        val root = JsonParser.parseString(rawJson).asJsonObject
        val choices = root.getAsJsonArray("choices") ?: return@runCatching null
        if (choices.size() == 0) return@runCatching null
        val message = choices[0].asJsonObject.getAsJsonObject("message") ?: return@runCatching null
        message.get("content")?.asString?.trim()
    }.getOrNull()

    internal fun redactSecrets(input: String, secret: String): String {
        if (secret.length < 4) return input
        return input.replace(secret, "[REDACTED]")
    }
}
