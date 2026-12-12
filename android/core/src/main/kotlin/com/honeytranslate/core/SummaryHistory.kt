package com.honeytranslate.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.io.File
import java.util.UUID

/** One saved summary. Holds the AI summary only, never the original messages. */
@Serializable
data class HistoryEntry(
    val id: String,
    val createdAt: Long,
    val senderName: String? = null,
    val messageCount: Int = 0,
    val automatic: Boolean = false,
    val result: SummaryResult,
    /** The reader's optional one-tap check-in, a [Reaction] key. */
    val checkIn: String? = null,
    /** When a suggested song was first opened, for the "while listening" pulse. */
    val playedAt: Long? = null,
    /** Optional pulse from a watch via Health Connect. Never leaves the phone. */
    val pulse: PulseSnapshot? = null,
    /** A song made from this summary, if the reader asked for one. Audio stays on the phone. */
    val madeSong: MadeSong? = null,
    /** The chat app it came from (package name), to open the original conversation there. */
    val sourceApp: String? = null,
    /** A message was at Android's notification length limit, so the text may have been cut off. */
    val maybeCut: Boolean = false,
    /** For a past message brought in from an exported chat: when it was sent. */
    val sentAt: Long? = null,
    /** The reader pasted a message they wrote themself, to get its vibe. */
    val mine: Boolean = false,
) {
    /** The name shown on the row and the screen title. */
    val title: String get() = if (mine) "Your message" else senderName ?: UNNAMED

    companion object {
        /** Title of a message that came in without a sender's name (one shared message has none). */
        const val UNNAMED = "A message"
        /** Labels that aren't a person, so they're never offered as a sender's name. */
        val NOT_PEOPLE = setOf("Sample conversation", "From screenshots", UNNAMED, "Pasted messages")
    }
}

/**
 * Recent summaries, kept in a private file on the phone and deleted after
 * [retentionMillis] (7 days by default). Entry ids are random, so a notification can
 * point at one without carrying the summary and without being forgeable.
 */
class SummaryHistory(
    private val file: File,
    private val retentionMillis: Long = 7L * 24 * 60 * 60 * 1000,
    private val maxEntries: Int = 50,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val serializer = ListSerializer(HistoryEntry.serializer())
    private var entries: List<HistoryEntry> = load()

    /** Newest first, expired entries removed. */
    @Synchronized
    fun all(): List<HistoryEntry> {
        val kept = fresh(entries)
        if (kept.size != entries.size) save(kept)
        return kept
    }

    @Synchronized
    fun get(id: String): HistoryEntry? = all().firstOrNull { it.id == id }

    @Synchronized
    fun add(result: SummaryResult, senderName: String?, messageCount: Int, automatic: Boolean, createdAt: Long? = null, mine: Boolean = false): HistoryEntry {
        // [createdAt] lets a batch keep its order (newest message on top); never later than now.
        val entry = HistoryEntry(UUID.randomUUID().toString(), minOf(createdAt ?: clock(), clock()), senderName, messageCount, automatic, result, mine = mine)
        save(fresh(listOf(entry) + entries).take(maxEntries))
        return entry
    }

    /** Changes one entry in place (no-op if it expired or was deleted). Returns the new entry. */
    @Synchronized
    fun update(id: String, change: (HistoryEntry) -> HistoryEntry): HistoryEntry? {
        val list = all()
        val old = list.firstOrNull { it.id == id } ?: return null
        val new = change(old).copy(id = old.id, createdAt = old.createdAt)
        if (new != old) save(list.map { if (it.id == id) new else it })
        return new
    }

    /** Removes every kept song phrase (when the reader turns "Use words from the message" off). */
    @Synchronized
    fun clearSongPhrases() {
        if (entries.any { it.result.songPhrases.isNotEmpty() }) {
            save(entries.map { it.copy(result = it.result.copy(songPhrases = emptyList())) })
        }
    }

    /** Removes every pulse reading (when the user turns pulse off). */
    @Synchronized
    fun clearPulse() {
        if (entries.any { it.pulse != null }) save(entries.map { it.copy(pulse = null) })
    }

    @Synchronized
    fun delete(id: String) = save(entries.filterNot { it.id == id })

    @Synchronized
    fun clear() = save(emptyList())

    private fun fresh(list: List<HistoryEntry>): List<HistoryEntry> {
        val cutoff = clock() - retentionMillis
        return list.filter { it.createdAt >= cutoff }.sortedByDescending { it.createdAt }
    }

    private fun load(): List<HistoryEntry> = runCatching {
        if (!file.exists()) emptyList() else HoneyApi.json.decodeFromString(serializer, file.readText())
    }.getOrDefault(emptyList())

    private fun save(list: List<HistoryEntry>) {
        entries = list
        if (list.isEmpty()) {
            file.delete()
            return
        }
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(HoneyApi.json.encodeToString(serializer, list))
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }
}
