package com.honeytranslate.app.auto

import com.honeytranslate.core.ChatMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

/**
 * Automatic summaries that couldn't be made (no connection, server busy). Shown in the
 * list with Retry so nothing fails silently.
 *
 * The text is held in memory only, never written to disk, and is gone when the app's
 * process ends, when Retry succeeds, when the row is dismissed, or when automatic reading
 * is turned off. After that the row can only point to the chat app.
 */
object FailedBursts {
    data class Failed(
        val id: String,
        val senderName: String?,
        val at: Long,
        val sourceApp: String?,
        val messages: List<ChatMessage>,
        val maybeCut: Boolean,
    )

    private const val MAX = 5
    private val _items = MutableStateFlow<List<Failed>>(emptyList())
    val items: StateFlow<List<Failed>> = _items.asStateFlow()

    fun add(senderName: String?, sourceApp: String?, messages: List<ChatMessage>, maybeCut: Boolean) =
        _items.update { (listOf(Failed(UUID.randomUUID().toString(), senderName, System.currentTimeMillis(), sourceApp, messages, maybeCut)) + it).take(MAX) }

    fun get(id: String): Failed? = _items.value.firstOrNull { it.id == id }

    fun remove(id: String) = _items.update { list -> list.filterNot { it.id == id } }

    fun clear() = _items.update { emptyList() }

    /**
     * Android shortens very long notification text, so one long message can arrive cut
     * off and the app can't tell for sure. Treat anything at or near the limit as
     * possibly incomplete.
     */
    fun looksCut(messages: List<ChatMessage>): Boolean = messages.any { it.text.length >= CUT_AT }

    const val CUT_AT = 1000
}
