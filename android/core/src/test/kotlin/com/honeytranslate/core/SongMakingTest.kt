package com.honeytranslate.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SongMakingTest {
    private fun result(
        intensity: Int = 8,
        safety: Boolean = false,
        song: SongPick? = null,
    ) = SummaryResult(
        summary = "They feel let down about tonight.",
        intensity = intensity,
        intensityReason = "Repeated words",
        emotionalState = EmotionalState("hurt", listOf("tired", "hurt", ""), "Hurt and tired."),
        mentionsSafetyConcern = safety,
        language = "en",
        music = song?.let { MusicPicks(messageSong = it, note = "") },
    )

    @Test fun `style comes from the last pick, then the era`() {
        assertEquals("piano", SongMaking.defaultStyle(TasteProfile()))
        assertEquals("synth", SongMaking.defaultStyle(TasteProfile(era = "1980s")))
        assertEquals("jazz", SongMaking.defaultStyle(TasteProfile(era = "1980s", songStyle = "jazz")))
        assertEquals("piano", SongMaking.defaultStyle(TasteProfile(era = "1980s", enabled = false)))
    }

    @Test fun `request carries numbers and emotion words only`() {
        val song = SongPick("T", "A", spotifyUrl = "", youtubeMusicUrl = "", valence = -0.4f, arousal = 0.2f)
        val r = SongMaking.request(result(song = song), TasteProfile(era = "1990s", afterGoal = "calm"), null, "lofi")
        assertEquals(listOf("hurt", "tired"), r.emotions)
        assertEquals(8, r.intensity)
        assertEquals("calm", r.afterGoal)
        assertEquals("1990s", r.era)
        assertEquals(SongPoint(-0.4f, 0.2f), r.songPoint)
        val text = HoneyApi.json.encodeToString(SongRequest.serializer(), r)
        assertFalse(text.contains("let down"))
    }

    @Test fun `taste stays home while personalization is off`() {
        val r = SongMaking.request(result(), TasteProfile(era = "1990s", afterGoal = "calm", enabled = false), "love", "piano")
        assertNull(r.era)
        assertNull(r.afterGoal)
        assertEquals("love", r.vibe)
    }

    @Test fun `unknown choices fall back`() {
        val r = SongMaking.request(result(), TasteProfile(), "rage", "polka")
        assertNull(r.vibe)
        assertEquals("piano", r.style)
    }

    @Test fun `no song after a safety concern`() {
        assertTrue(SongMaking.allowed(result()))
        assertFalse(SongMaking.allowed(result(safety = true)))
    }
}
