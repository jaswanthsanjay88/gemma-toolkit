package com.gemmatoolkit.core.cloud

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import javax.inject.Inject
import javax.inject.Singleton

sealed interface CloudError {
    val userMessage: String

    data object InvalidKey : CloudError {
        override val userMessage: String =
            "Wrong or unauthorized API key. Check your key in Google AI Studio and try again."
    }

    data object NoInternet : CloudError {
        override val userMessage: String =
            "No internet connection. Check Wi-Fi or mobile data and try again."
    }

    data object RateLimited : CloudError {
        override val userMessage: String =
            "Rate limit reached on Google AI Studio. Wait a moment and try again."
    }

    data class Other(override val userMessage: String) : CloudError
}

class CloudException(val error: CloudError, cause: Throwable? = null) :
    Exception(error.userMessage, cause)

/**
 * Streaming and check client for Google AI Studio (Generative Language API v1beta)
 * using verified hosted Gemma 4 model `gemma-4-26b-a4b-it`.
 * API keys are sent via `x-goog-api-key` header and never logged.
 */
@Singleton
class GemmaCloudClient @Inject constructor() {

    /**
     * Sends a small real request to verify that the API key works over the current network.
     * Returns [Result.failure] wrapping [CloudException] for invalid key, offline, or rate limits.
     */
    suspend fun testApiKey(apiKey: String): Result<Unit> = withContext(Dispatchers.IO) {
        val trimmed = apiKey.trim()
        if (trimmed.isEmpty()) {
            return@withContext Result.failure(CloudException(CloudError.InvalidKey))
        }
        try {
            val payload = JSONObject().apply {
                put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", "Reply with OK."))
                        )
                    )
                )
                put(
                    "generationConfig",
                    JSONObject()
                        .put("temperature", 0.0)
                        .put("maxOutputTokens", 8)
                )
            }

            val conn = (URL(GENERATE_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 10_000
                readTimeout = 15_000
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("x-goog-api-key", trimmed)
            }

            try {
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(payload.toString())
                    writer.flush()
                }
                val code = conn.responseCode
                if (code !in 200..299) {
                    val errBody = readErrorBody(conn)
                    return@withContext Result.failure(CloudException(classifyHttpError(code, errBody)))
                }
                Result.success(Unit)
            } finally {
                conn.disconnect()
            }
        } catch (t: Throwable) {
            Result.failure(CloudException(classifyThrowable(t), t))
        }
    }

    suspend fun streamWithImage(
        apiKey: String,
        systemPrompt: String,
        userPrompt: String,
        imageFile: File,
        maxOutputTokens: Int = 180,
        temperature: Double = 0.15,
        onChunk: (delta: String, accumulated: String) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val imageB64 = Base64.encodeToString(imageFile.readBytes(), Base64.NO_WRAP)

            val payload = JSONObject().apply {
                put(
                    "system_instruction",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", systemPrompt))
                    )
                )
                put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put(
                            "parts",
                            JSONArray()
                                .put(JSONObject().put("text", userPrompt))
                                .put(
                                    JSONObject().put(
                                        "inline_data",
                                        JSONObject()
                                            .put("mime_type", "image/jpeg")
                                            .put("data", imageB64)
                                    )
                                )
                        )
                    )
                )
                put(
                    "generationConfig",
                    JSONObject()
                        .put("temperature", temperature)
                        .put("maxOutputTokens", maxOutputTokens)
                )
            }

            val conn = (URL(STREAM_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 10_000
                readTimeout = 30_000
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "text/event-stream")
                setRequestProperty("x-goog-api-key", apiKey.trim())
            }

            try {
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(payload.toString())
                    writer.flush()
                }

                val code = conn.responseCode
                if (code !in 200..299) {
                    val errBody = readErrorBody(conn)
                    return@withContext Result.failure(CloudException(classifyHttpError(code, errBody)))
                }

                val accumulated = StringBuilder()
                BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (!line.startsWith("data:")) continue
                        val jsonStr = line.removePrefix("data:").trim()
                        if (jsonStr.isEmpty() || jsonStr == "[DONE]") continue

                        val chunkText = extractTextFromSseJson(jsonStr)
                        if (chunkText.isNotEmpty()) {
                            accumulated.append(chunkText)
                            onChunk(chunkText, accumulated.toString())
                        }
                    }
                }
                Result.success(accumulated.toString().trim())
            } finally {
                conn.disconnect()
            }
        } catch (t: Throwable) {
            Result.failure(CloudException(classifyThrowable(t), t))
        }
    }

    private fun readErrorBody(conn: HttpURLConnection): String = runCatching {
        conn.errorStream?.bufferedReader()?.readText()?.take(400).orEmpty()
    }.getOrDefault("")

    private fun extractTextFromSseJson(raw: String): String {
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return ""
        val candidates = root.optJSONArray("candidates") ?: return ""
        val first = candidates.optJSONObject(0) ?: return ""
        val content = first.optJSONObject("content") ?: return ""
        val parts = content.optJSONArray("parts") ?: return ""
        val out = StringBuilder()
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            if (part.optBoolean("thought", false)) continue
            val text = part.optString("text", "")
            if (text.isNotEmpty()) out.append(text)
        }
        return out.toString()
    }

    companion object {
        // Verified against Gemini API docs: hosted Gemma 4 models are gemma-4-26b-a4b-it and gemma-4-31b-it.
        const val MODEL_ID = "gemma-4-26b-a4b-it"
        const val AI_STUDIO_KEY_URL = "https://aistudio.google.com/apikey"

        private const val GENERATE_URL =
            "https://generativelanguage.googleapis.com/v1beta/models/$MODEL_ID:generateContent"
        private const val STREAM_URL =
            "https://generativelanguage.googleapis.com/v1beta/models/$MODEL_ID:streamGenerateContent?alt=sse"

        internal fun classifyHttpError(code: Int, body: String): CloudError {
            val lower = body.lowercase()
            return when {
                code == 429 || lower.contains("resource_exhausted") || lower.contains("quota") ->
                    CloudError.RateLimited
                code == 401 || code == 403 ||
                    (code == 400 && (
                        lower.contains("api_key_invalid") ||
                            lower.contains("api key not valid") ||
                            lower.contains("invalid api key")
                        )) ->
                    CloudError.InvalidKey
                else ->
                    CloudError.Other("Cloud request failed (HTTP $code). Falling back to on-device.")
            }
        }

        internal fun classifyThrowable(t: Throwable): CloudError = when (t) {
            is CloudException -> t.error
            is UnknownHostException, is ConnectException, is SocketTimeoutException -> CloudError.NoInternet
            is IOException -> CloudError.NoInternet
            else -> CloudError.Other(t.message?.take(120) ?: "Cloud request failed.")
        }

        fun toCloudError(t: Throwable?): CloudError =
            if (t == null) CloudError.Other("Cloud request failed.") else classifyThrowable(t)
    }
}
