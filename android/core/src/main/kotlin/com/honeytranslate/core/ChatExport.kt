package com.honeytranslate.core

import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/**
 * Reads a chat exported from WhatsApp ("Export chat" > "Without media") on the phone,
 * and finds the moments worth summarizing: long messages or bursts from the other
 * person, with the same thresholds as live intake (about 400 characters or 5 messages).
 *
 * Nothing here is written anywhere. The caller keeps the result in memory only while
 * the person picks a moment, then lets it go.
 *
 * Recognised line formats (WhatsApp writes the date the way the phone's locale does):
 *   11/12/26, 22:01 - Ana: text                  Android, day first or month first
 *   12/11/26, 10:01 PM - Ana: text               Android, 12-hour (also "10:01 PM", "p.m.")
 *   11.12.2026, 22:01 - Ana: text                Android, Romanian / German style
 *   2026-12-11, 22:01 - Ana: text                Android, ISO style
 *   [11/12/2026, 22:01:05] Ana: text             iPhone (optionally with a hidden mark first)
 *   [11.12.26, 22:01:05] Ana: text               iPhone, dotted dates
 * Lines without "Name:" after the date are WhatsApp's own notes ("Messages are end-to-end
 * encrypted…") and are skipped. Lines without a date continue the previous message.
 */
object ChatExport {

    /** One message from the export. [time] is null when the date couldn't be read. */
    data class Line(val sender: String, val text: String, val time: LocalDateTime?, val stamp: String)

    /** A stretch of conversation with a long message or a burst from the other person. */
    data class Moment(
        /** Stable within one export: the index of its first message. */
        val id: Int,
        val start: LocalDateTime?,
        val end: LocalDateTime?,
        val messages: List<ChatMessage>,
        val theirCount: Int,
        val theirChars: Int,
        /** The start of their first message, one line, for recognising the moment. */
        val preview: String,
    )

    sealed interface Who {
        /** The other person is known. */
        data class Known(val name: String) : Who
        /** Two people wrote and nothing says which one is "me". */
        data class Ask(val names: List<String>) : Who
        /** Three or more people: a group chat. Only one-to-one chats are read. */
        data object Group : Who
        /** No messages from anyone else. */
        data object Nobody : Who
    }

    /** [groupNotes]: WhatsApp's own notes showed a group ("created group", "added", ...). */
    data class Parsed(val lines: List<Line>, val groupNotes: Boolean = false) {
        /** People who wrote, most messages first. */
        val senders: List<String> =
            lines.groupingBy { it.sender }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
        val counts: Map<String, Int> = lines.groupingBy { it.sender }.eachCount()
    }

    const val MIN_CHARS = 400
    const val MIN_MESSAGES = 5
    /** A pause this long between messages starts a new moment. */
    const val GAP_MINUTES = 45L
    /** Same as live intake: at most this many messages go into one summary. */
    const val MAX_MESSAGES = 60
    /** Keeps each request well under the server's 60k-character cap. */
    const val MAX_CHARS = 20_000

    // --- reading the text ---------------------------------------------------------------

    private const val DATE = """(\d{1,4})[./-](\d{1,2})[./-](\d{1,4})\.?"""
    private const val TIME = """(\d{1,2})[:.](\d{2})(?:[:.](\d{2}))?(?:\s*([AaPp])\.?\s?[Mm]\.?)?"""
    private val bracketed = Regex("""^\[$DATE,?\s+$TIME]\s*(.*)$""")
    private val dashed = Regex("""^$DATE,?\s+$TIME\s+[-–]\s+(.*)$""")

    /** Hidden direction marks and odd spaces WhatsApp puts in exports. */
    private val invisible = Regex("[‎‏‪-‮⁦-⁩﻿]")
    private val oddSpace = Regex("[   ]")

    private val editedTag = Regex("""\s*<[^<>\n]*(edited|editat)[^<>\n]*>""", RegexOption.IGNORE_CASE)
    private val wholeTag = Regex("""^<[^<>]{2,80}>$""")
    private val placeholders = Regex(
        """^(null|(image|video|audio|sticker|gif|document|contact card|imagine|autocolant|document) (omitted|omis|omisă|omisa)|""" +
            """this message was deleted|you deleted this message|acest mesaj a fost (șters|sters)|ai (șters|sters) acest mesaj|""" +
            """waiting for this message.*|se așteaptă acest mesaj.*)\.?$""",
        RegexOption.IGNORE_CASE,
    )

    /** WhatsApp's notes that only appear in group chats (English and Romanian exports). */
    private val groupNote = Regex(
        """(created group|created this group|changed the group|changed this group's|added .+|removed .+|""" +
            """joined using this group's invite link|a creat grupul|a schimbat (subiectul|descrierea|pictograma) grupului|""" +
            """a adăugat .+|a eliminat .+|s-a alăturat folosind linkul de invitație)""",
        RegexOption.IGNORE_CASE,
    )

    private class Raw(
        val a: Int, val b: Int, val c: Int, val aLen: Int,
        val hour: Int, val minute: Int, val second: Int, val ampm: Char?,
        val stamp: String, val rest: String,
    )

    private class Draft(val raw: Raw, val sender: String?, val text: StringBuilder)

    fun parse(text: String): Parsed {
        val drafts = mutableListOf<Draft>()
        var groupNotes = false
        for (rawLine in text.lineSequence()) {
            val line = oddSpace.replace(invisible.replace(rawLine, ""), " ").trimEnd()
            val m = bracketed.matchEntire(line) ?: dashed.matchEntire(line)
            if (m != null) {
                val g = m.groupValues
                val raw = Raw(
                    a = g[1].toInt(), b = g[2].toInt(), c = g[3].toInt(), aLen = g[1].length,
                    hour = g[4].toInt(), minute = g[5].toInt(), second = g[6].toIntOrNull() ?: 0,
                    ampm = g[7].firstOrNull()?.lowercaseChar(),
                    stamp = line.substring(0, line.length - g[8].length).trim().removePrefix("[").removeSuffix("-").removeSuffix("–").trim().removeSuffix("]"),
                    rest = g[8],
                )
                val colon = raw.rest.indexOf(": ").takeIf { it in 1..60 }
                    ?: raw.rest.indexOf(':').takeIf { it in 1..60 && it == raw.rest.trimEnd().lastIndex }
                if (colon == null) {
                    if (groupNote.containsMatchIn(raw.rest)) groupNotes = true
                    drafts += Draft(raw, null, StringBuilder()) // WhatsApp's own note: kept only to end the previous message
                } else {
                    drafts += Draft(raw, raw.rest.substring(0, colon).trim(), StringBuilder(raw.rest.substring(colon + 1).trim()))
                }
            } else if (drafts.isNotEmpty() && line.isNotBlank()) {
                val last = drafts.last()
                if (last.sender != null) last.text.append('\n').append(line.trim())
            }
        }

        // Day first or month first? Decided once for the whole file.
        val dated = drafts.map { it.raw }.filter { it.aLen < 4 }
        val monthFirst = when {
            dated.any { it.a > 12 } -> false
            dated.any { it.b > 12 } -> true
            else -> dated.any { it.ampm != null }
        }

        val lines = drafts.mapNotNull { d ->
            val sender = d.sender ?: return@mapNotNull null
            val body = clean(d.text.toString()) ?: return@mapNotNull null
            Line(sender, body, timeOf(d.raw, monthFirst), d.raw.stamp)
        }
        return Parsed(lines, groupNotes)
    }

    private fun clean(text: String): String? {
        val t = editedTag.replace(text, "").trim()
        if (t.isEmpty() || wholeTag.matches(t) || placeholders.matches(t)) return null
        return t
    }

    private fun timeOf(r: Raw, monthFirst: Boolean): LocalDateTime? = runCatching {
        val (year, month, day) = when {
            r.aLen == 4 -> Triple(r.a, r.b, r.c)
            monthFirst -> Triple(r.c, r.a, r.b)
            else -> Triple(r.c, r.b, r.a)
        }
        val fullYear = if (year < 100) 2000 + year else year
        var hour = r.hour
        if (r.ampm == 'p' && hour < 12) hour += 12
        if (r.ampm == 'a' && hour == 12) hour = 0
        LocalDateTime.of(fullYear, month, day, hour, r.minute, r.second)
    }.getOrNull()

    // --- who is who -----------------------------------------------------------------------

    /**
     * The other person in a one-to-one export. [hint] is the file name or share subject
     * ("WhatsApp Chat with Ana"), which names the chat; [myName] is the name set in the app.
     */
    fun whoIsOther(parsed: Parsed, hint: String?, myName: String?): Who {
        val people = parsed.senders
        if (people.isEmpty()) return Who.Nobody
        // A spurious "sender" (a note with a colon in it) shows up once; real people write more.
        val regulars = people.filter { (parsed.counts[it] ?: 0) >= 2 }
        if (parsed.groupNotes || regulars.size >= 3) return Who.Group
        // Three or more people, and the chat's name ("WhatsApp Chat with Family") is none of them.
        val hintLow = hint?.lowercase().orEmpty()
        if (people.size >= 3 && hintLow.isNotBlank() && people.none { hintLow.contains(it.lowercase()) }) return Who.Group
        val two = (if (regulars.size == 2) regulars else people.take(2))
        val me = myName?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && it != "me" }
        val h = hint?.lowercase().orEmpty()
        val named = two.filter { h.contains(it.lowercase()) }.maxByOrNull { it.length }
        if (named != null) return Who.Known(named)
        if (two.size == 1) {
            val only = two[0]
            return if (me != null && only.lowercase() == me) Who.Nobody else Who.Known(only)
        }
        val notMe = two.filterNot { me != null && it.lowercase() == me }
        if (notMe.size == 1) return Who.Known(notMe[0])
        return Who.Ask(two)
    }

    // --- finding the moments --------------------------------------------------------------

    /** Moments with a long message or a burst from [other], newest first. */
    fun moments(parsed: Parsed, other: String, limit: Int = 30): List<Moment> {
        val lines = parsed.lines
        val groups = mutableListOf<IntRange>()
        var start = 0
        for (i in 1..lines.size) {
            val split = i == lines.size || run {
                val prev = lines[i - 1].time
                val cur = lines[i].time
                (prev != null && cur != null && ChronoUnit.MINUTES.between(prev, cur) > GAP_MINUTES) ||
                    i - start >= MAX_MESSAGES
            }
            if (split) {
                if (i > start) groups += start until i
                start = i
            }
        }
        return groups.asReversed().asSequence()
            .mapNotNull { range -> momentOf(lines, range, other) }
            .take(limit)
            .toList()
    }

    private fun momentOf(lines: List<Line>, range: IntRange, other: String): Moment? {
        val slice = lines.subList(range.first, range.last + 1)
        val theirs = slice.filter { it.sender == other }
        val chars = theirs.sumOf { it.text.length }
        if (chars < MIN_CHARS && theirs.size < MIN_MESSAGES) return null
        // Keep the newest messages within the character budget.
        val kept = ArrayDeque<Line>()
        var budget = MAX_CHARS
        for (l in slice.asReversed()) {
            if (l.text.length > budget && kept.isNotEmpty()) break
            kept.addFirst(l)
            budget -= l.text.length
        }
        val messages = kept.map {
            ChatMessage(sender = if (it.sender == other) "them" else "me", text = it.text.take(MAX_CHARS), sentAt = it.stamp)
        }
        val first = theirs.first().text.replace(Regex("\\s+"), " ")
        return Moment(
            id = range.first,
            start = slice.first().time,
            end = slice.last().time,
            messages = messages,
            theirCount = theirs.size,
            theirChars = chars,
            preview = if (first.length > 90) first.take(88).trimEnd() + "…" else first,
        )
    }
}
