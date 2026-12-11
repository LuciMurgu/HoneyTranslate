package com.honeytranslate.app

import android.content.Context
import com.honeytranslate.core.HistoryEntry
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
 */
class History private constructor(context: Context) {
    private val store = SummaryHistory(File(context.noBackupFilesDir, "history.json"))
    private val _entries = MutableStateFlow(store.all())
    val entries: StateFlow<List<HistoryEntry>> = _entries.asStateFlow()

    fun add(result: SummaryResult, senderName: String?, messageCount: Int, automatic: Boolean): HistoryEntry =
        store.add(result, senderName, messageCount, automatic).also { refresh() }

    fun get(id: String): HistoryEntry? = store.get(id)

    fun update(id: String, change: (HistoryEntry) -> HistoryEntry): HistoryEntry? =
        store.update(id, change).also { refresh() }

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

    /** Re-reads the list, dropping anything that just passed 7 days. */
    fun refresh() {
        _entries.value = store.all()
    }

    companion object {
        @Volatile private var instance: History? = null

        fun get(context: Context): History =
            instance ?: synchronized(this) {
                instance ?: History(context.applicationContext).also { instance = it }
            }
    }
}
