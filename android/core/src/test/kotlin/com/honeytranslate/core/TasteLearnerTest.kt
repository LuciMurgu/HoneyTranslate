package com.honeytranslate.core

import com.honeytranslate.core.TasteLearner.AFTER
import com.honeytranslate.core.TasteLearner.MESSAGE
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TasteLearnerTest {
    private fun song(artist: String = "Adele", vibe: String = "ache", valence: Float = -0.5f, id: String = "r1") = SongPick(
        title = "Song $id",
        artist = artist,
        spotifyUrl = "s",
        youtubeMusicUrl = "y",
        recordingId = id,
        vibe = vibe,
        vibeMix = mapOf(vibe to 1f),
        valence = valence,
    )

    @Test fun `nothing is sent before onboarding or feedback`() {
        assertNull(TasteLearner.hints(TasteProfile()))
    }

    @Test fun `onboarding answers are cleaned and sent`() {
        val p = TasteLearner.withAnswers(TasteProfile(), "1990s", listOf(" Massive  Attack ", "massive attack", "", "Portishead"), "calm")
        val h = TasteLearner.hints(p)!!
        assertEquals("1990s", h.era)
        assertEquals(listOf("Massive Attack", "Portishead"), h.artists)
        assertEquals("calm", h.afterGoal)
        assertTrue(p.onboardingSeen)
        assertTrue(TasteLearner.withAnswers(TasteProfile(), "1850s", emptyList(), "dance").let { it.era == null && it.afterGoal == null })
    }

    @Test fun `thumbs move the vibe belief and tapping again undoes it`() {
        val s = song()
        val up = TasteLearner.record(TasteProfile(), MESSAGE, s, SongSignal.Up)
        assertEquals(2f, up.beliefs.getValue("$MESSAGE:ache").alpha, 1e-6f)
        assertEquals(1, up.votes[TasteLearner.songKey(MESSAGE, s)])
        val undone = TasteLearner.record(up, MESSAGE, s, SongSignal.Up)
        assertEquals(Belief(), undone.beliefs.getValue("$MESSAGE:ache"))
        assertTrue(undone.votes.isEmpty())
        val switched = TasteLearner.record(up, MESSAGE, s, SongSignal.Down)
        assertEquals(Belief(1f, 2f), switched.beliefs.getValue("$MESSAGE:ache"))
        assertEquals(-1, switched.votes[TasteLearner.songKey(MESSAGE, s)])
    }

    @Test fun `saying no to sad message songs makes that slot lighter`() {
        val p = TasteLearner.record(TasteProfile(), MESSAGE, song(valence = -0.7f), SongSignal.Down)
        assertEquals(-0.5f, p.mirrorFloor!!, 1e-6f)
        // The afterwards slot doesn't touch the floor.
        assertNull(TasteLearner.record(TasteProfile(), AFTER, song(valence = -0.7f), SongSignal.Down).mirrorFloor)
    }

    @Test fun `artists turned down twice are avoided, liked twice are suggested`() {
        var p = TasteProfile()
        p = TasteLearner.record(p, AFTER, song("Coldplay", id = "a"), SongSignal.Down)
        p = TasteLearner.record(p, AFTER, song("Coldplay", id = "b"), SongSignal.Down)
        p = TasteLearner.record(p, AFTER, song("Bon Iver", id = "c"), SongSignal.Up)
        p = TasteLearner.record(p, AFTER, song("Bon Iver", id = "d"), SongSignal.Up)
        val h = TasteLearner.hints(p, Random(1))!!
        assertEquals(listOf("coldplay"), h.avoidArtists)
        assertEquals(listOf("bon iver"), h.artists)
        assertEquals(4, h.afterVibes.size)
        assertTrue(h.messageVibes.isEmpty())
    }

    @Test fun `thompson samples follow the belief`() {
        val rnd = Random(7)
        val draws = List(4000) { TasteLearner.sampleBeta(8.0, 2.0, rnd) }
        assertEquals(0.8, draws.average(), 0.02)
        assertTrue(draws.all { it in 0.0..1.0 })
    }

    @Test fun `turning personalization off sends and learns nothing`() {
        val p = TasteLearner.withAnswers(TasteProfile(enabled = false), "1980s", listOf("Queen"), "lift")
        assertNull(TasteLearner.hints(p))
        assertEquals(p, TasteLearner.record(p, MESSAGE, song(), SongSignal.Up))
    }

    @Test fun `hints serialize with the backend field names`() {
        val json = HoneyApi.json.encodeToString(TasteHints.serializer(), TasteHints(afterGoal = "calm", mirrorFloor = -0.5f))
        assertEquals("""{"after_goal":"calm","mirror_floor":-0.5}""", json)
    }

    @Test fun `profile survives a save and a broken save gives a fresh profile`() {
        val p = TasteLearner.record(TasteLearner.withAnswers(TasteProfile(), "1970s", listOf("ABBA"), "lift"), MESSAGE, song(), SongSignal.Up)
        assertEquals(p, TasteProfile.fromJson(p.toJson()))
        assertEquals(TasteProfile(), TasteProfile.fromJson("{not json"))
        assertEquals(TasteProfile(), TasteProfile.fromJson(null))
    }
}
