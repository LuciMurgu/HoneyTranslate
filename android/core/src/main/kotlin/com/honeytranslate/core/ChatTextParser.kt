package com.honeytranslate.core

/**
 * Turns text shared from a chat app into a list of messages.
 *
 * Recognises the formats WhatsApp produces when you copy or export several messages:
 *   [11/12/2026, 10:01] Ana: text        (copied messages)
 *   11/12/26, 10:01 - Ana: text          (exported chat)
 * Lines that don't start a new message are joined to the previous one.
 * Anything else (a single forwarded message, an SMS) becomes one message from "them".
 */
object ChatTextParser {

    data class Parsed(val messages: List<ChatMessage>, val senderName: String?)

    private val bracketed = Regex("""^\[([^\]]{4,40})]\s*([^:\n]{1,60}?):\s?(.*)$""")
    private val dashed = Regex(
        """^(\d{1,4}[./-]\d{1,2}[./-]\d{1,4},?\s+\d{1,2}:\d{2}(?::\d{2})?(?:\s?[APap]\.?[Mm]\.?)?)\s+[-–]\s+([^:\n]{1,60}?):\s?(.*)$"""
    )
    private val selfNames = setOf("you", "me", "tu", "eu")

    fun parse(text: String, myName: String? = null): Parsed {
        val mine = buildSet {
            addAll(selfNames)
            myName?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }?.let { add(it) }
        }
        val messages = mutableListOf<ChatMessage>()
        val otherNames = linkedSetOf<String>()

        for (rawLine in text.lines()) {
            val line = rawLine.trimEnd()
            val match = bracketed.matchEntire(line) ?: dashed.matchEntire(line)
            if (match != null) {
                val (stamp, name, body) = match.destructured
                val cleanName = name.trim()
                val isMe = cleanName.lowercase() in mine
                if (!isMe) otherNames += cleanName
                messages += ChatMessage(
                    sender = if (isMe) "me" else "them",
                    text = body.trim(),
                    sentAt = stamp.trim(),
                )
            } else if (messages.isNotEmpty() && line.isNotBlank()) {
                val last = messages.removeAt(messages.lastIndex)
                messages += last.copy(text = (last.text + "\n" + line.trim()).trim())
            }
        }

        val usable = messages.filter { it.text.isNotBlank() && it.text != "<Media omitted>" }
        if (usable.none { it.sender == "them" }) {
            // Not a recognised chat format: treat the whole thing as one message.
            val whole = text.trim()
            return Parsed(if (whole.isEmpty()) emptyList() else listOf(ChatMessage("them", whole)), null)
        }
        return Parsed(usable, otherNames.singleOrNull())
    }
}
