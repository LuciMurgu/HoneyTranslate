package com.honeytranslate.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PulseMathTest {
    @Test fun `median ignores glitches and samples outside the window`() {
        val s = listOf(BpmSample(0, 70), BpmSample(10, 90), BpmSample(20, 80), BpmSample(30, 250), BpmSample(99, 200))
        assertEquals(80, PulseMath.median(s, 0, 30))
        assertEquals(85, PulseMath.median(s.take(3).drop(1), 0, 30))
        assertNull(PulseMath.median(s, 100, 200))
    }

    @Test fun `describes without interpreting`() {
        assertEquals("92 bpm, well above your usual 72", PulseMath.describe(92, 72))
        assertEquals("80 bpm, above your usual 72", PulseMath.describe(80, 72))
        assertEquals("74 bpm, close to your usual 72", PulseMath.describe(74, 72))
        assertEquals("60 bpm, below your usual 72", PulseMath.describe(60, 72))
        assertEquals("74 bpm", PulseMath.describe(74, null))
    }

    @Test fun `history keeps check-in and pulse and can drop pulse`() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        val h = SummaryHistory(java.io.File(dir, "h.json"))
        val e = h.add(SummaryResult(summary = "s", intensity = 5, intensityReason = "r", emotionalState = EmotionalState("calm", description = "d")), null, 1, false)
        h.update(e.id) { it.copy(checkIn = "tense", pulse = PulseSnapshot(messageBpm = 90)) }
        val reloaded = SummaryHistory(java.io.File(dir, "h.json"))
        assertEquals("tense", reloaded.get(e.id)!!.checkIn)
        reloaded.clearPulse()
        assertNull(SummaryHistory(java.io.File(dir, "h.json")).get(e.id)!!.pulse)
        assertNull(reloaded.update("missing") { it })
    }
}
