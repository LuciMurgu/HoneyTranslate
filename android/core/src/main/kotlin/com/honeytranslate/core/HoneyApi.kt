package com.honeytranslate.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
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

    suspend fun summarize(request: SummaryRequest): SummaryResult =
        post("/v1/summarize", json.encodeToString(SummaryRequest.serializer(), request)) { body ->
            json.decodeFromString(SummaryResult.serializer(), body)
        }

    /** Sends a user's report about a summary (the summary only, never the messages). */
    suspend fun report(report: SummaryReport) {
        post("/v1/report", json.encodeToString(SummaryReport.serializer(), report)) { }
    }

    private suspend fun <T> post(path: String, payload: String, parse: (String) -> T): T = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            // Inside the try: a malformed server address must become a friendly error,
            // not an uncaught exception that crashes the app or the listener service.
            val url = URL(baseUrl.trim().trimEnd('/') + path)
            val c = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = timeoutMs
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
                appKey?.takeIf { it.isNotBlank() }?.let { setRequestProperty("X-Honey-Key", it) }
            }
            conn = c
            c.outputStream.use { it.write(payload.toByteArray()) }
            val code = c.responseCode
            if (code in 200..299) {
                val body = if (code == 204) "" else c.inputStream.bufferedReader().use { it.readText() }
                parse(body)
            } else {
                val body = c.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                throw HoneyApiException(errorMessage(code, body), code)
            }
        } catch (e: HoneyApiException) {
            throw e
        } catch (e: IOException) {
            throw HoneyApiException("Can't reach Honey Translate right now. Check your internet connection and try again.")
        } catch (e: SerializationException) {
            throw HoneyApiException("The server sent an answer the app doesn't understand. Is the server address right?")
        } catch (e: IllegalArgumentException) {
            throw HoneyApiException("The server address in Settings isn't valid.")
        } catch (e: ClassCastException) {
            throw HoneyApiException("The server address must start with http:// or https://.")
        } finally {
            conn?.disconnect()
        }
    }

    internal fun errorMessage(code: Int, body: String): String {
        val detail = runCatching {
            json.parseToJsonElement(body).jsonObject["detail"]?.jsonPrimitive?.content
        }.getOrNull()
        return when (code) {
            401 -> "Honey Translate couldn't connect to its server. Try updating the app."
            429 -> "The AI service is busy. Try again in a moment."
            413 -> "These messages are too long to summarize at once. Try sharing fewer."
            422 -> detail ?: "The server couldn't accept these messages (too long, or none from the other person)."
            else -> detail ?: "Something went wrong (error $code)."
        }
    }
}
