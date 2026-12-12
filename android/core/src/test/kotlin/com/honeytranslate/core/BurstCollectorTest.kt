package com.honeytranslate.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BurstCollectorTest {
    private fun them(text: String, t: Long) = BurstCollector.Incoming("them", text, t)

    @Test
    fun shortExchangeIsIgnored() {
        val c = BurstCollector(minChars = 400, minMessages = 5, quietMillis = 1000)
        c.add("ana", "Ana", listOf(them("ok see you", 1)), nowMillis = 0)
        assertNull(c.takeIfReady("ana", nowMillis = 5000))
    }

    @Test
    fun longBurstIsReturnedAfterQuietPeriod() {
        val c = BurstCollector(minChars = 50, minMessages = 5, quietMillis = 1000)
        c.add("ana", "Ana", listOf(them("You forgot AGAIN. I waited for two hours at the restaurant.", 1)), 0)
        assertNull("still inside quiet period", c.takeIfReady("ana", 500))
        val burst = c.takeIfReady("ana", 1500)
        assertNotNull(burst)
        assertEquals("Ana", burst!!.senderName)
        assertEquals(1, burst.messages.size)
        assertNull("buffer is cleared after taking", c.takeIfReady("ana", 3000))
    }

    @Test
    fun manyShortMessagesCount() {
        val c = BurstCollector(minChars = 10_000, minMessages = 3, quietMillis = 0)
        c.add("k", null, listOf(them("why", 1), them("??", 2), them("answer me", 3)), 0)
        assertEquals(3, c.takeIfReady("k", 0)!!.messages.size)
    }

    @Test
    fun repostedHistoryIsDeduplicated() {
        val c = BurstCollector(minChars = 1, minMessages = 1, quietMillis = 0)
        assertTrue(c.add("k", null, listOf(them("a", 1)), 0))
        assertTrue(c.add("k", null, listOf(them("a", 1), them("b", 2)), 0))
        assertFalse(c.add("k", null, listOf(them("a", 1), them("b", 2)), 0))
        assertEquals(listOf("a", "b"), c.takeIfReady("k", 0)!!.messages.map { it.text })
    }

    @Test
    fun keepsMyRepliesAsContextInOrder() {
        val c = BurstCollector(minChars = 1, minMessages = 1, quietMillis = 0)
        c.add("k", null, listOf(them("b", 3), BurstCollector.Incoming("me", "a", 2)), 0)
        assertEquals(listOf("me", "them"), c.takeIfReady("k", 0)!!.messages.map { it.sender })
    }

    @Test
    fun catchUpUsesALowerBarAndNoQuietPeriod() {
        val c = BurstCollector(quietMillis = 20_000)
        c.add("k", null, listOf(them("are you there", 1), them("call me", 2)), 0)
        assertEquals(null, c.takeIfReady("k", 1))
        assertEquals(2, c.takeCatchUp("k")!!.messages.size)
        c.add("j", null, listOf(them("ok", 3)), 0)
        assertEquals(null, c.takeCatchUp("j"))
    }
}
