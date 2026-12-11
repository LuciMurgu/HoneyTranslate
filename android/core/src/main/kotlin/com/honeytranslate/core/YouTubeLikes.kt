package com.honeytranslate.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class YouTubeException(message: String, val tokenExpired: Boolean = false) : Exception(message)

/**
 * Reads the listener's liked videos and own playlists from the YouTube Data API,
 * straight from the phone with their own access token (scope youtube.readonly),
 * and keeps only the artists of music videos. Nothing goes through our server.
 *
 * YouTube offers apps no watch history, so likes and playlists are what there is.
 * Cost per import: about 20 quota units of the app's 10,000 a day.
 */
class YouTubeLikes(private val http: Http = UrlHttp()) {

    /** GET with a bearer token; returns (status, body). */
    fun interface Http {
        fun get(url: String, token: String): Pair<Int, String>
    }

    data class Import(val artists: List<String>, val musicVideos: Int)

    suspend fun importArtists(token: String): Import = withContext(Dispatchers.IO) {
        val seen = HashSet<String>()
        val videos = ArrayList<YouTubeMusic.Video>()

        // 1. Liked videos (newest first), up to 200.
        var page: String? = null
        for (i in 0 until MAX_LIKE_PAGES) {
            val r = getJson(
                "$BASE/videos?part=snippet&myRating=like&maxResults=50" + (page?.let { "&pageToken=${enc(it)}" } ?: ""),
                token, VideoList.serializer(),
            )
            r.items.forEach { if (seen.add(it.id)) videos += it.toVideo() }
            page = r.nextPageToken ?: break
        }

        // 2. Their own playlists, first page of each. Optional: an account without a
        // channel has no playlists, which YouTube reports as an error.
        val ids = ArrayList<String>()
        runCatching {
            val lists = getJson("$BASE/playlists?part=id&mine=true&maxResults=$MAX_PLAYLISTS", token, IdList.serializer())
            for (pl in lists.items.take(MAX_PLAYLISTS)) {
                val items = getJson(
                    "$BASE/playlistItems?part=contentDetails&maxResults=50&playlistId=${enc(pl.id)}",
                    token, PlaylistItems.serializer(),
                )
                items.items.mapNotNullTo(ids) { it.contentDetails?.videoId?.takeIf { id -> id !in seen } }
            }
        }.onFailure { if (it is YouTubeException && it.tokenExpired) throw it }

        // 3. Playlist items don't say which are music: look the videos up, 50 at a time.
        ids.distinct().filter { seen.add(it) }.take(MAX_PLAYLIST_VIDEOS).chunked(50).forEach { chunk ->
            val r = getJson("$BASE/videos?part=snippet&id=${enc(chunk.joinToString(","))}", token, VideoList.serializer())
            r.items.forEach { videos += it.toVideo() }
        }

        val artists = videos.mapNotNull { YouTubeMusic.artistOf(it) }
        Import(artists, artists.size)
    }

    private fun <T> getJson(url: String, token: String, serializer: kotlinx.serialization.KSerializer<T>): T {
        val (code, body) = try {
            http.get(url, token)
        } catch (e: IOException) {
            throw YouTubeException("Can't reach YouTube right now. Check your connection and try again.")
        }
        when (code) {
            in 200..299 -> {}
            401 -> throw YouTubeException("YouTube asked to sign in again.", tokenExpired = true)
            403 -> throw YouTubeException(
                if ("quota" in body.lowercase()) "YouTube is busy for this app today. Try again tomorrow."
                else "YouTube didn't allow reading your likes."
            )
            else -> throw YouTubeException("YouTube didn't answer (error $code). Try again later.")
        }
        return runCatching { HoneyApi.json.decodeFromString(serializer, body) }
            .getOrElse { throw YouTubeException("YouTube sent an answer the app doesn't understand.") }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    @Serializable
    private data class Snippet(val title: String = "", val channelTitle: String = "", val categoryId: String? = null)

    @Serializable
    private data class VideoItem(val id: String, val snippet: Snippet = Snippet()) {
        fun toVideo() = YouTubeMusic.Video(snippet.title, snippet.channelTitle, snippet.categoryId)
    }

    @Serializable
    private data class VideoList(val items: List<VideoItem> = emptyList(), val nextPageToken: String? = null)

    @Serializable
    private data class Id(val id: String)

    @Serializable
    private data class IdList(val items: List<Id> = emptyList())

    @Serializable
    private data class ContentDetails(val videoId: String? = null)

    @Serializable
    private data class PlaylistItem(val contentDetails: ContentDetails? = null)

    @Serializable
    private data class PlaylistItems(val items: List<PlaylistItem> = emptyList())

    class UrlHttp : Http {
        override fun get(url: String, token: String): Pair<Int, String> {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 10_000
                c.readTimeout = 20_000
                c.setRequestProperty("Authorization", "Bearer $token")
                c.setRequestProperty("Accept", "application/json")
                val code = c.responseCode
                val stream = if (code in 200..299) c.inputStream else c.errorStream
                return code to (stream?.bufferedReader()?.use { it.readText() } ?: "")
            } finally {
                c.disconnect()
            }
        }
    }

    companion object {
        const val SCOPE = "https://www.googleapis.com/auth/youtube.readonly"
        private const val BASE = "https://www.googleapis.com/youtube/v3"
        private const val MAX_LIKE_PAGES = 4
        private const val MAX_PLAYLISTS = 10
        private const val MAX_PLAYLIST_VIDEOS = 300
    }
}
