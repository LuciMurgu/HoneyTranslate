package com.honeytranslate.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SummaryHistoryTest {
    private val day = 24L * 60 * 60 * 1000
    private fun result(s: String) = SummaryResult(
        summary = s,
        intensity = 5,
        intensityReason = "r",
        emotionalState = EmotionalState("hurt", emptyList(), "d"),
    )

    private fun tempFile(): File = Files.createTempDirectory("hist").resolve("history.json").toFile()

    @Test
    fun keepsNewestFirstAndSurvivesReload() {
        var now = 1_000L * day
        val file = tempFile()
        val h = SummaryHistory(file, clock = { now })
        h.add(result("first"), "Ana", 3, automatic = false)
        now += 1000
        val second = h.add(result("second"), null, 5, automatic = true)
        assertEquals(listOf("second", "first"), h.all().map { it.result.summary })

        val reloaded = SummaryHistory(file, clock = { now })
        assertEquals(2, reloaded.all().size)
        assertEquals("second", reloaded.get(second.id)?.result?.summary)
    }

    @Test
    fun ownMessageIsMarkedAndTitled() {
        val file = tempFile()
        val h = SummaryHistory(file)
        val mine = h.add(result("mine"), null, 1, automatic = false, mine = true)
        val theirs = h.add(result("theirs"), "Ana", 1, automatic = false)
        val reloaded = SummaryHistory(file)
        assertTrue(reloaded.get(mine.id)!!.mine)
        assertEquals("Your message", reloaded.get(mine.id)!!.title)
        assertEquals("Ana", reloaded.get(theirs.id)!!.title)
    }

    @Test
    fun dropsEntriesOlderThanSevenDays() {
        var now = 1_000L * day
        val h = SummaryHistory(tempFile(), clock = { now })
        val old = h.add(result("old"), "Ana", 3, automatic = false)
        now += 8 * day
        h.add(result("new"), "Radu", 3, automatic = false)
        assertEquals(listOf("new"), h.all().map { it.result.summary })
        assertNull(h.get(old.id))
    }

    @Test
    fun deleteAndClear() {
        val file = tempFile()
        val h = SummaryHistory(file)
        val a = h.add(result("a"), null, 1, automatic = false)
        h.add(result("b"), null, 1, automatic = false)
        h.delete(a.id)
        assertEquals(listOf("b"), h.all().map { it.result.summary })
        h.clear()
        assertTrue(h.all().isEmpty())
        assertFalse(file.exists())
    }

    @Test
    fun corruptFileStartsEmpty() {
        val file = tempFile().apply { parentFile.mkdirs(); writeText("not json") }
        assertTrue(SummaryHistory(file).all().isEmpty())
    }
}
