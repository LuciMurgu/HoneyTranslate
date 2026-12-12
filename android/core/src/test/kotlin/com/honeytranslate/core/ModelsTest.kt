package com.honeytranslate.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelsTest {

    @Test
    fun screenshotRequestAlwaysSendsMediaType() {
        // The server requires media_type; a default value here would be left out of the JSON.
        val body = HoneyApi.json.encodeToString(
            ScreenshotRequest.serializer(),
            ScreenshotRequest(listOf(ScreenshotImage("image/jpeg", "QUJD"))),
        )
        assertTrue(body, body.contains("\"media_type\":\"image/jpeg\""))
    }

    @Test
    fun decodesBackendResponse() {
        val body = """
        {"summary":"She feels ignored.","key_points":["Plans cancelled twice"],"intensity":7,
         "intensity_reason":"Capitals and exclamation marks.",
         "emotional_state":{"primary":"hurt","secondary":["frustrated"],"description":"She seems hurt."},
         "mentions_safety_concern":false,"language":"en",
         "disclaimer":"This is an AI-generated summary.","is_ai_generated":true,
         "advice_filtered":false,"safety_note":null,"model":"claude-opus-5-5","future_field":1}
        """.trimIndent()
        val r = HoneyApi.json.decodeFromString(SummaryResult.serializer(), body)
        assertEquals(7, r.intensity)
        assertEquals("hurt", r.emotionalState.primary)
        assertTrue(r.isAiGenerated)
        assertEquals(null, r.music)
    }

    @Test
    fun decodesMusicPicks() {
        val body = """
        {"summary":"s","intensity":5,"intensity_reason":"r",
         "emotional_state":{"primary":"hurt","description":"d"},"disclaimer":"AI",
         "music":{"message_song":{"title":"Someone Like You","artist":"Adele","year":"2011",
           "why":"A song about longing.","spotify_url":"https://open.spotify.com/search/x",
           "youtube_music_url":"https://music.youtube.com/search?q=x","source_url":"https://musicbrainz.org/recording/a"},
          "after_song":null,"note":"Songs picked by AI to match the mood."}}
        """.trimIndent()
        val r = HoneyApi.json.decodeFromString(SummaryResult.serializer(), body)
        assertEquals("Adele", r.music?.messageSong?.artist)
        assertEquals(null, r.music?.afterSong)
        val roundTrip = HoneyApi.json.encodeToString(SummaryResult.serializer(), r)
        assertEquals(r, HoneyApi.json.decodeFromString(SummaryResult.serializer(), roundTrip))
    }

    @Test
    fun encodesRequestWithSnakeCase() {
        val req = SummaryRequest(listOf(ChatMessage("them", "hi")), senderName = "Ana")
        val s = HoneyApi.json.encodeToString(SummaryRequest.serializer(), req)
        assertTrue(s.contains("\"sender_name\":\"Ana\""))
        assertTrue(!s.contains("output_language"))
        // Someone else's message is the default and isn't sent, so older servers see no change.
        assertTrue(!s.contains("whose"))
        val mine = HoneyApi.json.encodeToString(SummaryRequest.serializer(), req.copy(whose = "mine"))
        assertTrue(mine.contains("\"whose\":\"mine\""))
    }

    @Test
    fun errorMessages() {
        val api = HoneyApi("http://x")
        assertEquals("Honey Translate couldn't connect to its server. Try updating the app.", api.errorMessage(401, ""))
        assertEquals("The model declined.", api.errorMessage(422, """{"detail":"The model declined."}"""))
        assertEquals(
            "Honey Translate's server is busy or restarting. Try again in a minute. (server busy, error 503)",
            api.errorMessage(503, """{"detail":"Server is not configured (HONEY_APP_KEY)"}"""),
        )
        assertEquals(
            "Honey Translate's server had a problem with this one. Try again in a few minutes. (server error 500)",
            api.errorMessage(500, ""),
        )
        assertEquals(
            "This isn't available on Honey Translate's server yet. Try again later.",
            api.errorMessage(404, """{"detail":"Not Found"}"""),
        )
    }

    @Test
    fun networkFailuresSayWhatHappened() {
        assertEquals(HoneyApi.NOT_FOUND, HoneyApi.networkMessage(java.net.UnknownHostException("x"), connected = false))
        assertEquals(HoneyApi.NO_CONNECTION, HoneyApi.networkMessage(java.net.ConnectException("refused"), connected = false))
        assertEquals(HoneyApi.NO_CONNECTION, HoneyApi.networkMessage(java.net.SocketTimeoutException("connect timed out"), connected = false))
        assertEquals(HoneyApi.TOO_SLOW, HoneyApi.networkMessage(java.net.SocketTimeoutException("Read timed out"), connected = true))
        assertEquals(HoneyApi.DROPPED, HoneyApi.networkMessage(java.io.IOException("unexpected end of stream"), connected = true))
        assertEquals(HoneyApi.INSECURE, HoneyApi.networkMessage(javax.net.ssl.SSLHandshakeException("bad cert"), connected = false))
    }

    @Test
    fun disclaimerIsAlwaysShown() {
        val body = """
        {"summary":"s","intensity":3,"intensity_reason":"r",
         "emotional_state":{"primary":"calm","description":"d"},"disclaimer":"  "}
        """.trimIndent()
        val r = HoneyApi.json.decodeFromString(SummaryResult.serializer(), body)
        assertEquals(FALLBACK_DISCLAIMER, r.shownDisclaimer)
    }

    @Test
    fun badServerAddressIsAFriendlyError() {
        val req = SummaryRequest(listOf(ChatMessage("them", "hi")))
        for (bad in listOf("not a url", "ftp://example.com", "")) {
            val e = runCatching { kotlinx.coroutines.runBlocking { HoneyApi(bad).summarize(req) } }.exceptionOrNull()
            assertTrue("$bad -> $e", e is HoneyApiException)
        }
    }

    @Test
    fun decodesSongVibesAndArc() {
        val body = """
        {"title":"Holocene","artist":"Bon Iver","spotify_url":"s","youtube_music_url":"y",
         "translation":"About feeling small and still mattering.","vibe":"balance",
         "vibe_mix":{"love":0.2,"heat":0.02,"ache":0.28,"balance":0.5},"valence":0.1,"arousal":-0.5,
         "arc":[{"part":"intro","energy":-0.7,"warmth":0.0},{"part":"bridge","energy":0.4,"warmth":0.3},
                {"part":"outro","energy":-0.6,"warmth":0.2}],"arc_source":"estimated"}
        """.trimIndent()
        val song = HoneyApi.json.decodeFromString(SongPick.serializer(), body)
        assertEquals("bridge", song.peak?.part)
        assertEquals(listOf("balance", "ache", "love"), song.vibesRanked.map { it.first })
    }

    @Test
    fun oldSongPicksStillDecode() {
        val song = HoneyApi.json.decodeFromString(
            SongPick.serializer(),
            """{"title":"t","artist":"a","spotify_url":"s","youtube_music_url":"y"}""",
        )
        assertEquals("balance", song.vibe)
        assertEquals(null, song.peak)
    }

    @Test
    fun playResponseOnlyTrustsRealVideoIds() {
        val ok = HoneyApi.json.decodeFromString(PlayResponse.serializer(), """{"provider":"youtube","video_id":"dQw4w9WgXcQ","reason":"found"}""")
        assertEquals("dQw4w9WgXcQ", ok.safeVideoId)
        val bad = HoneyApi.json.decodeFromString(PlayResponse.serializer(), """{"video_id":"x');alert(1);//"}""")
        assertEquals(null, bad.safeVideoId)
        val none = HoneyApi.json.decodeFromString(PlayResponse.serializer(), """{"video_id":null,"reason":"unavailable"}""")
        assertEquals(null, none.safeVideoId)
        val many = HoneyApi.json.decodeFromString(
            PlayResponse.serializer(),
            """{"video_id":"dQw4w9WgXcQ","backup_ids":["aaaaaaaaaaa","bad id!","dQw4w9WgXcQ"]}""",
        )
        assertEquals(listOf("dQw4w9WgXcQ", "aaaaaaaaaaa"), many.safeVideoIds)
        assertEquals(listOf("dQw4w9WgXcQ"), ok.safeVideoIds)
        assertEquals("unavailable", none.reason)
    }

    @Test
    fun readsTheMessagesOwnPointAndOldSavedEntriesStillLoad() {
        val newer = """
        {"summary":"s","intensity":4,"intensity_reason":"r",
         "emotional_state":{"primary":"hurt","secondary":[],"description":"d","valence":-0.6,"arousal":-0.2}}
        """.trimIndent()
        val r = HoneyApi.json.decodeFromString(SummaryResult.serializer(), newer)
        assertEquals(-0.6f, r.emotionalState.valence)
        assertEquals(-0.2f, r.emotionalState.arousal)
        // A summary saved by an earlier build (no point, no name) loads, titled plainly.
        val saved = """
        [{"id":"a","createdAt":1,"result":{"summary":"s","intensity":4,"intensity_reason":"r",
          "emotional_state":{"primary":"hurt","description":"d"}}}]
        """.trimIndent()
        val list = HoneyApi.json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(HistoryEntry.serializer()), saved)
        assertEquals(null, list[0].result.emotionalState.valence)
        assertEquals(HistoryEntry.UNNAMED, list[0].title)
    }
}
