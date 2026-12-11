package com.honeytranslate.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Mirrors backend/honey_core/schema.py. */
@Serializable
data class ChatMessage(
    val sender: String, // "them" or "me"
    val text: String,
    @SerialName("sent_at") val sentAt: String? = null,
)

@Serializable
data class SummaryRequest(
    val messages: List<ChatMessage>,
    @SerialName("sender_name") val senderName: String? = null,
    @SerialName("output_language") val outputLanguage: String? = null,
    @SerialName("include_music") val includeMusic: Boolean = true,
)

@Serializable
data class EmotionalState(
    val primary: String,
    val secondary: List<String> = emptyList(),
    val description: String,
)

/** A song the backend confirmed exists (MusicBrainz), with links to play it. */
@Serializable
data class SongPick(
    val title: String,
    val artist: String,
    val year: String? = null,
    val why: String = "",
    @SerialName("spotify_url") val spotifyUrl: String,
    @SerialName("youtube_music_url") val youtubeMusicUrl: String,
    @SerialName("source_url") val sourceUrl: String = "",
    @SerialName("recording_id") val recordingId: String? = null,
)

@Serializable
data class MusicPicks(
    /** Close to what the message is trying to say. */
    @SerialName("message_song") val messageSong: SongPick? = null,
    /** Calm, contemplative song for after reading. */
    @SerialName("after_song") val afterSong: SongPick? = null,
    val note: String,
)

@Serializable
data class SummaryResult(
    val summary: String,
    @SerialName("key_points") val keyPoints: List<String> = emptyList(),
    val intensity: Int,
    @SerialName("intensity_reason") val intensityReason: String,
    @SerialName("emotional_state") val emotionalState: EmotionalState,
    @SerialName("mentions_safety_concern") val mentionsSafetyConcern: Boolean = false,
    val language: String = "en",
    val disclaimer: String,
    @SerialName("is_ai_generated") val isAiGenerated: Boolean = true,
    @SerialName("advice_filtered") val adviceFiltered: Boolean = false,
    @SerialName("safety_note") val safetyNote: String? = null,
    val model: String = "",
    val music: MusicPicks? = null,
)

/** JSON helpers so the app module doesn't need kotlinx.serialization itself. */
fun SummaryResult.toJson(): String = HoneyApi.json.encodeToString(SummaryResult.serializer(), this)

fun summaryResultFromJson(json: String): SummaryResult? =
    runCatching { HoneyApi.json.decodeFromString(SummaryResult.serializer(), json) }.getOrNull()
