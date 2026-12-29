package com.gemmatoolkit.core.cloud

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Streaming client for Google AI Studio (Generative Language API v1beta)
 * using model `gemma-4-26b-a4b-it` over SSE (`:streamGenerateContent?alt=sse`).
 * API key is passed via `x-goog-api-key` header and never logged.
 */
@Singleton
class GemmaCloudClient @Inject constructor() {

    suspend fun streamWithImage(
        apiKey: String,
        systemPrompt: String,
        userPrompt: String,
        imageFile: File,
        maxOutputTokens: Int = 180,
        temperature: Double = 0.15,
        onChunk: (delta: String, accumulated: String) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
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
                setRequestProperty("x-goog-api-key", apiKey)
            }

            try {
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(payload.toString())
                    writer.flush()
                }

                val code = conn.responseCode
                if (code !in 200..299) {
                    val errSummary = runCatching {
                        conn.errorStream?.bufferedReader()?.readText()?.take(200)
                    }.getOrNull().orEmpty()
                    throw IllegalStateException("Cloud API HTTP $code${if (errSummary.isNotBlank()) ": $errSummary" else ""}")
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
                accumulated.toString().trim()
            } finally {
                conn.disconnect()
            }
        }
    }

    private fun extractTextFromSseJson(raw: String): String {
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return ""
        val candidates = root.optJSONArray("candidates") ?: return ""
        val first = candidates.optJSONObject(0) ?: return ""
        val content = first.optJSONObject("content") ?: return ""
        val parts = content.optJSONArray("parts") ?: return ""
        val out = StringBuilder()
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            // Skip any thinking parts if the API emits them
            if (part.optBoolean("thought", false)) continue
            val text = part.optString("text", "")
            if (text.isNotEmpty()) out.append(text)
        }
        return out.toString()
    }

    companion object {
        const val MODEL_ID = "gemma-4-26b-a4b-it"
        private const val STREAM_URL =
            "https://generativelanguage.googleapis.com/v1beta/models/$MODEL_ID:streamGenerateContent?alt=sse"
    }
}
