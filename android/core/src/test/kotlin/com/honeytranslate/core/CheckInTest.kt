package com.honeytranslate.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckInTest {
    @Test fun `one answer is not sent, two make a pattern`() {
        var p = CheckIns.record(TasteProfile(), 8, null, Reaction.Overwhelmed)
        assertTrue(CheckIns.readerStates(p).isEmpty())
        p = CheckIns.record(p, 9, null, Reaction.Tense)
        val high = CheckIns.readerStates(p)["high"]!!
        assertEquals((-0.7f - 0.4f) / 2, high.valence, 1e-4f)
        assertEquals((0.9f + 0.6f) / 2, high.arousal, 1e-4f)
        assertEquals(high, TasteLearner.hints(p)!!.readerStates["high"])
    }

    @Test fun `changing or undoing an answer is exact`() {
        var p = CheckIns.record(TasteProfile(), 2, null, Reaction.Okay)
        p = CheckIns.record(p, 2, null, Reaction.Heavy)
        p = CheckIns.record(p, 2, Reaction.Heavy, Reaction.Okay)
        val low = CheckIns.readerStates(p)["low"]!!
        assertEquals(Reaction.Okay.valence, low.valence, 1e-4f)
        p = CheckIns.record(p, 2, Reaction.Okay, null)
        p = CheckIns.record(p, 2, Reaction.Okay, null)
        assertTrue(p.reactions.isEmpty())
    }

    @Test fun `nothing is learned or sent while learning is off`() {
        val off = TasteProfile(enabled = false)
        assertEquals(off, CheckIns.record(off, 5, null, Reaction.Tense))
        assertNull(TasteLearner.hints(off))
    }

    @Test fun `old answers fade so the picture can change`() {
        var p = TasteProfile()
        repeat(30) { p = CheckIns.record(p, 5, null, Reaction.Heavy) }
        assertTrue(p.reactions["mid"]!!.n <= 12.01f)
        repeat(30) { p = CheckIns.record(p, 5, null, Reaction.Okay) }
        assertTrue(CheckIns.readerStates(p)["mid"]!!.valence > 0.2f)
    }

    @Test fun `bands follow intensity`() {
        assertEquals(listOf("low", "low", "mid", "mid", "high"), listOf(0, 3, 4, 6, 7).map(CheckIns::band))
    }
}
