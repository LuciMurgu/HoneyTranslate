package com.honeytranslate.app

import android.content.Context
import android.util.Base64
import com.honeytranslate.core.HistoryEntry
import com.honeytranslate.core.MadeSong
import com.honeytranslate.core.SongResponse
import com.honeytranslate.core.SummaryHistory
import com.honeytranslate.core.SummaryResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * App-wide access to recent summaries. Shared by the screens and the notification
 * listener (same process). Stores AI summaries only, never message text, in the
 * app's no-backup folder; entries older than 7 days are deleted.
 *
 * A song made from a summary is kept as an audio file next to it (songs/<id>.mp3)
 * and is deleted together with its summary.
 */
class History private constructor(context: Context) {
    private val store = SummaryHistory(File(context.noBackupFilesDir, "history.json"))
    private val songDir = File(context.noBackupFilesDir, "songs")
    private val _entries = MutableStateFlow(store.all())
    val entries: StateFlow<List<HistoryEntry>> = _entries.asStateFlow()

    fun add(result: SummaryResult, senderName: String?, messageCount: Int, automatic: Boolean, createdAt: Long? = null, mine: Boolean = false): HistoryEntry =
        store.add(result, senderName, messageCount, automatic, createdAt, mine).also { refresh() }

    fun get(id: String): HistoryEntry? = store.get(id)

    fun update(id: String, change: (HistoryEntry) -> HistoryEntry): HistoryEntry? =
        store.update(id, change).also { refresh() }

    /** "Use words from the message" was turned off: forget every kept phrase. */
    fun clearSongPhrases() {
        store.clearSongPhrases()
        refresh()
    }

    fun clearPulse() {
        store.clearPulse()
        refresh()
    }

    fun delete(id: String) {
        store.delete(id)
        refresh()
    }

    fun clear() {
        store.clear()
        refresh()
    }

    /** Saves a made song for one summary. Returns the updated entry (null if it's gone). */
    @Synchronized
    fun saveSong(id: String, song: SongResponse, now: Long = System.currentTimeMillis()): HistoryEntry? {
        if (store.get(id) == null) return null
        songDir.mkdirs()
        val name = "$id.mp3"
        File(songDir, name).writeBytes(Base64.decode(song.audioB64, Base64.DEFAULT))
        val made = MadeSong(name, song.label, song.describe, song.style, song.vibe, now, lyrics = song.lyrics?.take(2000), personalUse = song.personalUse)
        return update(id) { it.copy(madeSong = made) }
    }

    fun songFile(entry: HistoryEntry): File? =
        entry.madeSong?.let { File(songDir, it.file) }?.takeIf { it.exists() }

    /** Re-reads the list, dropping anything that just passed 7 days, with its song. */
    @Synchronized
    fun refresh() {
        val list = store.all()
        _entries.value = list
        pruneSongs(list)
    }

    private fun pruneSongs(list: List<HistoryEntry>) {
        val keep = list.mapNotNull { it.madeSong?.file }.toSet()
        songDir.listFiles()?.forEach { if (it.name !in keep) it.delete() }
    }

    companion object {
        @Volatile private var instance: History? = null

        fun get(context: Context): History =
            instance ?: synchronized(this) {
                instance ?: History(context.applicationContext).also { instance = it }
            }
    }
}
