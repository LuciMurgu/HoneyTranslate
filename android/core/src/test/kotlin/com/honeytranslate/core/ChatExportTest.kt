package com.honeytranslate.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class ChatExportTest {

    private val long = "I waited for you all evening and you didn't even call. ".repeat(10) // ~560 chars

    @Test
    fun androidDayFirst24h() {
        val p = ChatExport.parse(
            """
            11/12/26, 21:58 - Messages and calls are end-to-end encrypted. Only people in this chat can read them.
            11/12/26, 22:01 - Ana: You forgot AGAIN
            13/12/26, 22:02 - Lucian: Sorry, work ran late
            """.trimIndent()
        )
        assertEquals(listOf("Ana", "Lucian"), p.lines.map { it.sender })
        assertEquals(LocalDateTime.of(2026, 12, 11, 22, 1), p.lines[0].time)
        assertEquals("11/12/26, 22:01", p.lines[0].stamp)
    }

    @Test
    fun androidMonthFirstWithNarrowSpaceAmPm() {
        val p = ChatExport.parse("12/11/26, 10:01 PM - Ana: hi\n12/13/26, 12:05 AM - Ana: late")
        assertEquals(LocalDateTime.of(2026, 12, 11, 22, 1), p.lines[0].time)
        assertEquals(LocalDateTime.of(2026, 12, 13, 0, 5), p.lines[1].time)
    }

    @Test
    fun romanianDottedDatesAndIso() {
        val ro = ChatExport.parse("11.12.2026, 22:01 - Ana: Unde ești??\n11.12.2026, 22:03 - Ana: <Conținut media omis>")
        assertEquals(1, ro.lines.size)
        assertEquals(LocalDateTime.of(2026, 12, 11, 22, 1), ro.lines[0].time)
        val iso = ChatExport.parse("2026-12-11, 22:01 - Ana: salut")
        assertEquals(LocalDateTime.of(2026, 12, 11, 22, 1), iso.lines[0].time)
    }

    @Test
    fun iphoneBracketedWithHiddenMarks() {
        val p = ChatExport.parse(
            "‎[11.12.26, 22:01:05] Ana: First line\nsecond line\n" +
                "[11.12.26, 22:02:00] Ana: ‎<attached: 00000012-PHOTO-2026-12-11.jpg>\n" +
                "[11.12.26, 22:02:30] Ana: ‎image omitted"
        )
        assertEquals(1, p.lines.size)
        assertEquals("First line\nsecond line", p.lines[0].text)
        assertEquals(LocalDateTime.of(2026, 12, 11, 22, 1, 5), p.lines[0].time)
    }

    @Test
    fun editedTagsAndDeletedMessagesAreCleaned() {
        val p = ChatExport.parse(
            "11/12/26, 22:01 - Ana: I meant it <This message was edited>\n" +
                "11/12/26, 22:02 - Ana: This message was deleted\n" +
                "11/12/26, 22:03 - Ana: Chiar așa <Acest mesaj a fost editat>"
        )
        assertEquals(listOf("I meant it", "Chiar așa"), p.lines.map { it.text })
    }

    @Test
    fun whoIsOtherFromFileNameOrMyName() {
        val p = ChatExport.parse("11/12/26, 22:01 - Ana: a\n11/12/26, 22:02 - Lucian M: b\n11/12/26, 22:03 - Ana: c\n11/12/26, 22:04 - Lucian M: d")
        assertEquals(ChatExport.Who.Known("Ana"), ChatExport.whoIsOther(p, "WhatsApp Chat with Ana.txt", null))
        assertEquals(ChatExport.Who.Known("Ana"), ChatExport.whoIsOther(p, "Conversație WhatsApp cu Ana", null))
        assertEquals(ChatExport.Who.Known("Ana"), ChatExport.whoIsOther(p, null, "Lucian M"))
        assertTrue(ChatExport.whoIsOther(p, null, "Me") is ChatExport.Who.Ask)
    }

    @Test
    fun longerNameWinsInFileName() {
        val p = ChatExport.parse("11/12/26, 22:01 - Ana: a\n11/12/26, 22:02 - Anamaria: b\n11/12/26, 22:03 - Ana: c\n11/12/26, 22:04 - Anamaria: d")
        assertEquals(ChatExport.Who.Known("Anamaria"), ChatExport.whoIsOther(p, "WhatsApp Chat with Anamaria", null))
    }

    @Test
    fun groupChatsAreRecognised() {
        val p = ChatExport.parse(
            (1..2).joinToString("\n") { "11/12/26, 22:0$it - Ana: x\n11/12/26, 22:0$it - Dan: y\n11/12/26, 22:0$it - Ioana: z" }
        )
        assertEquals(ChatExport.Who.Group, ChatExport.whoIsOther(p, "WhatsApp Chat with Friends", null))
    }

    @Test
    fun smallGroupWhereMostWroteOnceIsStillAGroup() {
        val withNote = ChatExport.parse(
            "10/12/26, 18:00 - Mum created group \"Family\"\n10/12/26, 18:01 - Mum: Dinner on Sunday?\n" +
                "10/12/26, 18:02 - Dan: Yes!\n10/12/26, 18:04 - Mum: See you at one"
        )
        assertEquals(ChatExport.Who.Group, ChatExport.whoIsOther(withNote, "WhatsApp Chat with Ana", null))
        val ro = ChatExport.parse("10.12.2026, 18:00 - Mama a adăugat-o pe Ioana\n10.12.2026, 18:01 - Mama: Duminică?\n10.12.2026, 18:02 - Dan: Da")
        assertEquals(ChatExport.Who.Group, ChatExport.whoIsOther(ro, null, null))
        // No notes, but three people and the chat's name is none of them.
        val named = ChatExport.parse("10/12/26, 18:01 - Mum: a\n10/12/26, 18:02 - Mum: b\n10/12/26, 18:03 - Dan: c\n10/12/26, 18:04 - Ioana: d")
        assertEquals(ChatExport.Who.Group, ChatExport.whoIsOther(named, "WhatsApp Chat with Family", null))
        // A one-to-one chat with a stray "sender" stays one-to-one.
        val oneToOne = ChatExport.parse("10/12/26, 18:01 - Ana: a\n10/12/26, 18:02 - Ana: b\n10/12/26, 18:03 - Sam: c\n10/12/26, 18:04 - Note: d")
        assertEquals(ChatExport.Who.Known("Ana"), ChatExport.whoIsOther(oneToOne, "WhatsApp Chat with Ana", "Sam"))
    }

    @Test
    fun findsLongMessagesAndBurstsNewestFirst() {
        val text = buildString {
            appendLine("01/12/26, 09:00 - Ana: $long")              // long message (moment 1)
            appendLine("01/12/26, 09:05 - Lucian: sorry")
            appendLine("03/12/26, 10:00 - Ana: ok")                // short exchange: skipped
            appendLine("03/12/26, 10:01 - Lucian: ok")
            for (i in 0 until 6) appendLine("05/12/26, 20:0$i - Ana: why $i")   // burst (moment 2)
        }
        val p = ChatExport.parse(text)
        val found = ChatExport.moments(p, "Ana")
        assertEquals(2, found.size)
        assertEquals(LocalDateTime.of(2026, 12, 5, 20, 0), found[0].start)
        assertEquals(6, found[0].theirCount)
        assertEquals(listOf("them", "me"), found[1].messages.map { it.sender })
        assertTrue(found[1].preview.endsWith("…"))
    }

    @Test
    fun hugeMomentsAreSplitAndCapped() {
        val text = (0 until 130).joinToString("\n") { "05/12/26, 20:%02d - Ana: %s".format(it % 60, "word ".repeat(80)) }
        val found = ChatExport.moments(ChatExport.parse(text), "Ana")
        assertEquals(3, found.size)
        found.forEach {
            assertTrue(it.messages.size <= ChatExport.MAX_MESSAGES)
            assertTrue(it.messages.sumOf { m -> m.text.length } <= ChatExport.MAX_CHARS)
        }
    }

    @Test
    fun notAChatGivesNobody() {
        val p = ChatExport.parse("Just some notes\nwith no dates")
        assertEquals(0, p.lines.size)
        assertEquals(ChatExport.Who.Nobody, ChatExport.whoIsOther(p, null, null))
        assertNull(p.lines.firstOrNull())
    }
}
