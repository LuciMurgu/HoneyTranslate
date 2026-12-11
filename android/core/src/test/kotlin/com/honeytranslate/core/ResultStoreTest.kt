package com.honeytranslate.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ResultStoreTest {
    private fun result(n: Int) = SummaryResult(
        summary = "s$n", intensity = n, intensityReason = "r",
        emotionalState = EmotionalState("calm", emptyList(), "d"), disclaimer = "AI",
    )

    @Test
    fun returnsStoredResultByToken() {
        val store = ResultStore()
        val a = store.put(result(1))
        val b = store.put(result(2))
        assertNotEquals(a, b)
        assertEquals("s1", store.get(a)?.summary)
        assertNull(store.get("forged-token"))
    }

    @Test
    fun keepsOnlyTheNewestEntries() {
        val store = ResultStore(maxEntries = 2)
        val first = store.put(result(1))
        store.put(result(2))
        val third = store.put(result(3))
        assertNull(store.get(first))
        assertEquals("s3", store.get(third)?.summary)
        store.clear()
        assertNull(store.get(third))
    }
}
