package com.honeytranslate.core

import java.util.UUID

/**
 * Keeps the latest automatic summaries in memory so a notification can point at one
 * with a random token instead of carrying the summary itself.
 *
 * Why: an exported activity that rendered a summary straight from an intent extra
 * would let any other app show a fake "AI summary" (with no disclaimer) inside
 * Honey Translate. A random token from this store can't be forged, and nothing is
 * written to disk. If the app process is killed, old notifications just say the
 * summary expired.
 */
class ResultStore(private val maxEntries: Int = 20) {
    private val entries = LinkedHashMap<String, SummaryResult>()

    @Synchronized
    fun put(result: SummaryResult): String {
        val token = UUID.randomUUID().toString()
        entries[token] = result
        while (entries.size > maxEntries) entries.remove(entries.keys.first())
        return token
    }

    @Synchronized
    fun get(token: String): SummaryResult? = entries[token]

    @Synchronized
    fun clear() = entries.clear()
}
