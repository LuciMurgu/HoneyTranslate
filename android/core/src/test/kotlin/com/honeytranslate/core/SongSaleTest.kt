package com.honeytranslate.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SongSaleTest {
    private val instrumental = MadeSong("a.mp3", "AI", "Ache to balance · piano · 68 BPM", "piano", "ache", 0)
    private val sung = instrumental.copy(lyrics = "I waited")

    @Test fun `each kind follows its server switch`() {
        val opts = SongOptions(available = true, sellInstrumental = true, sellSung = false)
        assertTrue(SongSale.canSell(instrumental, opts))
        assertFalse(SongSale.canSell(sung, opts))
        assertFalse(SongSale.canSell(null, opts))
        assertFalse(SongSale.canSell(instrumental, null))
    }

    @Test fun `file name says it is AI-made`() {
        assertEquals("Honey Translate - Ache to balance (AI instrumental) - 2026-12-11.mp3", SongSale.fileName(instrumental, "2026-12-11"))
        assertEquals("Honey Translate - Ache to balance (AI song) - 2026-12-11.mp3", SongSale.fileName(sung, "2026-12-11"))
        assertEquals(
            "Honey Translate - Ache to balance (AI song, personal use) - 2026-12-11.mp3",
            SongSale.fileName(sung.copy(personalUse = true), "2026-12-11"),
        )
    }
}
