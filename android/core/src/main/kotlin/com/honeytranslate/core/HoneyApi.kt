package com.honeytranslate.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class HoneyApiException(message: String, val httpCode: Int? = null) : Exception(message)

/** Talks to the Honey Translate backend (POST /v1/summarize). */
class HoneyApi(
    private val baseUrl: String,
    private val appKey: String? = null,
    private val timeoutMs: Int = 60_000,
) {
    companion object {
        val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    }

    suspend fun summarize(request: SummaryRequest): SummaryResult = withContext(Dispatchers.IO) {
        val url = URL(baseUrl.trimEnd('/') + "/v1/summarize")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10_000
            readTimeout = timeoutMs
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            appKey?.takeIf { it.isNotBlank() }?.let { setRequestProperty("X-Honey-Key", it) }
        }
        try {
            conn.outputStream.use { it.write(json.encodeToString(SummaryRequest.serializer(), request).toByteArray()) }
            val code = conn.responseCode
            if (code in 200..299) {
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                json.decodeFromString(SummaryResult.serializer(), body)
            } else {
                val body = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                throw HoneyApiException(errorMessage(code, body), code)
            }
        } catch (e: IOException) {
            throw HoneyApiException("Can't reach the Honey Translate server. Check the server address in Settings.")
        } finally {
            conn.disconnect()
        }
    }

    internal fun errorMessage(code: Int, body: String): String {
        val detail = runCatching {
            json.parseToJsonElement(body).jsonObject["detail"]?.jsonPrimitive?.content
        }.getOrNull()
        return when (code) {
            401 -> "The app key doesn't match the server. Check Settings."
            429 -> "The AI service is busy. Try again in a moment."
            else -> detail ?: "Something went wrong (error $code)."
        }
    }
}
