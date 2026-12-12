package com.honeytranslate.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatTextParserTest {

    @Test
    fun plainTextBecomesOneMessage() {
        val p = ChatTextParser.parse("Why didn't you call me back?!\nI waited all evening.")
        assertEquals(1, p.messages.size)
        assertEquals("them", p.messages[0].sender)
        assertEquals("Why didn't you call me back?!\nI waited all evening.", p.messages[0].text)
        assertNull(p.senderName)
    }

    @Test
    fun whatsappCopiedMessages() {
        val text = """
            [11/12/2026, 10:01] Ana: You forgot AGAIN
            [11/12/2026, 10:02] Lucian: Sorry, work ran late
            [11/12/2026, 10:03] Ana: It's always work.
            ALWAYS.
        """.trimIndent()
        val p = ChatTextParser.parse(text, myName = "Lucian")
        assertEquals(listOf("them", "me", "them"), p.messages.map { it.sender })
        assertEquals("It's always work.\nALWAYS.", p.messages[2].text)
        assertEquals("11/12/2026, 10:01", p.messages[0].sentAt)
        assertEquals("Ana", p.senderName)
    }

    @Test
    fun whatsappExportFormat() {
        val text = """
            11/12/26, 10:01 - Ana: Unde ești??
            11/12/26, 10:05 - You: Vin acum
            11/12/26, 10:06 - Ana: <Media omitted>
        """.trimIndent()
        val p = ChatTextParser.parse(text)
        assertEquals(listOf("them", "me"), p.messages.map { it.sender })
        assertEquals("Ana", p.senderName)
    }

    @Test
    fun onlyMyMessagesFallsBackToWholeText() {
        val p = ChatTextParser.parse("[11/12/2026, 10:01] You: hello", myName = null)
        assertEquals(1, p.messages.size)
        assertEquals("them", p.messages[0].sender)
    }

    @Test
    fun blankInputGivesNothing() {
        assertEquals(0, ChatTextParser.parse("   ").messages.size)
    }
}
