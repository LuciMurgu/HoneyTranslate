package com.honeytranslate.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import javax.net.ssl.SSLException

class HoneyApiException(
    message: String,
    val httpCode: Int? = null,
    /** True when the server rejected the install token (it then needs a new one). */
    val tokenRejected: Boolean = false,
) : Exception(message)

/** Where the app keeps its anonymous install token between launches. */
interface TokenStore {
    fun load(): String?
    fun save(token: String?)
}

@Serializable
private data class RegisterResponse(val token: String)

/**
 * Talks to the Honey Translate backend.
 *
 * Each install registers once (POST /v1/register) and gets an anonymous signed token,
 * which the server uses for per-install rate limits. If the server stops accepting the
 * token (for example, after a secret rotation), the client registers again once.
 */
class HoneyApi(
    private val baseUrl: String,
    private val appKey: String? = null,
    private val tokenStore: TokenStore? = null,
    // Long enough for a free-tier server that has to wake up first (about a minute).
    private val timeoutMs: Int = 120_000,
    /** False when the phone has no network: fail at once instead of waiting on DNS/connect. */
    private val isOnline: () -> Boolean = { true },
) {
    companion object {
        val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
        private val REGION = Regex("^[A-Z]{2}$")
        // Each failure says what happened in plain words, then a short tag in brackets, so a
        // tester reading it out tells us the cause. None of them is about the messages.
        const val OFFLINE = "Your phone isn't connected to the internet. Connect to Wi-Fi or mobile data and try again. (no internet)"
        const val NOT_FOUND = "Couldn't find Honey Translate's server. The internet here may be limited, for example a Wi-Fi that needs a sign-in. Try again in a moment. (server not found)"
        const val NO_CONNECTION = "Couldn't connect to Honey Translate's server. It may be restarting. Try again in a minute. (server unreachable)"
        const val TOO_SLOW = "Honey Translate's server took too long to answer. Try again in a moment. (took too long)"
        const val DROPPED = "The connection to Honey Translate's server dropped. Try again. (connection dropped)"
        const val INSECURE = "Couldn't open a secure connection to Honey Translate's server. Check that the phone's date and time are right, or try another network. (secure connection failed)"

        /** Which of the messages above fits a network failure, given how far the request got. */
        internal fun networkMessage(e: IOException, connected: Boolean): String = when (e) {
            is UnknownHostException -> NOT_FOUND
            is SSLException -> INSECURE
            is ConnectException, is NoRouteToHostException -> NO_CONNECTION
            is SocketTimeoutException -> if (connected) TOO_SLOW else NO_CONNECTION
            else -> if (connected) DROPPED else NO_CONNECTION
        }
    }

    suspend fun summarize(request: SummaryRequest): SummaryResult =
        authed("/v1/summarize", json.encodeToString(SummaryRequest.serializer(), request)) { body ->
            json.decodeFromString(SummaryResult.serializer(), body)
        }

    /** Sends a user's report about a summary (the summary only, never the messages). */
    /** Screenshots are read and summarized in one call; it takes longer than text. */
    suspend fun summarizeScreenshots(request: ScreenshotRequest): ScreenshotSummary =
        authed("/v1/summarize/screenshots", json.encodeToString(ScreenshotRequest.serializer(), request), readTimeoutMs = 180_000) { body ->
            json.decodeFromString(ScreenshotSummary.serializer(), body)
        }

    suspend fun report(report: SummaryReport) {
        authed("/v1/report", json.encodeToString(SummaryReport.serializer(), report)) { }
    }

    /** Finds a video of the song for the in-app player (title and artist are sent). */
    suspend fun findVideo(title: String, artist: String, region: String? = null): PlayResponse =
        authed(
            "/v1/play",
            json.encodeToString(
                PlayRequest.serializer(),
                PlayRequest(title.take(200), artist.take(200), region?.uppercase()?.takeIf { REGION.matches(it) }),
            ),
        ) { body ->
            json.decodeFromString(PlayResponse.serializer(), body)
        }

    /** Tells the server its video wouldn't play in the app (video id and player error code only). */
    suspend fun reportRefusedVideo(videoId: String, error: Int) {
        authed("/v1/play/refused", json.encodeToString(PlayRefused.serializer(), PlayRefused(listOf(videoId), error))) { }
    }

    /** Whether this server can make songs from a message (the app hides the button if not). */
    suspend fun songOptions(): SongOptions =
        authed("/v1/song/options", "{}") { body -> json.decodeFromString(SongOptions.serializer(), body) }

    /** Makes a short instrumental from the summary's numbers and the reader's choices. */
    suspend fun makeSong(request: SongRequest): SongResponse =
        // A song with words takes a while (lyrics, then singing): wait up to 5 minutes.
        authed("/v1/song", json.encodeToString(SongRequest.serializer(), request), readTimeoutMs = 300_000) { body ->
            json.decodeFromString(SongResponse.serializer(), body)
        }

    /**
     * Wakes the server without waiting for it. Free hosting sleeps after a few idle
     * minutes, so the app pings it on open, while the user is still pasting.
     */
    suspend fun warmUp() = withContext(Dispatchers.IO) {
        runCatching {
            val c = URL(baseUrl.trim().trimEnd('/') + "/health").openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 30_000
                c.readTimeout = timeoutMs
                c.responseCode
            } finally {
                c.disconnect()
            }
        }
        Unit
    }

    /** Gets a fresh anonymous install token from the server. */
    suspend fun register(): String =
        post("/v1/register", "{}", bearer = null) { json.decodeFromString(RegisterResponse.serializer(), it).token }

    private suspend fun <T> authed(path: String, payload: String, readTimeoutMs: Int = timeoutMs, parse: (String) -> T): T {
        val store = tokenStore ?: return post(path, payload, bearer = null, readTimeoutMs = readTimeoutMs, parse = parse)
        val token = store.load() ?: register().also(store::save)
        return try {
            post(path, payload, token, readTimeoutMs, parse)
        } catch (e: HoneyApiException) {
            if (!e.tokenRejected) throw e
            store.save(null)
            val fresh = register().also(store::save)
            post(path, payload, fresh, readTimeoutMs, parse)
        }
    }

    private suspend fun <T> post(
        path: String,
        payload: String,
        bearer: String?,
        readTimeoutMs: Int = timeoutMs,
        parse: (String) -> T,
    ): T = withContext(Dispatchers.IO) {
        if (!isOnline()) throw HoneyApiException(OFFLINE)
        var conn: HttpURLConnection? = null
        // Set once the request has gone out: a timeout after that means the server was slow.
        var connected = false
        try {
            // Inside the try: a malformed server address must become a friendly error,
            // not an uncaught exception that crashes the app or the listener service.
            val url = URL(baseUrl.trim().trimEnd('/') + path)
            val c = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 30_000
                readTimeout = readTimeoutMs
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
                appKey?.takeIf { it.isNotBlank() }?.let { setRequestProperty("X-Honey-Key", it) }
                bearer?.let { setRequestProperty("Authorization", "Bearer $it") }
            }
            conn = c
            c.outputStream.use { it.write(payload.toByteArray()) }
            connected = true
            val code = c.responseCode
            if (code in 200..299) {
                val body = if (code == 204) "" else c.inputStream.bufferedReader().use { it.readText() }
                parse(body)
            } else {
                val body = c.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                val tokenRejected = code == 401 &&
                    c.getHeaderField("WWW-Authenticate")?.startsWith("Bearer") == true
                throw HoneyApiException(errorMessage(code, body, tokenRejected), code, tokenRejected)
            }
        } catch (e: HoneyApiException) {
            throw e
        } catch (e: IOException) {
            throw HoneyApiException(networkMessage(e, connected))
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

    internal fun errorMessage(code: Int, body: String, tokenRejected: Boolean = false): String {
        val detail = runCatching {
            json.parseToJsonElement(body).jsonObject["detail"]?.jsonPrimitive?.content
        }.getOrNull()
        return when (code) {
            401 -> if (tokenRejected) "The server didn't accept this install. Try again later."
            else "Honey Translate couldn't connect to its server. Try updating the app."
            403 -> detail ?: "This install has been blocked by the server."
            429 -> detail ?: "The AI service is busy. Try again in a moment."
            413 -> "These messages are too long to summarize at once. Try sharing fewer."
            422 -> detail ?: "The server couldn't accept these messages (too long, or none from the other person)."
            // Server-side problems: the server's own wording ("Server is not configured
            // (HONEY_APP_KEY)", "AI service error") is meant for whoever runs it, not the reader.
            // An older server without this feature answers 404 "Not Found".
            404 -> "This isn't available on Honey Translate's server yet. Try again later."
            // 502/503/504: the host's front door answered but the server behind it didn't
            // (restarting, overloaded or not configured).
            502, 503, 504 -> "Honey Translate's server is busy or restarting. Try again in a minute. (server busy, error $code)"
            in 500..599 -> "Honey Translate's server had a problem with this one. Try again in a few minutes. (server error $code)"
            else -> detail ?: "Something went wrong (error $code)."
        }
    }
}
