package com.honeytranslate.core

/**
 * Collects incoming messages per conversation (in memory only) and decides when
 * a burst is "long enough" to be worth summarizing.
 *
 * Chat apps re-post the whole recent history in every notification, so messages
 * are de-duplicated by (timestamp, hash of text). Only the hash is kept for that,
 * so no message text stays in memory after a burst is summarized or dropped.
 */
class BurstCollector(
    private val minChars: Int = 400,
    private val minMessages: Int = 5,
    private val quietMillis: Long = 20_000,
    private val maxMessages: Int = 60,
) {
    data class Incoming(val sender: String, val text: String, val timeMillis: Long)

    data class Burst(
        val conversationKey: String,
        val senderName: String?,
        val messages: List<ChatMessage>,
    )

    private class Conversation(var senderName: String?) {
        val seen = LinkedHashSet<Pair<Long, Int>>()
        val messages = mutableListOf<Incoming>()
        var lastArrival = 0L
    }

    private val conversations = HashMap<String, Conversation>()

    /** Adds messages from one notification. Returns true if anything new arrived. */
    @Synchronized
    fun add(conversationKey: String, senderName: String?, items: List<Incoming>, nowMillis: Long): Boolean {
        val conv = conversations.getOrPut(conversationKey) { Conversation(senderName) }
        if (senderName != null) conv.senderName = senderName
        var added = false
        for (m in items) {
            if (m.text.isBlank()) continue
            if (conv.seen.add(m.timeMillis to m.text.hashCode())) {
                if (conv.seen.size > MAX_SEEN) conv.seen.remove(conv.seen.first())
                conv.messages += m
                added = true
            }
        }
        if (added) {
            conv.messages.sortBy { it.timeMillis }
            while (conv.messages.size > maxMessages) conv.messages.removeAt(0)
            conv.lastArrival = nowMillis
        }
        return added
    }

    /** Milliseconds to wait before the burst can be considered finished. */
    val quietPeriodMillis: Long get() = quietMillis

    /**
     * If the conversation has been quiet long enough and the incoming text is long,
     * returns the burst and forgets it. Otherwise returns null.
     */
    @Synchronized
    fun takeIfReady(conversationKey: String, nowMillis: Long): Burst? = take(conversationKey, nowMillis, minChars, minMessages)

    /**
     * For the one-time catch-up when access is first granted: whatever the chosen people
     * already sent that is still waiting in the notification shade, with a lower bar
     * ([CATCH_UP_CHARS] characters or [CATCH_UP_MESSAGES] messages), so the list starts
     * with the person's own messages. No quiet period: those messages already arrived.
     */
    @Synchronized
    fun takeCatchUp(conversationKey: String): Burst? =
        take(conversationKey, Long.MAX_VALUE, CATCH_UP_CHARS, CATCH_UP_MESSAGES)

    private fun take(conversationKey: String, nowMillis: Long, minChars: Int, minMessages: Int): Burst? {
        val conv = conversations[conversationKey] ?: return null
        if (nowMillis != Long.MAX_VALUE && nowMillis - conv.lastArrival < quietMillis) return null
        val theirs = conv.messages.filter { it.sender == THEM }
        val chars = theirs.sumOf { it.text.length }
        if (chars < minChars && theirs.size < minMessages) {
            // Short exchange: nothing to summarize. Drop the text, keep the dedupe keys.
            conv.messages.clear()
            return null
        }
        val burst = Burst(
            conversationKey = conversationKey,
            senderName = conv.senderName,
            messages = conv.messages.map { ChatMessage(it.sender, it.text) },
        )
        conv.messages.clear()
        return burst
    }

    @Synchronized
    fun clearAll() = conversations.clear()

    companion object {
        const val THEM = "them"
        const val ME = "me"
        private const val MAX_SEEN = 500
        const val CATCH_UP_CHARS = 150
        const val CATCH_UP_MESSAGES = 2
    }
}
