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

    @Test fun `any style is the default once the server offers it`() {
        val newServer = SongOptions(available = true, styles = SongMaking.STYLES, paces = listOf("any", "slow", "medium", "fast"), voices = listOf("any", "female", "male"))
        assertEquals("any", SongMaking.defaultStyle(TasteProfile(era = "1980s"), newServer))
        assertEquals("rock", SongMaking.defaultStyle(TasteProfile(songStyle = "rock"), newServer))
        assertEquals(listOf("slow", "medium", "fast"), SongMaking.paces(newServer))
        assertEquals(listOf("female", "male"), SongMaking.voices(newServer))
        // An older server: only the seven basic styles, no Any, no pace or voice.
        val oldServer = SongOptions(available = true, styles = listOf("piano", "lofi", "acoustic", "orchestral", "ambient", "synth", "jazz"))
        assertEquals("synth", SongMaking.defaultStyle(TasteProfile(era = "1980s", songStyle = "rock"), oldServer))
        assertFalse("any" in SongMaking.styles(oldServer))
        assertTrue(SongMaking.paces(oldServer).isEmpty() && SongMaking.voices(oldServer).isEmpty())
        assertEquals("Electronic", SongMaking.styleLabel("synth"))
    }

    @Test fun `pace always rides along, the singer only with words`() {
        val r = SongMaking.request(result(), TasteProfile(), null, "romanian", words = false, pace = "fast", voice = "male")
        assertEquals("romanian", r.style)
        assertEquals("fast", r.pace)
        assertNull(r.voice)
        val sung = SongMaking.request(result(), TasteProfile(), null, "rock", words = true, pace = "warp", voice = "female")
        assertNull(sung.pace)
        assertEquals("female", sung.voice)
    }

    @Test fun `romanian styles only in the romanian app`() {
        val server = SongOptions(available = true, styles = SongMaking.STYLES + SongMaking.ROMANIAN_STYLES)
        assertFalse("lautareasca_rece" in SongMaking.styles(server))
        val ro = SongMaking.styles(server, romanian = true)
        assertEquals(listOf("any", "lautareasca_rece", "lautareasca"), ro.take(3))
        assertEquals(ro.size, ro.distinct().size)
        assertEquals("Lăutărească la rece", SongMaking.styleLabel("lautareasca_rece"))
        assertEquals("lautareasca_rece", SongMaking.request(result(), TasteProfile(), null, "lautareasca_rece").style)
        // A remembered Romanian style isn't offered by the normal app.
        assertEquals("any", SongMaking.defaultStyle(TasteProfile(songStyle = "doina"), server))
        assertEquals("doina", SongMaking.defaultStyle(TasteProfile(songStyle = "doina"), server, romanian = true))
    }

    @Test fun `no song after a safety concern`() {
        assertTrue(SongMaking.allowed(result()))
        assertFalse(SongMaking.allowed(result(safety = true)))
    }

    private val both = SongOptions(available = true, instrumentalAvailable = true, lyricsAvailable = true)
    private val instrumentalOnly = SongOptions(available = true, instrumentalAvailable = true, lyricsAvailable = false)
    private val wordsOnly = SongOptions(available = true, instrumentalAvailable = false, lyricsAvailable = true)

    @Test fun `words are the default once the reader said OK`() {
        assertTrue(SongMaking.needsWordsConsent(both, null))
        assertTrue(SongMaking.wantsWords(both, true))
        assertFalse(SongMaking.needsWordsConsent(both, true))
        assertFalse(SongMaking.wantsWords(both, false))
        assertFalse(SongMaking.needsWordsConsent(both, false))
        // An explicit pick in Change wins, and asks first if needed.
        assertTrue(SongMaking.needsWordsConsent(both, false, choice = true))
        assertFalse(SongMaking.wantsWords(both, true, choice = false))
    }

    @Test fun `no singer means instrumental, no singer-only server means words`() {
        assertFalse(SongMaking.wantsWords(instrumentalOnly, true))
        assertFalse(SongMaking.needsWordsConsent(instrumentalOnly, null))
        assertTrue(SongMaking.wantsWords(wordsOnly, false))
    }

    @Test fun `story goes only with words, without the reader's own placeholder name`() {
        val plain = SongMaking.request(result(), TasteProfile(), null, "piano")
        assertNull(plain.story)
        val r = result().copy(songPhrases = listOf("I'm just tired"), senderVoice = "short, tired lines")
        val sung = SongMaking.request(r, TasteProfile(), null, "piano", words = true, names = listOf("Ana", "Me", " "))
        assertTrue(sung.words)
        assertEquals(listOf("Ana"), sung.story!!.names)
        assertEquals("short, tired lines", sung.story!!.voice)
        // From the summary only, unless the reader opted in to words from the message.
        assertTrue(sung.story!!.phrases.isEmpty())
        val withWords = SongMaking.request(r, TasteProfile(), null, "piano", words = true, messageWords = true)
        assertEquals(listOf("I'm just tired"), withWords.story!!.phrases)
    }
}
