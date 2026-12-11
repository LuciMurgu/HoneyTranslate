package com.honeytranslate.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelsTest {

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
    }

    @Test
    fun errorMessages() {
        val api = HoneyApi("http://x")
        assertEquals("Honey Translate couldn't connect to its server. Try updating the app.", api.errorMessage(401, ""))
        assertEquals("The model declined.", api.errorMessage(422, """{"detail":"The model declined."}"""))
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
}
