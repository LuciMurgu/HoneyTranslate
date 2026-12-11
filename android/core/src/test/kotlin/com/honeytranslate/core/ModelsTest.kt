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
        assertEquals("The app key doesn't match the server. Check Settings.", api.errorMessage(401, ""))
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
